package io.github.debridread.domain

import java.security.MessageDigest
import java.util.Locale

object FormatUtils {
    val supportedEbookExtensions = setOf("epub", "pdf", "txt")
    val supportedArchiveExtensions = setOf("zip")

    fun extensionOf(filename: String): String =
        filename.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun isSupportedEbook(filename: String): Boolean =
        extensionOf(filename) in supportedEbookExtensions

    fun isSupportedArchive(filename: String): Boolean =
        extensionOf(filename) in supportedArchiveExtensions

    fun detectFormat(filename: String?, mimeType: String? = null): EbookFormat {
        val ext = filename?.let(::extensionOf).orEmpty()
        return when {
            ext == "epub" || mimeType?.contains("epub", ignoreCase = true) == true -> EbookFormat.EPUB
            ext == "pdf" || mimeType?.contains("pdf", ignoreCase = true) == true -> EbookFormat.PDF
            ext == "txt" || mimeType?.equals("text/plain", ignoreCase = true) == true -> EbookFormat.TXT
            else -> EbookFormat.OTHER
        }
    }

    fun mimeTypeFor(format: EbookFormat): String = when (format) {
        EbookFormat.EPUB -> "application/epub+zip"
        EbookFormat.PDF -> "application/pdf"
        EbookFormat.TXT -> "text/plain"
        EbookFormat.OTHER -> "application/octet-stream"
    }

    fun fileSizeLabel(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.FRANCE, "%.2f Go", gb)
            mb >= 1.0 -> String.format(Locale.FRANCE, "%.1f Mo", mb)
            kb >= 1.0 -> String.format(Locale.FRANCE, "%.0f Ko", kb)
            else -> "$bytes o"
        }
    }

    fun localId(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var ea = ia
                while (ea < a.length && a[ea].isDigit()) ea++
                var eb = ib
                while (eb < b.length && b[eb].isDigit()) eb++
                val sa = a.substring(ia, ea).trimStart('0').ifEmpty { "0" }
                val sb = b.substring(ib, eb).trimStart('0').ifEmpty { "0" }
                if (sa.length != sb.length) return sa.length.compareTo(sb.length)
                val cmp = sa.compareTo(sb)
                if (cmp != 0) return cmp
                ia = ea
                ib = eb
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                ia++
                ib++
            }
        }
        return a.length.compareTo(b.length)
    }

    fun safeFilename(raw: String, fallbackExt: String = ""): String {
        val cleaned = raw.replace(Regex("[^\\p{L}\\p{N}._ \\-]+"), "_")
            .trim(' ', '.', '_')
            .take(120)
            .ifBlank { "livre" }
        if (fallbackExt.isNotBlank() && !cleaned.lowercase(Locale.ROOT).endsWith(".${fallbackExt.lowercase(Locale.ROOT)}")) {
            return "$cleaned.$fallbackExt"
        }
        return cleaned
    }
}
