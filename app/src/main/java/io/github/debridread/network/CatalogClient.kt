package io.github.debridread.network

import io.github.debridread.domain.BookDetails
import io.github.debridread.domain.ReleaseName
import io.github.debridread.domain.SearchItem
import io.github.debridread.domain.SimilarBook
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Metadata enrichment & recommendations via Google Books and Open Library (no keys required). */
class CatalogClient(private val http: DirectTransport = DirectHttp) {

    private data class CachedMeta(
        val title: String,
        val author: String?,
        val coverUrl: String?,
        val year: Int?,
    )

    suspend fun enrich(item: SearchItem): SearchItem {
        if (!item.coverUrl.isNullOrBlank() && !item.author.isNullOrBlank()) return item
        val parsed = ReleaseName.parse(item.releaseName ?: item.title, item.format.extension, item.language)
        val cacheKey = "${item.language.orEmpty()}:${ReleaseName.normalizeForMatch(parsed.query)}"
        val hit = synchronized(metaCache) { metaCache[cacheKey] }
        if (hit != null) {
            return item.copy(
                title = hit.title.ifBlank { item.title },
                author = item.author ?: hit.author,
                coverUrl = item.coverUrl ?: hit.coverUrl,
            )
        }

        return semaphore.withPermit {
            val recheck = synchronized(metaCache) { metaCache[cacheKey] }
            if (recheck != null) {
                return@withPermit item.copy(
                    title = recheck.title.ifBlank { item.title },
                    author = item.author ?: recheck.author,
                    coverUrl = item.coverUrl ?: recheck.coverUrl,
                )
            }
            val meta = fetchMeta(parsed.title, parsed.author, item.language)
            if (meta != null) {
                synchronized(metaCache) {
                    if (metaCache.size >= 256) metaCache.remove(metaCache.keys.first())
                    metaCache[cacheKey] = meta
                }
                item.copy(
                    title = if (item.releaseName != null && item.title == item.releaseName) meta.title.ifBlank { parsed.title } else item.title,
                    author = item.author ?: meta.author ?: parsed.author,
                    coverUrl = item.coverUrl ?: meta.coverUrl,
                )
            } else {
                item.copy(
                    title = if (item.releaseName != null && item.title == item.releaseName) parsed.title else item.title,
                    author = item.author ?: parsed.author,
                )
            }
        }
    }

    suspend fun details(title: String, author: String?, language: String? = null): BookDetails {
        val query = listOfNotNull(title, author).joinToString(" ").trim()
        if (query.isBlank()) return BookDetails(title = title, author = author)

        val gb = optional { searchGoogleBooks(query, language, maxResults = 5) }
        val matchGb = gb?.firstOrNull { isGoodMatch(title, it.title) } ?: gb?.firstOrNull()
        if (matchGb != null && (!matchGb.description.isNullOrBlank() || !matchGb.coverUrl.isNullOrBlank())) {
            return matchGb
        }

        val ol = optional { searchOpenLibrary(query, limit = 5) }
        val matchOl = ol?.firstOrNull { isGoodMatch(title, it.title) } ?: ol?.firstOrNull()
        return BookDetails(
            title = matchGb?.title ?: matchOl?.title ?: title,
            author = matchGb?.author ?: matchOl?.author ?: author,
            description = matchGb?.description ?: matchOl?.description,
            genre = matchGb?.genre ?: matchOl?.genre,
            publicationYear = matchGb?.publicationYear ?: matchOl?.publicationYear,
            coverUrl = matchGb?.coverUrl ?: matchOl?.coverUrl,
            isbn = matchGb?.isbn ?: matchOl?.isbn,
            similarQueries = (matchGb?.similarQueries.orEmpty() + matchOl?.similarQueries.orEmpty()).distinct().take(4),
        )
    }

