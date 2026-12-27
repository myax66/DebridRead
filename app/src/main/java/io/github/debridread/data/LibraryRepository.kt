package io.github.debridread.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.ReleaseName
import io.github.debridread.domain.ShelfStatus
import io.github.debridread.domain.SourceType
import io.github.debridread.reader.EpubParser
import io.github.debridread.reader.PdfBookDocument
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Coordinates Room persistence with local ebook & cover storage under filesDir. */
class LibraryRepository(
    private val context: Context,
    private val database: DebridReadDatabase,
) {
    private val booksDir: File get() = File(context.filesDir, "ebooks").apply { mkdirs() }
    private val coversDir: File get() = File(context.filesDir, "covers").apply { mkdirs() }

    val booksWithProgress: Flow<List<BookWithProgress>> = database.books().observeBooksWithProgress()

    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> = database.bookmarks().observeForBook(bookId)

    suspend fun getBook(id: String): BookEntity? = database.books().getBook(id)

    suspend fun getProgress(bookId: String): ReadingProgressEntity? = database.progress().getProgress(bookId)

    suspend fun checkpoint(progress: ReadingProgressEntity): Boolean = database.progress().checkpoint(progress)

    suspend fun addBookmark(
        bookId: String,
        chapterIndex: Int,
        pageIndex: Int,
        scrollFraction: Float,
        label: String,
        note: String? = null,
    ) {
        val bookmark = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            bookId = bookId,
            chapterIndex = chapterIndex,
            pageIndex = pageIndex,
            scrollFraction = scrollFraction,
            label = label.ifBlank { "Repère" },
            note = note?.takeIf { it.isNotBlank() },
            createdAt = System.currentTimeMillis(),
        )
        database.bookmarks().upsert(bookmark)
    }

    suspend fun deleteBookmark(bookmarkId: String) {
        database.bookmarks().deleteById(bookmarkId)
    }

    fun observeHighlights(bookId: String): Flow<List<HighlightEntity>> = database.highlights().observeForBook(bookId)

    suspend fun saveHighlight(highlight: HighlightEntity) {
        database.highlights().upsert(highlight)
    }

    suspend fun deleteHighlight(highlightId: String) {
        database.highlights().deleteById(highlightId)
    }

    suspend fun totalReadingTimeMs(bookId: String): Long = database.readingSessions().totalDurationForBook(bookId)

    suspend fun readingTimeByBook(): Map<String, Long> =
        database.readingSessions().totalDurationByBook().associate { it.bookId to it.totalMs }

    suspend fun updateRating(bookId: String, rating: Int) {
        database.books().updateRating(bookId, rating.coerceIn(0, 5))
    }

    suspend fun updateFavorite(bookId: String, favorite: Boolean) {
        database.books().updateFavorite(bookId, favorite)
    }

    suspend fun updateShelfStatus(bookId: String, status: ShelfStatus) {
        database.books().updateShelfStatus(bookId, status.name)
    }

    suspend fun markOpened(bookId: String) {
        database.books().updateLastOpened(bookId, System.currentTimeMillis())
    }

    suspend fun recordSession(bookId: String, startedAt: Long, durationMs: Long) {
        if (durationMs < 2000L) return
        database.readingSessions().insert(
            ReadingSessionEntity(bookId = bookId, startedAt = startedAt, durationMs = durationMs),
        )
    }

    suspend fun importLocalFile(uri: Uri): BookEntity = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "livre.epub"
        val mime = context.contentResolver.getType(uri)
        val format = FormatUtils.detectFormat(displayName, mime)
        require(format != EbookFormat.OTHER) {
            "Format non supporté ($displayName). Choisissez un fichier EPUB, PDF ou TXT."
        }
        val safeName = FormatUtils.safeFilename(displayName, format.extension)
        val fallbackTitle = displayName.substringBeforeLast('.')
        val parsedTitle = ReleaseName.parse(fallbackTitle).title.ifBlank { fallbackTitle }
        val tempFile = File(context.cacheDir, "import_${UUID.randomUUID()}.tmp")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Impossible de lire le fichier sélectionné.")

            val fileSize = tempFile.length()
            val existingMatch = database.books().getAllBooks().firstOrNull { book ->
                val localPath = book.localFilePath ?: return@firstOrNull false
                if (!File(localPath).exists()) return@firstOrNull false
                if (book.format != format.name || book.fileSizeBytes != fileSize) return@firstOrNull false
                val existingFileName = File(localPath).name
                existingFileName.equals(safeName, ignoreCase = true) ||
                    book.title.trim().equals(parsedTitle.trim(), ignoreCase = true) ||
                    book.title.trim().equals(fallbackTitle.trim(), ignoreCase = true)
            }
            if (existingMatch != null) {
                database.books().updateLastOpened(existingMatch.id, System.currentTimeMillis())
                return@withContext existingMatch.copy(lastOpenedAt = System.currentTimeMillis())
            }

            val bookId = UUID.randomUUID().toString()
            val destDir = File(booksDir, bookId).apply { mkdirs() }
            val targetFile = File(destDir, safeName)
            tempFile.copyTo(targetFile, overwrite = true)

            saveBookFromLocalFile(
                bookId = bookId,
                file = targetFile,
                fallbackTitle = fallbackTitle,
                fallbackAuthor = null,
                format = format,
                sourceType = SourceType.LOCAL,
                sourceName = "Fichier local",
                coverUrl = null,
                language = null,
                infoHash = null,
            )
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    suspend fun saveDownloadedEbook(
        tempFile: File,
        fallbackTitle: String,
        fallbackAuthor: String? = null,
        sourceType: SourceType,
        sourceName: String,
        coverUrl: String? = null,
        language: String? = null,
        infoHash: String? = null,
    ): BookEntity = withContext(Dispatchers.IO) {
        val format = FormatUtils.detectFormat(tempFile.name)
        val identity = infoHash?.lowercase()?.let { FormatUtils.localId("hash:$it:${tempFile.name}") }
            ?: FormatUtils.localId("book:$sourceName:$fallbackTitle:${tempFile.name}")
        val destDir = File(booksDir, identity).apply { mkdirs() }
        val permanent = File(destDir, FormatUtils.safeFilename(tempFile.name, format.extension))
        if (permanent.absolutePath != tempFile.absolutePath) {
            tempFile.copyTo(permanent, overwrite = true)
            tempFile.delete()
        }
        saveBookFromLocalFile(
            bookId = identity,
            file = permanent,
            fallbackTitle = fallbackTitle,
            fallbackAuthor = fallbackAuthor,
            format = format,
            sourceType = sourceType,
            sourceName = sourceName,
            coverUrl = coverUrl,
            language = language,
            infoHash = infoHash?.lowercase(),
        )
    }

    private suspend fun saveBookFromLocalFile(
        bookId: String,
        file: File,
        fallbackTitle: String,
        fallbackAuthor: String?,
        format: EbookFormat,
        sourceType: SourceType,
        sourceName: String,
        coverUrl: String?,
        language: String?,
        infoHash: String?,
    ): BookEntity {
        val parsedName = ReleaseName.parse(fallbackTitle)
        var title = parsedName.title.ifBlank { fallbackTitle }
        var author = fallbackAuthor ?: parsedName.author
        var description: String? = null
        var lang = language ?: parsedName.language
        var localCoverPath: String? = null

        when (format) {
            EbookFormat.EPUB -> {
                runCatching {
                    EpubParser(file).use { epub ->
                        epub.metadata.title?.takeIf { it.isNotBlank() }?.let { title = it }
                        epub.metadata.author?.takeIf { it.isNotBlank() }?.let { author = it }
                        epub.metadata.language?.takeIf { it.isNotBlank() }?.let { lang = it.take(2).lowercase() }
                        epub.metadata.description?.takeIf { it.isNotBlank() }?.let { description = it }
                        val coverBytes = epub.getCoverBytes()
                        if (coverBytes != null && coverBytes.isNotEmpty()) {
                            val coverFile = File(coversDir, "$bookId.img")
                            coverFile.writeBytes(coverBytes)
                            localCoverPath = coverFile.absolutePath
                        }
                    }
                }
            }
            EbookFormat.PDF -> {
                runCatching {
                    PdfBookDocument.extractCoverBitmap(file)?.let { bmp ->
                        val coverFile = File(coversDir, "$bookId.png")
                        coverFile.outputStream().use { out ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
                        }
                        bmp.recycle()
                        localCoverPath = coverFile.absolutePath
                    }
                }
            }
            else -> Unit
        }

        val existing = database.books().getBook(bookId)
        val entity = BookEntity(
            id = bookId,
            title = title,
            author = author,
            format = format.name,
            language = lang,
            description = description ?: existing?.description,
            genre = existing?.genre,
            publicationYear = existing?.publicationYear,
            coverUrl = coverUrl ?: existing?.coverUrl,
            localCoverPath = localCoverPath ?: existing?.localCoverPath,
            localFilePath = file.absolutePath,
            fileSizeBytes = file.length(),
            sourceType = sourceType.name,
            sourceName = sourceName,
            infoHash = infoHash ?: existing?.infoHash,
            shelfStatus = existing?.shelfStatus ?: ShelfStatus.TO_READ.name,
            rating = existing?.rating ?: 0,
            isFavorite = existing?.isFavorite ?: false,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            lastOpenedAt = System.currentTimeMillis(),
        )
        database.books().upsert(entity)
        return entity
    }

    suspend fun deleteBook(bookId: String, deleteFileOnly: Boolean) = withContext(Dispatchers.IO) {
        val bookDir = File(booksDir, bookId)
        if (bookDir.exists()) bookDir.deleteRecursively()
        if (deleteFileOnly) {
            database.books().updateLocalFile(bookId, null, 0L, getBook(bookId)?.format ?: EbookFormat.EPUB.name)
        } else {
            val cover = File(coversDir, "$bookId.img")
            if (cover.exists()) cover.delete()
            val coverPng = File(coversDir, "$bookId.png")
            if (coverPng.exists()) coverPng.delete()
            database.books().deleteById(bookId)
        }
    }

    suspend fun removeDuplicateBooks(): List<String> = withContext(Dispatchers.IO) {
        val all = database.books().getAllBooks()
        val progressByBook = database.progress().getAllProgress().associateBy { it.bookId }
        val toRemove = findDuplicateBookIds(all, progressByBook)
        toRemove.forEach { deleteBook(it, deleteFileOnly = false) }
        toRemove
    }

    suspend fun enrichBookMetadata(
        bookId: String,
        description: String?,
        genre: String?,
        year: Int?,
        coverUrl: String?,
    ) {
        database.books().enrichMetadata(bookId, description, genre, year, coverUrl)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    companion object {
        fun findDuplicateBookIds(
            books: List<BookEntity>,
            progressByBook: Map<String, ReadingProgressEntity>,
        ): List<String> {
            return books
                .groupBy { it.title.trim().lowercase() to it.format }
                .values
                .filter { it.size > 1 }
                .flatMap { group ->
                    val sorted = group.sortedWith(
                        compareByDescending<BookEntity> { progressByBook[it.id]?.overallProgress ?: 0f }
                            .thenByDescending { it.lastOpenedAt ?: it.addedAt }
                            .thenByDescending { !it.localFilePath.isNullOrBlank() },
                    )
                    sorted.drop(1).map { it.id }
                }
        }
    }
}
