package io.github.debridread.reader

import io.github.debridread.domain.BookSearchHit
import io.github.debridread.domain.TocEntry
import java.io.Closeable
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class EpubMetadata(
    val title: String? = null,
    val author: String? = null,
    val language: String? = null,
    val description: String? = null,
    val coverHref: String? = null,
)

data class EpubManifestItem(
    val id: String,
    val href: String,
    val mediaType: String,
    val properties: String = "",
)

/** Pure Kotlin EPUB 2 & EPUB 3 parser backed by ZipFile + Jsoup (safe path normalization). */
class EpubParser(val file: File) : Closeable {
    private val zip = ZipFile(file)
    private val entryIndex: Map<String, String>
    val opfDir: String
    val metadata: EpubMetadata
    val manifest: Map<String, EpubManifestItem>
    val spineHrefs: List<String>
    val toc: List<TocEntry>

    init {
        val names = mutableMapOf<String, String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val name = entries.nextElement().name
            val norm = normalizePath(name)
            if (norm != null) {
                names[norm] = name
                names.putIfAbsent(norm.lowercase(Locale.ROOT), name)
            }
        }
        entryIndex = names

        val containerBytes = readResource("META-INF/container.xml")
            ?: throw IllegalArgumentException("Fichier EPUB invalide : container.xml manquant.")
        val containerDoc = Jsoup.parse(containerBytes.toString(Charsets.UTF_8), "", Parser.xmlParser())
        val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Fichier EPUB invalide : OPF introuvable.")
        val normalizedOpf = normalizePath(opfPath)
            ?: throw IllegalArgumentException("Chemin OPF invalide.")
        opfDir = if (normalizedOpf.contains('/')) normalizedOpf.substringBeforeLast('/') + "/" else ""

        val opfBytes = readResource(normalizedOpf)
            ?: throw IllegalArgumentException("Fichier OPF introuvable dans l'archive.")
        val opfDoc = Jsoup.parse(opfBytes.toString(Charsets.UTF_8), "", Parser.xmlParser())

