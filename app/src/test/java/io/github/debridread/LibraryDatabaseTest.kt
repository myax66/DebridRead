package io.github.debridread

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.debridread.data.BookEntity
import io.github.debridread.data.BookmarkEntity
import io.github.debridread.data.DebridReadDatabase
import io.github.debridread.data.HighlightEntity
import io.github.debridread.data.LibraryBackup
import io.github.debridread.data.ReadingProgressEntity
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.ShelfStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryDatabaseTest {
    private lateinit var db: DebridReadDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            DebridReadDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun monotonicProgressGuardAndShelfSync() = runTest {
        db.books().upsert(BookEntity(id = "b1", title = "Candide", author = "Voltaire"))
        val savedNew = db.progress().checkpoint(
            ReadingProgressEntity("b1", chapterIndex = 3, totalChapters = 10, overallProgress = 0.35f, updatedAt = 2000L),
        )
        assertTrue(savedNew)
        assertEquals(ShelfStatus.READING.name, db.books().getBook("b1")?.shelfStatus)

        val rejectedStale = db.progress().checkpoint(
            ReadingProgressEntity("b1", chapterIndex = 1, totalChapters = 10, overallProgress = 0.1f, updatedAt = 1000L),
        )
        assertFalse(rejectedStale)
        assertEquals(3, db.progress().getProgress("b1")?.chapterIndex)

        db.progress().checkpoint(
            ReadingProgressEntity("b1", chapterIndex = 9, totalChapters = 10, overallProgress = 1.0f, completed = true, updatedAt = 3000L),
        )
        assertEquals(ShelfStatus.FINISHED.name, db.books().getBook("b1")?.shelfStatus)
    }

    @Test
    fun bookmarkAndHighlightCascadeDeleteAndBackupV2RoundTrip() = runTest {
        db.books().upsert(BookEntity(id = "b2", title = "Le Rouge et le Noir", author = "Stendhal"))
        db.progress().checkpoint(ReadingProgressEntity("b2", chapterIndex = 2, totalChapters = 8, overallProgress = 0.25f, updatedAt = 5000L))
        db.bookmarks().upsert(BookmarkEntity(id = "bm1", bookId = "b2", chapterIndex = 2, label = "Chapitre 3", note = "Passage clé"))
        db.highlights().upsert(
            HighlightEntity(
                id = "hl1",
                bookId = "b2",
                chapterIndex = 2,
                chapterTitle = "Chapitre 3",
                quote = "Le rouge ou le noir.",
                color = HighlightColor.GREEN.name,
                style = HighlightStyle.UNDERLINE.name,
                note = "Métaphore centrale",
            ),
        )

        val exported = LibraryBackup.exportJson(db)
        assertFalse(exported.contains("apiKey", ignoreCase = true))
        assertTrue(exported.contains("\"version\": 2"))

        db.books().deleteById("b2")
        assertTrue(db.bookmarks().getForBook("b2").isEmpty())
        assertTrue(db.highlights().getForBook("b2").isEmpty())

        val report = LibraryBackup.importJson(db, exported)
        assertEquals(1, report.booksImported)
        assertEquals(1, report.progressImported)
        assertEquals(1, report.bookmarksImported)
        assertEquals(1, report.highlightsImported)
        assertNotNull(db.books().getBook("b2"))
        assertEquals("Métaphore centrale", db.highlights().getForBook("b2").single().note)
    }

    @Test
    fun importsLegacyV1BackupWithoutHighlights() = runTest {
        val v1Json = """
            {
              "version": 1,
              "exportedAt": 1000,
              "books": [{"id": "old1", "title": "Germinal", "author": "Émile Zola"}],
              "progress": [],
              "bookmarks": []
            }
        """.trimIndent()
        val report = LibraryBackup.importJson(db, v1Json)
        assertEquals(1, report.booksImported)
        assertEquals(0, report.highlightsImported)
        assertNotNull(db.books().getBook("old1"))
    }

    @Test
    fun findDuplicateBookIdsKeepsHighestProgressAndSeparatesFormats() {
        val books = listOf(
            BookEntity(id = "d1", title = "Dune", format = "EPUB", lastOpenedAt = 1000L, localFilePath = "/a/dune1.epub"),
            BookEntity(id = "d2", title = " dune ", format = "EPUB", lastOpenedAt = 5000L, localFilePath = "/a/dune2.epub"),
            BookEntity(id = "d3", title = "Dune", format = "EPUB", lastOpenedAt = 2000L, localFilePath = "/a/dune3.epub"),
            BookEntity(id = "d4", title = "Dune", format = "PDF", lastOpenedAt = 100L, localFilePath = "/a/dune.pdf"),
            BookEntity(id = "u1", title = "Candide", format = "EPUB", lastOpenedAt = 100L),
        )
        val progress = mapOf(
            "d3" to ReadingProgressEntity(bookId = "d3", overallProgress = 0.6f, updatedAt = 3000L),
            "d2" to ReadingProgressEntity(bookId = "d2", overallProgress = 0.1f, updatedAt = 5000L),
        )
        val duplicates = io.github.debridread.data.LibraryRepository.findDuplicateBookIds(books, progress)
        // Keeps d3 (highest progress 0.6), d4 (PDF), and u1 (unique). Removes d2 and d1.
        assertEquals(setOf("d1", "d2"), duplicates.toSet())
    }

    @Test
    fun readerSettingsDefaultsToPaginatedWithKoodoOptions() {
        val s = io.github.debridread.domain.ReaderSettings()
        assertEquals(io.github.debridread.domain.ReaderMode.PAGINATED, s.mode)
        assertTrue(s.tapZonesEnabled)
        assertTrue(s.hyphenation)
        assertFalse(s.rtlPageTurn)
        assertFalse(s.textIndent)
        assertFalse(s.showHeaderTitle)
    }
}
