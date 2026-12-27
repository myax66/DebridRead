package io.github.debridread.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Portable library backup snapshot — intentionally NEVER contains API keys or credentials. */
@Serializable
data class LibraryBackupSnapshot(
    val version: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val books: List<BookEntity> = emptyList(),
    val progress: List<ReadingProgressEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
)

data class BackupImportReport(
    val booksImported: Int,
    val progressImported: Int,
    val bookmarksImported: Int,
    val highlightsImported: Int = 0,
)

object LibraryBackup {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportJson(database: DebridReadDatabase): String {
        val books = database.books().getAllBooks()
        val snapshot = LibraryBackupSnapshot(
            version = 2,
            exportedAt = System.currentTimeMillis(),
            books = books,
            progress = database.progress().getAllProgress(),
            bookmarks = database.bookmarks().getAll(),
            highlights = database.highlights().getAll(),
        )
        return json.encodeToString(snapshot)
    }

    suspend fun importJson(database: DebridReadDatabase, raw: String): BackupImportReport {
        val snapshot = json.decodeFromString<LibraryBackupSnapshot>(raw)
        require(snapshot.version in 1..2) { "Version de sauvegarde non supportée." }
        val bookDao = database.books()
        val progressDao = database.progress()
        val bookmarkDao = database.bookmarks()
        val highlightDao = database.highlights()

        var booksCount = 0
        val existingIds = mutableSetOf<String>()
        snapshot.books.forEach { incoming ->
            val current = bookDao.getBook(incoming.id)
            if (current == null) {
                val safePath = incoming.localFilePath?.takeIf { java.io.File(it).exists() }
                val safeCover = incoming.localCoverPath?.takeIf { java.io.File(it).exists() }
                bookDao.upsert(incoming.copy(localFilePath = safePath, localCoverPath = safeCover))
                booksCount++
            }
            existingIds += incoming.id
        }

        var progressCount = 0
        snapshot.progress.forEach { entry ->
            if (entry.bookId in existingIds || bookDao.getBook(entry.bookId) != null) {
                if (progressDao.checkpoint(entry)) progressCount++
            }
        }

        var bookmarksCount = 0
        snapshot.bookmarks.forEach { bm ->
            if (bm.bookId in existingIds || bookDao.getBook(bm.bookId) != null) {
                bookmarkDao.upsert(bm)
                bookmarksCount++
            }
        }

        var highlightsCount = 0
        snapshot.highlights.forEach { hl ->
            if (hl.bookId in existingIds || bookDao.getBook(hl.bookId) != null) {
                highlightDao.upsert(hl)
                highlightsCount++
            }
        }

        return BackupImportReport(booksCount, progressCount, bookmarksCount, highlightsCount)
    }
}
