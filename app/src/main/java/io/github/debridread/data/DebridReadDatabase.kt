package io.github.debridread.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
        MagnetRegistryEntity::class,
        ReadingSessionEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class DebridReadDatabase : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun progress(): ProgressDao
    abstract fun bookmarks(): BookmarkDao
    abstract fun highlights(): HighlightDao
    abstract fun magnetRegistry(): MagnetRegistryDao
    abstract fun readingSessions(): ReadingSessionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `highlights` (
                      `id` TEXT NOT NULL,
                      `bookId` TEXT NOT NULL,
                      `chapterIndex` INTEGER NOT NULL,
                      `chapterTitle` TEXT NOT NULL,
                      `quote` TEXT NOT NULL,
                      `prefix` TEXT NOT NULL,
                      `suffix` TEXT NOT NULL,
                      `color` TEXT NOT NULL,
                      `style` TEXT NOT NULL,
                      `note` TEXT,
                      `createdAt` INTEGER NOT NULL,
                      PRIMARY KEY(`id`),
                      FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlights_bookId` ON `highlights` (`bookId`)")
            }
        }

        @Volatile
        private var instance: DebridReadDatabase? = null

        fun getInstance(context: Context): DebridReadDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DebridReadDatabase::class.java,
                    "debridread.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
