package io.github.debridread

import io.github.debridread.data.BookmarkEntity
import io.github.debridread.data.HighlightEntity
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.reader.NotesExporter
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesExporterTest {

    @Test
    fun exportsGroupedMarkdownWithHighlightsNotesAndBookmarks() {
        val highlights = listOf(
            HighlightEntity(
                id = "h1",
                bookId = "b1",
                chapterIndex = 0,
                chapterTitle = "Chapitre I",
                quote = "Il faut cultiver notre jardin.",
                color = HighlightColor.YELLOW.name,
                style = HighlightStyle.BACKGROUND.name,
                note = "Conclusion philosophique.",
            ),
            HighlightEntity(
                id = "h2",
                bookId = "b1",
                chapterIndex = 2,
                chapterTitle = "Chapitre III",
                quote = "Tout est pour le mieux.",
                color = HighlightColor.BLUE.name,
                style = HighlightStyle.UNDERLINE.name,
            ),
        )
        val bookmarks = listOf(
            BookmarkEntity(
                id = "bm1",
                bookId = "b1",
                chapterIndex = 2,
                label = "Chapitre III (50 %)",
                note = "À relire",
            ),
        )

        val md = NotesExporter.toMarkdown("Candide", "Voltaire", highlights, bookmarks)
        assertTrue(md.contains("# Candide"))
        assertTrue(md.contains("*Voltaire*"))
        assertTrue(md.contains("### Chapitre I"))
        assertTrue(md.contains("> Il faut cultiver notre jardin."))
        assertTrue(md.contains("**Note :** Conclusion philosophique."))
        assertTrue(md.contains("(souligné)"))
        assertTrue(md.contains("## Marque-pages"))
        assertTrue(md.contains("À relire"))
    }
}