    suspend fun similar(title: String, author: String?, genre: String?, language: String? = null): List<SimilarBook> {
        val targetNorm = ReleaseName.normalizeForMatch(title)
        val queries = buildList {
            if (!genre.isNullOrBlank()) add("subject:$genre")
            if (!author.isNullOrBlank()) add("inauthor:$author")
            if (isEmpty()) add(title)
        }
        val out = mutableListOf<SimilarBook>()
        for (q in queries) {
            val found = optional { searchGoogleBooksRaw(q, language, maxResults = 10) }.orEmpty()
            found.forEach { volume ->
                val vTitle = volume.str("title") ?: return@forEach
                val norm = ReleaseName.normalizeForMatch(vTitle)
                if (norm == targetNorm || norm.isBlank()) return@forEach
                if (out.any { ReleaseName.normalizeForMatch(it.title) == norm }) return@forEach
                val vAuthor = stringList(volume, "authors").firstOrNull()
                val cover = (volume["imageLinks"] as? JsonObject)
                    ?.let { it.str("thumbnail") ?: it.str("smallThumbnail") }
                    ?.replace("http://", "https://")
                val year = volume.str("publishedDate")?.take(4)?.toIntOrNull()
                out += SimilarBook(vTitle, vAuthor, cover, year)
            }
            if (out.size >= 8) break
        }
        return out.take(8)
    }

    data class CatalogCandidate(
        val title: String,
        val author: String?,
        val genres: List<String>,
        val description: String?,
        val coverUrl: String?,
        val year: Int?,
        val language: String?,
    )

