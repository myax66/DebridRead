package io.github.debridread.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.ShelfStatus
import io.github.debridread.domain.SourceType
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String? = null,
    val format: String = EbookFormat.EPUB.name,
    val language: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val publicationYear: Int? = null,
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val localFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val sourceType: String = SourceType.LOCAL.name,
    val sourceName: String = "",
    val infoHash: String? = null,
    val shelfStatus: String = ShelfStatus.TO_READ.name,
    val rating: Int = 0,
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "reading_progress",
    primaryKeys = ["bookId"],
    foreignKeys = [ForeignKey(
        entity = BookEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class ReadingProgressEntity(
    val bookId: String,
    val chapterIndex: Int = 0,
    val chapterTitle: String? = null,
    val totalChapters: Int = 1,
    val pageIndex: Int = 0,
    val totalPages: Int = 1,
    val scrollFraction: Float = 0f,
    val overallProgress: Float = 0f,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "bookmarks",
    indices = [Index("bookId")],
    foreignKeys = [ForeignKey(
        entity = BookEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val scrollFraction: Float = 0f,
    val label: String,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "highlights",
    indices = [Index("bookId")],
    foreignKeys = [ForeignKey(
        entity = BookEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class HighlightEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val quote: String,
    val prefix: String = "",
    val suffix: String = "",
    val color: String = HighlightColor.YELLOW.name,
    val style: String = HighlightStyle.BACKGROUND.name,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "magnet_registry",
    primaryKeys = ["accountScope", "identity"],
)
data class MagnetRegistryEntity(
    val accountScope: String,
    val identity: String,
    val providerId: String,
    val infoHash: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "reading_sessions",
    indices = [Index("bookId")],
    foreignKeys = [ForeignKey(
        entity = BookEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val startedAt: Long,
    val durationMs: Long,
)

data class BookWithProgress(
    @Embedded val book: BookEntity,
    @Relation(parentColumn = "id", entityColumn = "bookId")
    val progress: ReadingProgressEntity? = null,
)
