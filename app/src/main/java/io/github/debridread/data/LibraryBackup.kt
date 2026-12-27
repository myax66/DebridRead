package io.github.debridread.data

import io.github.debridread.network.StandaloneConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Full backup snapshot (v3, backward-compatible with v1 and v2 imports). */
@Serializable
data class LibraryBackupSnapshot(
    val version: Int = 3,
    val exportedAt: Long = System.currentTimeMillis(),
    val books: List<BookEntity> = emptyList(),
    val progress: List<ReadingProgressEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
    val readingSessions: List<ReadingSessionEntity> = emptyList(),
    val preferences: AppPreferences? = null,
    val config: StandaloneConfig? = null,
)

data class BackupImportReport(
    val booksImported: Int,
    val progressImported: Int,
    val bookmarksImported: Int,
    val highlightsImported: Int = 0,
    val sessionsImported: Int = 0,
    val preferencesRestored: Boolean = false,
    val configRestored: Boolean = false,
)

object LibraryBackup {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportJson(
        database: DebridReadDatabase,
        preferences: AppPreferences? = null,
        config: StandaloneConfig? = null,
    ): String {
        val snapshot = LibraryBackupSnapshot(
            version = 3,
            exportedAt = System.currentTimeMillis(),
            books = database.books().getAllBooks(),
            progress = database.progress().getAllProgress(),
            bookmarks = database.bookmarks().getAll(),
            highlights = database.highlights().getAll(),
            readingSessions = database.readingSessions().getAll(),
            preferences = preferences,
            config = config,
        )
        return json.encodeToString(snapshot)
    }

    suspend fun importJson(
        database: DebridReadDatabase,
        raw: String,
        onRestorePreferences: (suspend (AppPreferences) -> Unit)? = null,
        onRestoreConfig: ((StandaloneConfig) -> Unit)? = null,
    ): BackupImportReport {
        val snapshot = json.decodeFromString<LibraryBackupSnapshot>(raw)
        require(snapshot.version in 1..3) { "Version de sauvegarde non supportée." }
        val bookDao = database.books()
        val progressDao = database.progress()
        val bookmarkDao = database.bookmarks()
        val highlightDao = database.highlights()
        val sessionDao = database.readingSessions()

        var booksCount = 0
        val existingIds = mutableSetOf<String>()
        snapshot.books.forEach { incoming ->
            val current = bookDao.getBook(incoming.id)
            if (current == null) {
                val safePath = incoming.localFilePath?.takeIf { java.io.File(it).exists() }
                val safeCover = incoming.localCoverPath?.takeIf { java.io.File(it).exists() }
                bookDao.upsert(incoming.copy(localFilePath = safePath, localCoverPath = safeCover))
                booksCount++
            } else {
                val incomingTime = incoming.lastOpenedAt ?: incoming.addedAt
                val currentTime = current.lastOpenedAt ?: current.addedAt
                if (incomingTime > currentTime) {
                    bookDao.upsert(
                        current.copy(
                            rating = if (incoming.rating > 0) incoming.rating else current.rating,
                            isFavorite = incoming.isFavorite || current.isFavorite,
                            shelfStatus = incoming.shelfStatus,
                            description = current.description ?: incoming.description,
                            genre = current.genre ?: incoming.genre,
                            publicationYear = current.publicationYear ?: incoming.publicationYear,
                            coverUrl = current.coverUrl ?: incoming.coverUrl,
                            lastOpenedAt = incoming.lastOpenedAt,
                        ),
                    )
                }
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

        val existingSessionKeys = sessionDao.getAll()
            .map { Triple(it.bookId, it.startedAt, it.durationMs) }
            .toMutableSet()
        var sessionsCount = 0
        snapshot.readingSessions.forEach { sess ->
            val key = Triple(sess.bookId, sess.startedAt, sess.durationMs)
            if (key !in existingSessionKeys && (sess.bookId in existingIds || bookDao.getBook(sess.bookId) != null)) {
                sessionDao.insert(sess.copy(id = 0L))
                existingSessionKeys += key
                sessionsCount++
            }
        }

        var prefsRestored = false
        if (snapshot.preferences != null && onRestorePreferences != null) {
            onRestorePreferences(snapshot.preferences)
            prefsRestored = true
        }

        var configRestored = false
        if (snapshot.config != null && onRestoreConfig != null) {
            onRestoreConfig(snapshot.config.validate())
            configRestored = true
        }

        return BackupImportReport(
            booksImported = booksCount,
            progressImported = progressCount,
            bookmarksImported = bookmarksCount,
            highlightsImported = highlightsCount,
            sessionsImported = sessionsCount,
            preferencesRestored = prefsRestored,
            configRestored = configRestored,
        )
    }
}