    /** Retrieves rich book candidates from Google Books (with Open Library fallback) for recommendation scoring. */
    suspend fun searchCandidates(
        query: String,
        language: String? = null,
        maxResults: Int = 10,
    ): List<CatalogCandidate> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val out = mutableListOf<CatalogCandidate>()
        val gbItems = optional { searchGoogleBooksRaw(trimmed, language, maxResults = maxResults) }.orEmpty()
        gbItems.forEach { info ->
            val vTitle = info.str("title") ?: return@forEach
            val authors = stringList(info, "authors").joinToString(", ").takeIf { it.isNotBlank() }
            val categories = stringList(info, "categories")
            val cover = (info["imageLinks"] as? JsonObject)
                ?.let { it.str("thumbnail") ?: it.str("smallThumbnail") }
                ?.replace("http://", "https://")
            val year = info.str("publishedDate")?.take(4)?.toIntOrNull()
            val lang = info.str("language")?.take(2)?.lowercase()
            out += CatalogCandidate(
                title = vTitle,
                author = authors,
                genres = categories,
                description = info.str("description"),
                coverUrl = cover,
                year = year,
                language = lang,
            )
        }
        if (out.size < 4) {
            val cleaned = trimmed.removePrefix("subject:").removePrefix("inauthor:").trim()
            val olItems = optional { searchOpenLibrary(cleaned, limit = maxResults.coerceAtMost(8)) }.orEmpty()
            olItems.forEach { doc ->
                val vTitle = doc.title ?: return@forEach
                val norm = ReleaseName.normalizeForMatch(vTitle)
                if (out.any { ReleaseName.normalizeForMatch(it.title) == norm }) return@forEach
                out += CatalogCandidate(
                    title = vTitle,
                    author = doc.author,
                    genres = doc.similarQueries.ifEmpty { listOfNotNull(doc.genre) },
                    description = doc.description,
                    coverUrl = doc.coverUrl,
                    year = doc.publicationYear,
                    language = null,
                )
            }
        }
        return out
    }

    private suspend fun fetchMeta(title: String, author: String?, language: String?): CachedMeta? {
        val query = listOfNotNull(title, author).joinToString(" ").trim()
        if (query.isBlank()) return null
        val gb = optional { searchGoogleBooks(query, language, maxResults = 5) }
        val matchedGb = gb?.firstOrNull { isGoodMatch(title, it.title) }
        if (matchedGb != null && !matchedGb.coverUrl.isNullOrBlank()) {
            return CachedMeta(matchedGb.title ?: title, matchedGb.author, matchedGb.coverUrl, matchedGb.publicationYear)
        }
        val ol = optional { searchOpenLibrary(query, limit = 5) }
        val matchedOl = ol?.firstOrNull { isGoodMatch(title, it.title) }
        if (matchedOl != null) {
            return CachedMeta(
                matchedOl.title ?: matchedGb?.title ?: title,
                matchedOl.author ?: matchedGb?.author,
                matchedOl.coverUrl ?: matchedGb?.coverUrl,
                matchedOl.publicationYear ?: matchedGb?.publicationYear,
            )
        }
        return matchedGb?.let { CachedMeta(it.title ?: title, it.author, it.coverUrl, it.publicationYear) }
    }

    private suspend fun searchGoogleBooks(query: String, language: String?, maxResults: Int): List<BookDetails> {
        return searchGoogleBooksRaw(query, language, maxResults).map { info ->
            val cover = (info["imageLinks"] as? JsonObject)
                ?.let { it.str("thumbnail") ?: it.str("smallThumbnail") }
                ?.replace("http://", "https://")
            val authors = stringList(info, "authors").joinToString(", ").takeIf { it.isNotBlank() }
            val categories = stringList(info, "categories")
            val isbn = info.objects("industryIdentifiers")
                .firstOrNull { it.str("type") == "ISBN_13" }?.str("identifier")
                ?: info.objects("industryIdentifiers").firstOrNull()?.str("identifier")
            BookDetails(
                title = info.str("title"),
                author = authors,
                description = info.str("description"),
                genre = categories.firstOrNull(),
                publicationYear = info.str("publishedDate")?.take(4)?.toIntOrNull(),
                coverUrl = cover,
                isbn = isbn,
                similarQueries = categories.take(2),
            )
        }
    }

    private suspend fun searchGoogleBooksRaw(query: String, language: String?, maxResults: Int): List<JsonObject> {
        val params = buildList {
            add("q" to query)
            add("maxResults" to maxResults.toString())
            if (language in setOf("fr", "en")) add("langRestrict" to language!!)
        }
        val url = "https://www.googleapis.com/books/v1/volumes?${queryParams(params)}"
        val root = http.execute(DirectRequest(url)).requireSuccess("Google Books").json("Google Books")
        return root.objects("items").mapNotNull { it["volumeInfo"] as? JsonObject }
    }

    private suspend fun searchOpenLibrary(query: String, limit: Int): List<BookDetails> {
        val params = listOf(
            "q" to query,
            "limit" to limit.toString(),
            "fields" to "title,author_name,cover_i,first_publish_year,subject,isbn",
        )
        val url = "https://openlibrary.org/search.json?${queryParams(params)}"
        val root = http.execute(DirectRequest(url)).requireSuccess("Open Library").json("Open Library")
        return root.objects("docs").map { doc ->
            val coverId = (doc["cover_i"] as? JsonPrimitive)?.intOrNull
            val subjects = stringList(doc, "subject")
            BookDetails(
                title = doc.str("title"),
                author = stringList(doc, "author_name").joinToString(", ").takeIf { it.isNotBlank() },
                genre = subjects.firstOrNull(),
                publicationYear = (doc["first_publish_year"] as? JsonPrimitive)?.intOrNull,
                coverUrl = coverId?.takeIf { it > 0 }?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                isbn = stringList(doc, "isbn").firstOrNull(),
                similarQueries = subjects.take(2),
            )
        }
    }

    private fun isGoodMatch(queryTitle: String, candidateTitle: String?): Boolean {
        if (candidateTitle.isNullOrBlank()) return false
        val q = ReleaseName.normalizeForMatch(queryTitle)
        val c = ReleaseName.normalizeForMatch(candidateTitle)
        if (q.isBlank() || c.isBlank()) return false
        if (q == c || c.contains(q) || q.contains(c)) return true
        val qTokens = q.split(' ').filter { it.length > 2 }.toSet()
        val cTokens = c.split(' ').filter { it.length > 2 }.toSet()
        if (qTokens.isEmpty() || cTokens.isEmpty()) return false
        val overlap = qTokens.intersect(cTokens).size
        return overlap.toDouble() / qTokens.size >= 0.6
    }

    private fun stringList(obj: JsonObject, key: String): List<String> =
        (obj[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.filter { it.isNotBlank() }
            .orEmpty()

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        withTimeoutOrNull(4500L) { block() }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

    companion object {
        private val semaphore = Semaphore(3)
        private val metaCache: MutableMap<String, CachedMeta> =
            Collections.synchronizedMap(LinkedHashMap(64, 0.75f, true))
    }
}
