package io.github.debridread.reader

import android.content.Context
import android.content.Intent
import io.github.debridread.data.BookmarkEntity
import io.github.debridread.data.HighlightEntity
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle

/** Exports highlights, notes, and bookmarks to clean Markdown (inspired by Koodo Reader). */
object NotesExporter {

    fun toMarkdown(
        bookTitle: String,
        bookAuthor: String?,
        highlights: List<HighlightEntity>,
        bookmarks: List<BookmarkEntity>,
    ): String = buildString {
        append("# ").append(bookTitle).append("\n")
        if (!bookAuthor.isNullOrBlank()) {
            append("*").append(bookAuthor).append("*\n")
        }
        append("\n")

        if (highlights.isEmpty() && bookmarks.isEmpty()) {
            append("_Aucun surlignage ni marque-page pour le moment._\n")
            return@buildString
        }

        if (highlights.isNotEmpty()) {
            append("## Surlignages & notes\n\n")
            highlights.groupBy { it.chapterIndex to it.chapterTitle }
                .entries
                .sortedBy { it.key.first }
                .forEach { (_, chapterTitle) ->
                    // Grouped cleanly by chapter
                    val title = chapterTitle.firstOrNull()?.chapterTitle ?: "Chapitre"
                    append("### ").append(title).append("\n\n")
                    chapterTitle.forEach { hl ->
                        val color = HighlightColor.fromCode(hl.color)
                        val style = HighlightStyle.fromCode(hl.style)
                        val badge = when (color) {
                            HighlightColor.YELLOW -> "🟡"
                            HighlightColor.GREEN -> "🟢"
                            HighlightColor.BLUE -> "🔵"
                            HighlightColor.PINK -> "🟣"
                        }
                        val styleTag = if (style == HighlightStyle.UNDERLINE) " (souligné)" else ""
                        append(badge).append(" **").append(color.label).append("**").append(styleTag).append("\n\n")
                        hl.quote.trim().lines().forEach { line ->
                            append("> ").append(line).append("\n")
                        }
                        append("\n")
                        if (!hl.note.isNullOrBlank()) {
                            append("**Note :** ").append(hl.note.trim()).append("\n\n")
                        }
                    }
                }
        }

        if (bookmarks.isNotEmpty()) {
            append("## Marque-pages\n\n")
            bookmarks.forEach { bm ->
                append("- **").append(bm.label).append("**")
                if (!bm.note.isNullOrBlank()) {
                    append(" — ").append(bm.note.trim())
                }
                append("\n")
            }
        }
    }

    fun shareNotes(context: Context, title: String, markdown: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Notes — $title")
            putExtra(Intent.EXTRA_TEXT, markdown)
        }
        val chooser = Intent.createChooser(intent, "Partager les notes de lecture").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
