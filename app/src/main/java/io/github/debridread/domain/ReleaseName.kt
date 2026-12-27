package io.github.debridread.domain

import java.text.Normalizer
import java.util.Locale

data class ParsedReleaseName(
    val title: String,
    val author: String? = null,
    val format: EbookFormat = EbookFormat.OTHER,
    val language: String? = null,
    val seriesIndex: String? = null,
    val query: String,
)

/** Cleans noisy ebook release names into readable titles, authors, formats, and languages. */
object ReleaseName {
    private val extensionRegex = Regex("(?i)\\.(epub|pdf|txt|mobi|azw3|zip|rar|7z)$")
    private val formatRegex = Regex("(?i)(?:^|[^a-z0-9])(epub|pdf|txt|mobi|azw3)(?:$|[^a-z0-9])")
    private val sizeRegex = Regex("(?i)\\b\\d+(?:[.,]\\d+)?\\s*(?:go|gb|mo|mb|ko|kb)\\b")
    private val noiseWordsRegex = Regex(
        "(?i)(?<![a-z0-9])(?:retail|ebook|e-book|ebooks|vff|vfq|vf|vfi|truefrench|french|francais|français|english|anglais|multi|multilingual|hd|scan|ocr|searchable|complete|integrale|intégrale|edition|édition|nouvelle|revised|team|nofix|repack|proper|pack|collection|trilogy|trilogie)(?![a-z0-9])"
    )
    private val bracketRegex = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^\\}]*\\}")
    private val yearRegex = Regex("\\b(1[5-9]\\d{2}|20\\d{2})\\b")
    private val tomeRegex = Regex("(?i)\\b(?:tome|vol(?:ume)?|book|livre|t)\\s*\\.?\\s*(\\d+(?:\\.\\d+)?)\\b")

    private val languagePatterns: Map<String, Regex> = mapOf(
        "fr" to Regex("(?i)(?:\\[|\\(|\\b)(?:fr|fra|fre|french|français|francais|vff|vfq|truefrench)(?:\\]|\\)|\\b)"),
        "en" to Regex("(?i)(?:\\[|\\(|\\b)(?:en|eng|english|anglais)(?:\\]|\\)|\\b)"),
        "de" to Regex("(?i)(?:\\[|\\(|\\b)(?:de|ger|deu|german|deutsch)(?:\\]|\\)|\\b)"),
        "es" to Regex("(?i)(?:\\[|\\(|\\b)(?:es|spa|spanish|español|espanol|castellano)(?:\\]|\\)|\\b)"),
        "it" to Regex("(?i)(?:\\[|\\(|\\b)(?:it|ita|italian|italiano)(?:\\]|\\)|\\b)"),
        "pt" to Regex("(?i)(?:\\[|\\(|\\b)(?:pt|por|portuguese|português|portugues)(?:\\]|\\)|\\b)"),
        "nl" to Regex("(?i)(?:\\[|\\(|\\b)(?:nl|nld|dut|dutch|nederlands)(?:\\]|\\)|\\b)"),
    )

    fun parse(raw: String, declaredFormat: String? = null, declaredLanguage: String? = null): ParsedReleaseName {
        val trimmed = raw.trim().replace('_', ' ')
        val format = detectFormat(trimmed, declaredFormat)
        val language = detectLanguage(trimmed, declaredLanguage)
        val seriesMatch = tomeRegex.find(trimmed)
        val seriesIndex = seriesMatch?.groupValues?.get(1)

        var cleaned = trimmed
            .replace(extensionRegex, "")
            .replace(bracketRegex, " ")
            .replace(sizeRegex, " ")
            .replace(yearRegex, " ")
            .replace(Regex("(?i)\\b(?:epub|pdf|txt|mobi|azw3)\\b"), " ")
            .replace(noiseWordsRegex, " ")
            .replace(Regex("\\s*[–—]\\s*"), " - ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '.', ':', ',', ';')

        // Collapse stray dots used as word separators in scene names (e.g. "Victor.Hugo.-.Les.Miserables")
        if (cleaned.count { it == '.' } >= 2 && cleaned.count { it == ' ' } <= 1) {
            cleaned = cleaned.replace('.', ' ').replace(Regex("\\s+"), " ").trim(' ', '-')
        }

        // Try splitting "Author - Title" or "Title - Author"
        val dashParts = cleaned.split(Regex("\\s+-\\s+"))
            .map { it.trim(' ', '-', '.', ',') }
            .filter { it.isNotBlank() }

        var title = cleaned
        var author: String? = null

        if (dashParts.size >= 2) {
            val first = dashParts[0]
            val second = dashParts.drop(1).joinToString(" - ")
            if (looksLikeAuthor(first) && !looksLikeAuthor(second)) {
                author = first
                title = second
            } else if (!looksLikeAuthor(first) && looksLikeAuthor(second)) {
                title = first
                author = second
            } else {
                // Default convention for ebooks: "Author - Title"
                author = first
                title = second
            }
        } else {
            val byMatch = Regex("(?i)^(.+?)\\s+(?:by|de|par)\\s+(.+)$").find(cleaned)
            if (byMatch != null) {
                title = byMatch.groupValues[1].trim()
                author = byMatch.groupValues[2].trim()
            }
        }

        title = title.replace(Regex("\\s+"), " ").trim(' ', '-', '.', ',').ifBlank { trimmed.take(120) }
        author = author?.replace(Regex("\\s+"), " ")?.trim(' ', '-', '.', ',')?.takeIf { it.length in 2..80 }

        val query = listOfNotNull(title, author)
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)

        return ParsedReleaseName(
            title = title,
            author = author,
            format = format,
            language = language,
            seriesIndex = seriesIndex,
            query = query.ifBlank { title },
        )
    }

    private fun looksLikeAuthor(segment: String): Boolean {
        val words = segment.split(' ').filter { it.isNotBlank() }
        if (words.size !in 2..3) return false
        if (segment.contains(':') || segment.any { it.isDigit() }) return false
        val lowercaseStop = setOf("le", "la", "les", "un", "une", "des", "du", "de", "the", "a", "an", "of", "and", "et", "in", "on", "to")
        if (words.any { it.lowercase(Locale.ROOT) in lowercaseStop }) return false
        return words.all { it.firstOrNull()?.isUpperCase() == true }
    }

    fun detectFormat(raw: String, declared: String? = null): EbookFormat {
        val fromDeclared = EbookFormat.fromCode(declared)
        if (fromDeclared != EbookFormat.OTHER) return fromDeclared
        val ext = FormatUtils.extensionOf(raw)
        if (ext in setOf("epub", "pdf", "txt")) return EbookFormat.fromCode(ext)
        val match = formatRegex.find(raw)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
        return when (match) {
            "epub" -> EbookFormat.EPUB
            "pdf" -> EbookFormat.PDF
            "txt" -> EbookFormat.TXT
            else -> EbookFormat.OTHER
        }
    }

    fun detectLanguage(raw: String, declared: String? = null): String? {
        val d = declared?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (d.isNotEmpty()) {
            return when {
                Regex("(?:fr|fra|fre|french|français|francais)(?:[-_].*)?").matches(d) -> "fr"
                Regex("(?:en|eng|english|anglais)(?:[-_].*)?").matches(d) -> "en"
                Regex("[a-z]{2}(?:[-_][a-z]{2})?").matches(d) -> d.take(2)
                else -> null
            }
        }
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val matches = languagePatterns.filterValues { it.containsMatchIn(normalized) }.keys
        if (matches.size == 1) return matches.first()
        return null
    }

    fun normalizeForMatch(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
