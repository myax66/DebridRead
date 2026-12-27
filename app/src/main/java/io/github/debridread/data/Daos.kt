package io.github.debridread.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.debridread.domain.ShelfStatus
import kotlinx.coroutines.flow.Flow

@Dao
abstract class BookDao {
    @Transaction
    @Query("SELECT * FROM books ORDER BY COALESCE(lastOpenedAt, addedAt) DESC, id ASC")
    abstract fun observeBooksWithProgress(): Flow<List<BookWithProgress>>

    @Transaction
    @Query("SELECT * FROM books WHERE id = :id")
    abstract suspend fun getBookWithProgress(id: String): BookWithProgress?

    @Query("SELECT * FROM books WHERE id = :id")
    abstract suspend fun getBook(id: String): BookEntity?

    @Query("SELECT * FROM books")
    abstract suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE infoHash = :hash LIMIT 1")
    abstract suspend fun findByHash(hash: String): BookEntity?

    @Upsert
    abstract suspend fun upsert(book: BookEntity)

    @Query("UPDATE books SET rating = :rating WHERE id = :bookId")
    abstract suspend fun updateRating(bookId: String, rating: Int)

    @Query("UPDATE books SET isFavorite = :favorite WHERE id = :bookId")
    abstract suspend fun updateFavorite(bookId: String, favorite: Boolean)

    @Query("UPDATE books SET shelfStatus = :status WHERE id = :bookId")
    abstract suspend fun updateShelfStatus(bookId: String, status: String)

    @Query("UPDATE books SET localFilePath = :path, fileSizeBytes = :sizeBytes, format = :format WHERE id = :bookId")
    abstract suspend fun updateLocalFile(bookId: String, path: String?, sizeBytes: Long, format: String)

    @Query("UPDATE books SET localCoverPath = :coverPath WHERE id = :bookId")
    abstract suspend fun updateLocalCover(bookId: String, coverPath: String?)

    @Query("UPDATE books SET lastOpenedAt = :timestamp WHERE id = :bookId")
    abstract suspend fun updateLastOpened(bookId: String, timestamp: Long)

    @Query("UPDATE books SET description = COALESCE(:description, description), genre = COALESCE(:genre, genre), publicationYear = COALESCE(:year, publicationYear), coverUrl = COALESCE(:coverUrl, coverUrl) WHERE id = :bookId")
    abstract suspend fun enrichMetadata(
        bookId: String,
        description: String?,
        genre: String?,
        year: Int?,
        coverUrl: String?,
    )

    @Query("DELETE FROM books WHERE id = :bookId")
    abstract suspend fun deleteById(bookId: String)
}

@Dao
abstract class ProgressDao {
    @Query("SELECT * FROM reading_progress WHERE bookId = :bookId")
    abstract suspend fun getProgress(bookId: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress")
    abstract suspend fun getAllProgress(): List<ReadingProgressEntity>

    @Upsert
    abstract suspend fun upsertRaw(progress: ReadingProgressEntity)

    @Query("UPDATE books SET shelfStatus = :status, lastOpenedAt = :timestamp WHERE id = :bookId")
    protected abstract suspend fun syncBookShelf(bookId: String, status: String, timestamp: Long)

    /** Monotonic checkpoint guard preventing stale async callbacks from overwriting newer progress. */
    @Transaction
    open suspend fun checkpoint(progress: ReadingProgressEntity): Boolean {
        val existing = getProgress(progress.bookId)
        if (existing != null && existing.updatedAt > progress.updatedAt) return false
        val clamped = progress.copy(
            chapterIndex = progress.chapterIndex.coerceAtLeast(0),
            totalChapters = progress.totalChapters.coerceAtLeast(1),
            pageIndex = progress.pageIndex.coerceAtLeast(0),
            totalPages = progress.totalPages.coerceAtLeast(1),
            scrollFraction = progress.scrollFraction.coerceIn(0f, 1f),
            overallProgress = progress.overallProgress.coerceIn(0f, 1f),
        )
        upsertRaw(clamped)
        val shelf = when {
            clamped.completed || clamped.overallProgress >= 0.99f -> ShelfStatus.FINISHED
            clamped.overallProgress > 0.005f || clamped.chapterIndex > 0 || clamped.pageIndex > 0 -> ShelfStatus.READING
            else -> ShelfStatus.TO_READ
        }
        syncBookShelf(clamped.bookId, shelf.name, clamped.updatedAt)
        return true
    }
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, pageIndex ASC, scrollFraction ASC")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY createdAt DESC")
    suspend fun getForBook(bookId: String): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAll(): List<BookmarkEntity>

    @Upsert
    suspend fun upsert(bookmark: BookmarkEntity)

    @Query("UPDATE bookmarks SET note = :note WHERE id = :bookmarkId")
    suspend fun updateNote(bookmarkId: String, note: String?)

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteById(bookmarkId: String)
}

@Dao
interface MagnetRegistryDao {
    @Query("SELECT * FROM magnet_registry WHERE accountScope = :scope")
    suspend fun entries(scope: String): List<MagnetRegistryEntity>

    @Query("SELECT * FROM magnet_registry WHERE accountScope = :scope AND identity = :identity LIMIT 1")
    suspend fun find(scope: String, identity: String): MagnetRegistryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entry: MagnetRegistryEntity)

    @Query("DELETE FROM magnet_registry WHERE accountScope = :scope AND identity = :identity")
    suspend fun remove(scope: String, identity: String)
}

@Dao
interface HighlightDao {
    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY chapterIndex ASC, createdAt ASC")
    fun observeForBook(bookId: String): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY chapterIndex ASC, createdAt ASC")
    suspend fun getForBook(bookId: String): List<HighlightEntity>

    @Query("SELECT * FROM highlights")
    suspend fun getAll(): List<HighlightEntity>

    @Upsert
    suspend fun upsert(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :id")
    suspend fun deleteById(id: String)
}

data class BookReadingTime(
    val bookId: String,
    val totalMs: Long,
)

@Dao
interface ReadingSessionDao {
    @Insert
    suspend fun insert(session: ReadingSessionEntity)

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM reading_sessions WHERE bookId = :bookId")
    suspend fun totalDurationForBook(bookId: String): Long

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM reading_sessions")
    suspend fun totalDurationAll(): Long

    @Query("SELECT bookId, COALESCE(SUM(durationMs), 0) AS totalMs FROM reading_sessions GROUP BY bookId")
    suspend fun totalDurationByBook(): List<BookReadingTime>

    @Query("SELECT * FROM reading_sessions")
    suspend fun getAll(): List<ReadingSessionEntity>
}
