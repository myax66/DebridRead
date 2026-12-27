package io.github.debridread.reader

import io.github.debridread.domain.BookSearchHit
import io.github.debridread.domain.TocEntry
import java.io.File
import java.util.Locale

data class TextChapter(
    val title: String,
    val content: String,
)

/** Splits plain text books into chapters by heading detection or ~15 KB chunks. */
object TextBookParser {
    private const val CHUNK_CHARS = 15_000
    private val chapterHeadingRegex = Regex(
        "^(?:chapitre|chapter|partie|part|livre|book|prologue|épilogue|epilogue)\\s+[\\dIVXLCDMivxlcdm]+.*$",
        setOf(RegexOption.IGNORE_CASE),
    )

    fun parse(file: File): List<TextChapter> {
        val text = file.readText(Charsets.UTF_8).replace("\r\n", "\n").replace("\r", "\n")
        if (text.isBlank()) return listOf(TextChapter("Texte", ""))

        val lines = text.split('\n')
        val sections = mutableListOf<TextChapter>()
        var currentTitle = "Début"
        val buffer = StringBuilder()

        fun flush(nextTitle: String? = null) {
            val content = buffer.toString().trim()
            if (content.isNotEmpty()) {
                if (content.length <= CHUNK_CHARS * 2) {
                    sections += TextChapter(currentTitle, content)
                } else {
                    var offset = 0
                    var part = 1
                    while (offset < content.length) {
                        val end = findSplitIndex(content, (offset + CHUNK_CHARS).coerceAtMost(content.length))
                        val label = if (part == 1) currentTitle else "$currentTitle ($part)"
                        sections += TextChapter(label, content.substring(offset, end).trim())
                        offset = end
                        part++
                    }
                }
            }
            buffer.clear()
            if (nextTitle != null) currentTitle = nextTitle
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.length in 3..80 && chapterHeadingRegex.matches(trimmed) && buffer.length > 200) {
                flush(nextTitle = trimmed)
            } else {
                buffer.append(line).append('\n')
            }
        }
        flush()
        return sections.ifEmpty { listOf(TextChapter("Texte", text.trim())) }
    }

    private fun findSplitIndex(text: String, preferredEnd: Int): Int {
        if (preferredEnd >= text.length) return text.length
        val para = text.lastIndexOf("\n\n", preferredEnd)
        if (para > preferredEnd - 2500) return para + 2
        val nl = text.lastIndexOf('\n', preferredEnd)
        if (nl > preferredEnd - 1000) return nl + 1
        return preferredEnd
    }

    fun toToc(chapters: List<TextChapter>): List<TocEntry> =
        chapters.mapIndexed { idx, ch -> TocEntry(ch.title, "txt:$idx", idx, 0) }

    fun search(chapters: List<TextChapter>, query: String, maxHits: Int = 50): List<BookSearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val lowerQ = q.lowercase(Locale.ROOT)
        val hits = mutableListOf<BookSearchHit>()
        chapters.forEachIndexed { idx, ch ->
            val lower = ch.content.lowercase(Locale.ROOT)
            var from = 0
            while (hits.size < maxHits) {
                val pos = lower.indexOf(lowerQ, from)
                if (pos < 0) break
                val start = (pos - 45).coerceAtLeast(0)
                val end = (pos + q.length + 75).coerceAtMost(ch.content.length)
                val snippet = (if (start > 0) "…" else "") + ch.content.substring(start, end).replace('\n', ' ').trim() + (if (end < ch.content.length) "…" else "")
                hits += BookSearchHit(idx, ch.title, snippet)
                from = pos + q.length + 40
            }
            if (hits.size >= maxHits) return hits
        }
        return hits
    }
}
