package io.github.debridread.network

import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.ResolverItem
import io.github.debridread.domain.SearchItem
import io.github.debridread.domain.SourceType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Open public-domain catalog client backed by Project Gutenberg (Gutendex API, no key needed). */
class GutendexClient(private val http: DirectTransport = DirectHttp) {

    suspend fun search(query: String, language: String = ""): List<SearchItem> {
        val params = buildList {
            add("search" to query.trim())
            if (language in setOf("fr", "en", "de", "es", "it", "pt", "nl")) {
                add("languages" to language)
            }
        }
        val url = "https://gutendex.com/books/?${queryParams(params)}"
        val root = http.execute(DirectRequest(url)).requireSuccess("Project Gutenberg").json("Project Gutenberg")
        return parseResults(root)
    }

    internal fun parseResults(root: JsonObject): List<SearchItem> {
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { it as? JsonObject }.take(40).mapNotNull { book ->
            val title = book.str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = book.objects("authors").mapNotNull { row ->
                row.str("name")?.let(::normalizeAuthorName)
            }.joinToString(", ").takeIf { it.isNotBlank() }

            val formats = book["formats"] as? JsonObject ?: return@mapNotNull null
            val epubUrl = formats.entries.firstOrNull { (mime, _) ->
                mime.startsWith("application/epub+zip", ignoreCase = true)
            }?.value?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.takeIf { it.startsWith("https://") }
            val txtUrl = formats.entries.firstOrNull { (mime, _) ->
                mime.startsWith("text/plain", ignoreCase = true)
            }?.value?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.takeIf { it.startsWith("https://") }

            val downloadUrl = epubUrl ?: txtUrl ?: return@mapNotNull null
            val format = if (epubUrl != null) EbookFormat.EPUB else EbookFormat.TXT
            val coverUrl = formats.entries.firstOrNull { (mime, _) ->
                mime.startsWith("image/jpeg", ignoreCase = true)
            }?.value?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.replace("http://", "https://")
                ?.takeIf { it.startsWith("https://") }

            val lang = (book["languages"] as? JsonArray)
                ?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.lowercase()

            val subjects = (book["subjects"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.take(5)
                .orEmpty()

            val resolver = ResolverItem(
                directUrl = downloadUrl,
                name = "$title.${format.extension}",
                format = format.extension,
                sourceName = "Project Gutenberg",
                coverUrl = coverUrl,
                author = authors,
                language = lang,
            )

            SearchItem(
                id = resolver.encode(),
                title = title,
                author = authors,
                releaseName = title,
                format = format,
                language = lang,
                sourceName = "Project Gutenberg",
                sourceType = SourceType.GUTENDEX,
                coverUrl = coverUrl,
                cached = true,
                resolver = resolver,
                subjects = subjects,
            )
        }
    }

    private fun normalizeAuthorName(raw: String): String {
        val parts = raw.split(',').map { it.trim() }
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "${parts[1]} ${parts[0]}"
        } else {
            raw.trim()
        }
    }
}