        val rawTitle = opfDoc.getElementsByTag("dc:title").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        val rawAuthor = opfDoc.getElementsByTag("dc:creator").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        val rawLang = opfDoc.getElementsByTag("dc:language").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        val rawDesc = opfDoc.getElementsByTag("dc:description").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }

        val manifestMap = linkedMapOf<String, EpubManifestItem>()
        opfDoc.select("manifest > item").forEach { el ->
            val id = el.attr("id")
            val href = el.attr("href")
            if (id.isNotBlank() && href.isNotBlank()) {
                val resolved = resolvePath(opfDir, href)
                if (resolved != null) {
                    manifestMap[id] = EpubManifestItem(
                        id = id,
                        href = resolved,
                        mediaType = el.attr("media-type").ifBlank { guessMimeType(resolved) },
                        properties = el.attr("properties"),
                    )
                }
            }
        }
        manifest = manifestMap

        val spine = opfDoc.select("spine > itemref").mapNotNull { ref ->
            manifest[ref.attr("idref")]?.href
        }
        spineHrefs = spine.ifEmpty {
            manifest.values.filter {
                it.mediaType.contains("html", true) || it.href.endsWith(".xhtml", true) || it.href.endsWith(".html", true)
            }.map { it.href }
        }

        val coverId = opfDoc.selectFirst("meta[name=cover]")?.attr("content")
        val coverHref = manifest.values.firstOrNull { it.properties.split(' ').contains("cover-image") }?.href
            ?: coverId?.let { manifest[it]?.href }
            ?: manifest.values.firstOrNull {
                it.id.contains("cover", true) && it.mediaType.startsWith("image/", true)
            }?.href

        metadata = EpubMetadata(
            title = rawTitle,
            author = rawAuthor,
            language = rawLang,
            description = rawDesc,
            coverHref = coverHref,
        )

        toc = parseToc(opfDoc)
    }

    private fun parseToc(opfDoc: org.jsoup.nodes.Document): List<TocEntry> {
        // 1. Try EPUB 3 navigation document
        val navItem = manifest.values.firstOrNull { it.properties.split(' ').contains("nav") }
        if (navItem != null) {
            val navEntries = parseEpub3Nav(navItem.href)
            if (navEntries.isNotEmpty()) return navEntries
        }
        // 2. Try EPUB 2 NCX table of contents
        val tocId = opfDoc.selectFirst("spine")?.attr("toc")
        val ncxItem = tocId?.let { manifest[it] }
            ?: manifest.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" || it.href.endsWith(".ncx", true) }
        if (ncxItem != null) {
            val ncxEntries = parseEpub2Ncx(ncxItem.href)
            if (ncxEntries.isNotEmpty()) return ncxEntries
        }
        // 3. Fallback to spine order
        return spineHrefs.mapIndexed { idx, href ->
            TocEntry(
                title = "Chapitre ${idx + 1}",
                href = href,
                chapterIndex = idx,
                depth = 0,
            )
        }
    }

    private fun parseEpub3Nav(navPath: String): List<TocEntry> {
        val bytes = readResource(navPath) ?: return emptyList()
        val navDir = if (navPath.contains('/')) navPath.substringBeforeLast('/') + "/" else ""
        val doc = Jsoup.parse(bytes.toString(Charsets.UTF_8))
        val navEl = doc.select("nav").firstOrNull {
            it.attr("epub:type").contains("toc", true) || it.attr("type").contains("toc", true)
        } ?: doc.selectFirst("nav") ?: return emptyList()
        val out = mutableListOf<TocEntry>()
        fun walkList(ol: org.jsoup.nodes.Element, depth: Int) {
            ol.children().filter { it.tagName().equals("li", true) }.forEach { li ->
                val a = li.children().firstOrNull { it.tagName().equals("a", true) }
                if (a != null) {
                    val label = a.text().trim()
                    val fullHref = a.attr("href")
                    val rawHref = fullHref.substringBefore('#')
                    val fragment = if (fullHref.contains('#')) fullHref.substringAfter('#').takeIf { it.isNotBlank() } else null
                    val resolved = resolvePath(navDir, rawHref)
                    val chapterIdx = resolved?.let { findSpineIndex(it) } ?: -1
                    if (label.isNotBlank() && chapterIdx >= 0) {
                        out += TocEntry(label, resolved ?: "", chapterIdx, depth, fragment)
                    }
                }
                li.children().firstOrNull { it.tagName().equals("ol", true) }?.let { walkList(it, depth + 1) }
            }
        }
        navEl.children().firstOrNull { it.tagName().equals("ol", true) }?.let { walkList(it, 0) }
        return out
    }

    private fun parseEpub2Ncx(ncxPath: String): List<TocEntry> {
        val bytes = readResource(ncxPath) ?: return emptyList()
        val ncxDir = if (ncxPath.contains('/')) ncxPath.substringBeforeLast('/') + "/" else ""
        val doc = Jsoup.parse(bytes.toString(Charsets.UTF_8), "", Parser.xmlParser())
        val out = mutableListOf<TocEntry>()
        fun walkPoints(parent: org.jsoup.nodes.Element, depth: Int) {
            parent.children().filter { it.tagName().equals("navPoint", true) }.forEach { pt ->
                val label = pt.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                val fullSrc = pt.selectFirst("content")?.attr("src").orEmpty()
                val src = fullSrc.substringBefore('#')
                val fragment = if (fullSrc.contains('#')) fullSrc.substringAfter('#').takeIf { it.isNotBlank() } else null
                val resolved = resolvePath(ncxDir, src)
                val chapterIdx = resolved?.let { findSpineIndex(it) } ?: -1
                if (label.isNotBlank() && chapterIdx >= 0) {
                    out += TocEntry(label, resolved ?: "", chapterIdx, depth, fragment)
                }
                walkPoints(pt, depth + 1)
            }
        }
        doc.selectFirst("navMap")?.let { walkPoints(it, 0) }
        return out
    }

    private fun findSpineIndex(href: String): Int {
        val exact = spineHrefs.indexOf(href)
        if (exact >= 0) return exact
        val lower = href.lowercase(Locale.ROOT)
        return spineHrefs.indexOfFirst { it.lowercase(Locale.ROOT) == lower }
    }

    fun getChapterCount(): Int = spineHrefs.size

    fun getChapterHref(index: Int): String? = spineHrefs.getOrNull(index)

    fun getChapterTitle(index: Int): String {
        val tocMatch = toc.firstOrNull { it.chapterIndex == index }
        if (tocMatch != null) return tocMatch.title
        return "Chapitre ${index + 1}"
    }

    fun getChapterHtml(index: Int): String? {
        val href = spineHrefs.getOrNull(index) ?: return null
        return readResource(href)?.toString(Charsets.UTF_8)
    }

    fun getChapterPlainText(index: Int): String {
        val html = getChapterHtml(index) ?: return ""
        val doc = Jsoup.parse(html)
        doc.select("script, style").remove()
        return doc.body().text()
    }

    private var cachedWordCounts: IntArray? = null

    fun computeChapterWordCounts(): IntArray {
        cachedWordCounts?.let { return it }
        val counts = IntArray(spineHrefs.size) { idx ->
            val plain = getChapterPlainText(idx)
            TtsTextSplitter.countWords(plain)
        }
        cachedWordCounts = counts
        return counts
    }

    fun getCoverBytes(): ByteArray? =
        metadata.coverHref?.let { readResource(it) }

    fun readResource(rawPath: String): ByteArray? {
        val decoded = try {
            java.net.URLDecoder.decode(rawPath.substringBefore('#').substringBefore('?'), Charsets.UTF_8.name())
        } catch (_: Exception) {
            rawPath.substringBefore('#').substringBefore('?')
        }
        val normalized = normalizePath(decoded) ?: return null
        val actualKey = entryIndex[normalized] ?: entryIndex[normalized.lowercase(Locale.ROOT)] ?: return null
        val entry = zip.getEntry(actualKey) ?: return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    fun resolveResourceMime(path: String): String {
        val normalized = normalizePath(path) ?: return "application/octet-stream"
        val item = manifest.values.firstOrNull { it.href.equals(normalized, ignoreCase = true) }
        return item?.mediaType?.takeIf { it.isNotBlank() } ?: guessMimeType(normalized)
    }

    fun searchInBook(query: String, maxHits: Int = 50): List<BookSearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val hits = mutableListOf<BookSearchHit>()
        val lowerQ = q.lowercase(Locale.ROOT)
        for (idx in spineHrefs.indices) {
            val html = getChapterHtml(idx) ?: continue
            val plain = Jsoup.parse(html).text()
            val lowerText = plain.lowercase(Locale.ROOT)
            var searchFrom = 0
            while (hits.size < maxHits) {
                val pos = lowerText.indexOf(lowerQ, searchFrom)
                if (pos < 0) break
                val start = (pos - 45).coerceAtLeast(0)
                val end = (pos + q.length + 75).coerceAtMost(plain.length)
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < plain.length) "…" else ""
                val snippet = prefix + plain.substring(start, end).trim() + suffix
                hits += BookSearchHit(
                    chapterIndex = idx,
                    chapterTitle = getChapterTitle(idx),
                    snippet = snippet,
                )
                searchFrom = pos + q.length + 40
            }
            if (hits.size >= maxHits) break
        }
        return hits
    }

    override fun close() {
        runCatching { zip.close() }
    }

    companion object {
        fun normalizePath(raw: String): String? {
            if (raw.contains('\u0000')) return null
            val cleaned = raw.replace('\\', '/').trimStart('/')
            val segments = ArrayDeque<String>()
            for (part in cleaned.split('/')) {
                when {
                    part.isEmpty() || part == "." -> continue
                    part == ".." -> {
                        if (segments.isEmpty()) return null // Zip-Slip escape attempt rejected
                        segments.removeLast()
                    }
                    else -> segments.addLast(part)
                }
            }
            return if (segments.isEmpty()) null else segments.joinToString("/")
        }

        fun resolvePath(baseDir: String, relativeHref: String): String? {
            if (relativeHref.startsWith("http://", true) || relativeHref.startsWith("https://", true) || relativeHref.startsWith("data:", true)) {
                return null
            }
            val clean = relativeHref.substringBefore('#').substringBefore('?')
            val decoded = runCatching { java.net.URLDecoder.decode(clean, Charsets.UTF_8.name()) }.getOrDefault(clean)
            if (decoded.startsWith("/")) return normalizePath(decoded)
            return normalizePath(baseDir + decoded)
        }

        fun guessMimeType(path: String): String {
            return when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "xhtml", "html", "htm" -> "text/html"
                "css" -> "text/css"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "svg" -> "image/svg+xml"
                "woff" -> "font/woff"
                "woff2" -> "font/woff2"
                "ttf" -> "font/ttf"
                "otf" -> "font/otf"
                "xml", "ncx", "opf" -> "application/xml"
                "js" -> "application/javascript"
                else -> "application/octet-stream"
            }
        }
    }
}
