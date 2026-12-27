package io.github.debridread.network

import io.github.debridread.data.BookWithProgress
import io.github.debridread.domain.BookRecommendation
import io.github.debridread.domain.RecommendationFeed
import io.github.debridread.domain.ReleaseName
import io.github.debridread.domain.ShelfStatus
import kotlin.math.min
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local hybrid recommendation engine combining content-based matching (authors, genres, keywords,
 * language) with implicit/explicit reading signals (favorites, ratings, completion, reading time,
 * recency) and author diversity re-ranking.
 */
class RecommendationEngine(private val catalog: CatalogClient) {

    data class TasteProfile(
        val authorWeights: Map<String, Double>,
        val authorDisplayNames: Map<String, String>,
        val genreWeights: Map<String, Double>,
        val genreDisplayNames: Map<String, String>,
        val keywordWeights: Map<String, Double>,
        val preferredLanguage: String,
        val ownedNormalizedTitles: Set<String>,
        val seedBookTitles: List<String>,
        val isPersonalized: Boolean,
    )

    private val cacheLock = Mutex()
    private var cachedFingerprint: String? = null
    private var cachedFeed: RecommendationFeed? = null

    suspend fun recommend(
        books: List<BookWithProgress>,
        readingTimeMsByBook: Map<String, Long>,
        forceRefresh: Boolean = false,
        maxItems: Int = 12,
    ): RecommendationFeed {
        val fingerprint = computeFingerprint(books, readingTimeMsByBook)
        if (!forceRefresh) {
            cacheLock.withLock {
                if (cachedFingerprint == fingerprint && cachedFeed != null) {
                    return cachedFeed!!
                }
            }
        }

        // Cold start when library is empty
        if (books.isEmpty()) {
            val coldQueries = listOf("subject:Fiction", "inauthor:Jules Verne", "inauthor:Victor Hugo")
            val candidates = coroutineScope {
                coldQueries.map { q ->
                    async { catalog.searchCandidates(q, language = "fr", maxResults = 8) }
                }.awaitAll().flatten()
            }
            val emptyProfile = buildTasteProfile(emptyList(), emptyMap())
            val ranked = scoreAndRank(emptyProfile, candidates, maxItems = maxItems, maxPerAuthor = 2)
            val feed = RecommendationFeed(
                items = ranked,
                topGenres = emptyList(),
                topAuthors = emptyList(),
                isPersonalized = false,
            )
            cacheLock.withLock {
                cachedFingerprint = fingerprint
                cachedFeed = feed
            }
            return feed
        }

        // Fill missing genre/description on top 2 books in memory to improve cold metadata profiles
        val initialProfile = buildTasteProfile(books, readingTimeMsByBook)
        val enrichedBooks = if (initialProfile.genreWeights.isEmpty()) {
            val topIds = books
                .sortedByDescending { bookAffinity(it, readingTimeMsByBook[it.book.id] ?: 0L, System.currentTimeMillis()) }
                .filter { it.book.genre.isNullOrBlank() }
                .take(2)
                .map { it.book.id }
                .toSet()
            books.map { item ->
                if (item.book.id in topIds) {
                    val details = runCatching {
                        catalog.details(item.book.title, item.book.author, item.book.language)
                    }.getOrNull()
                    if (details != null && (!details.genre.isNullOrBlank() || !details.description.isNullOrBlank())) {
                        item.copy(
                            book = item.book.copy(
                                genre = item.book.genre ?: details.genre,
                                description = item.book.description ?: details.description,
                            ),
                        )
                    } else item
                } else item
            }
        } else books

        val profile = buildTasteProfile(enrichedBooks, readingTimeMsByBook)
        val topAuthorKeys = profile.authorWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }
        val topGenreKeys = profile.genreWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val queries = buildList {
            topAuthorKeys.forEach { key ->
                val display = profile.authorDisplayNames[key] ?: key
                add("inauthor:$display")
            }
            topGenreKeys.forEach { key ->
                val display = profile.genreDisplayNames[key] ?: key
                add("subject:$display")
            }
            if (isEmpty()) {
                profile.seedBookTitles.take(2).forEach { add(it) }
            }
            if (isEmpty()) add("subject:Fiction")
        }.distinct().take(5)

        val candidates = coroutineScope {
            queries.map { q ->
                async { catalog.searchCandidates(q, language = profile.preferredLanguage, maxResults = 10) }
            }.awaitAll().flatten()
        }

        val ranked = scoreAndRank(profile, candidates, maxItems = maxItems, maxPerAuthor = 2)
        val feed = RecommendationFeed(
            items = ranked,
            topGenres = topGenreKeys.mapNotNull { profile.genreDisplayNames[it] }.take(4),
            topAuthors = topAuthorKeys.mapNotNull { profile.authorDisplayNames[it] }.take(4),
            isPersonalized = true,
        )
        cacheLock.withLock {
            cachedFingerprint = fingerprint
            cachedFeed = feed
        }
        return feed
    }

    private fun computeFingerprint(
        books: List<BookWithProgress>,
        readingTimeMsByBook: Map<String, Long>,
    ): String = books
        .sortedBy { it.book.id }
        .joinToString("|") { item ->
            val b = item.book
            val tBucket = (readingTimeMsByBook[b.id] ?: 0L) / 600_000L // 10 min buckets
            "${b.id}:${b.rating}:${b.isFavorite}:${b.shelfStatus}:${b.genre.orEmpty()}:$tBucket"
        }

    companion object {
        private val TOKEN_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val GENRE_SPLIT_REGEX = Regex("[,/;>&]+")
        private const val THIRTY_DAYS_MS = 30L * 86_400_000L

        private val STOP_WORDS = setOf(
            // French
            "avec", "dans", "pour", "plus", "vous", "nous", "elle", "elles", "mais", "sont",
            "cette", "tout", "tous", "toute", "toutes", "comme", "sans", "sous", "leur", "leurs",
            "etre", "être", "avoir", "faire", "dire", "aller", "voir", "savoir", "aussi", "très",
            "tres", "bien", "encore", "aprés", "après", "avant", "entre", "dont", "vers", "chez",
            "livre", "roman", "tome", "histoire", "edition", "édition", "french", "chapitre",
            // English
            "with", "from", "that", "this", "have", "were", "what", "when", "where", "which",
            "their", "there", "about", "would", "could", "should", "into", "more", "some", "than",
            "then", "them", "these", "those", "very", "only", "over", "such", "also", "been",
            "book", "novel", "story", "edition", "author", "classic", "volume",
        )

        internal fun bookAffinity(
            item: BookWithProgress,
            readingTimeMs: Long,
            nowMs: Long,
        ): Double {
            val book = item.book
            val progress = item.progress
            var weight = 1.0
            weight += when (book.rating) {
                5 -> 3.0
                4 -> 1.8
                3 -> 0.5
                1, 2 -> -1.8
                else -> 0.0
            }
            if (book.isFavorite) weight += 2.5
            if (progress?.completed == true || book.shelfStatus == ShelfStatus.FINISHED.name) {
                weight += 1.5
            } else if ((progress?.overallProgress ?: 0f) >= 0.2f || book.shelfStatus == ShelfStatus.READING.name) {
                weight += 0.8
            }
            val minutes = readingTimeMs / 60_000.0
            weight += min(1.5, minutes / 60.0)
            val lastTouch = book.lastOpenedAt ?: book.addedAt
            if (nowMs - lastTouch in 0..THIRTY_DAYS_MS && weight > 0.0) {
                weight *= 1.25
            }
            return weight
        }

        fun buildTasteProfile(
            books: List<BookWithProgress>,
            readingTimeMsByBook: Map<String, Long>,
            nowMs: Long = System.currentTimeMillis(),
        ): TasteProfile {
            if (books.isEmpty()) {
                return TasteProfile(
                    authorWeights = emptyMap(),
                    authorDisplayNames = emptyMap(),
                    genreWeights = emptyMap(),
                    genreDisplayNames = emptyMap(),
                    keywordWeights = emptyMap(),
                    preferredLanguage = "fr",
                    ownedNormalizedTitles = emptySet(),
                    seedBookTitles = emptyList(),
                    isPersonalized = false,
                )
            }

            val authorWeights = mutableMapOf<String, Double>()
            val authorDisplay = mutableMapOf<String, String>()
            val genreWeights = mutableMapOf<String, Double>()
            val genreDisplay = mutableMapOf<String, String>()
            val keywordWeights = mutableMapOf<String, Double>()
            val langCounts = mutableMapOf<String, Double>()
            val ownedTitles = mutableSetOf<String>()
            val scoredBooks = mutableListOf<Pair<String, Double>>()

            for (item in books) {
                val book = item.book
                val affinity = bookAffinity(item, readingTimeMsByBook[book.id] ?: 0L, nowMs)
                val normTitle = ReleaseName.normalizeForMatch(book.title)
                if (normTitle.isNotBlank()) ownedTitles += normTitle
                scoredBooks += book.title to affinity

                book.language?.take(2)?.lowercase()?.takeIf { it.isNotBlank() }?.let { lang ->
                    langCounts[lang] = (langCounts[lang] ?: 0.0) + if (affinity > 0) affinity else 0.2
                }

                book.author?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { author ->
                    val key = normalizeKey(author)
                    if (key.isNotBlank()) {
                        authorWeights[key] = (authorWeights[key] ?: 0.0) + affinity
                        authorDisplay.putIfAbsent(key, author)
                    }
                }

                extractGenres(book.genre).forEach { g ->
                    val key = normalizeKey(g)
                    if (key.isNotBlank()) {
                        genreWeights[key] = (genreWeights[key] ?: 0.0) + affinity
                        genreDisplay.putIfAbsent(key, g)
                    }
                }

                if (affinity > 0.0) {
                    val kwSource = listOfNotNull(book.title, book.description).joinToString(" ")
                    extractKeywords(kwSource).take(24).forEach { kw ->
                        keywordWeights[kw] = (keywordWeights[kw] ?: 0.0) + affinity
                    }
                }
            }

            val preferredLang = langCounts.maxByOrNull { it.value }?.key ?: "fr"
            val seeds = scoredBooks
                .filter { it.second > 0.0 }
                .sortedByDescending { it.second }
                .take(2)
                .map { it.first }

            return TasteProfile(
                authorWeights = authorWeights,
                authorDisplayNames = authorDisplay,
                genreWeights = genreWeights,
                genreDisplayNames = genreDisplay,
                keywordWeights = keywordWeights,
                preferredLanguage = preferredLang,
                ownedNormalizedTitles = ownedTitles,
                seedBookTitles = seeds,
                isPersonalized = true,
            )
        }

        fun scoreAndRank(
            profile: TasteProfile,
            candidates: List<CatalogClient.CatalogCandidate>,
            maxItems: Int = 12,
            maxPerAuthor: Int = 2,
        ): List<BookRecommendation> {
            val maxAuthorAbs = profile.authorWeights.values.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: 1.0
            val maxGenreAbs = profile.genreWeights.values.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0.0 } ?: 1.0
            val totalKwWeight = profile.keywordWeights.values.sum().takeIf { it > 0.0 } ?: 1.0

            val seenTitles = mutableSetOf<String>()
            val scored = mutableListOf<BookRecommendation>()

            for (c in candidates) {
                val normTitle = ReleaseName.normalizeForMatch(c.title)
                if (normTitle.isBlank() || normTitle in profile.ownedNormalizedTitles || normTitle in seenTitles) {
                    continue
                }
                seenTitles += normTitle

                var authorScore = 0.0
                var bestAuthorMatch: Pair<String, Double>? = null
                c.author?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { author ->
                    val key = normalizeKey(author)
                    val w = profile.authorWeights[key] ?: 0.0
                    if (w != 0.0) {
                        val normW = (w / maxAuthorAbs).coerceIn(-1.0, 1.0)
                        if (kotlin.math.abs(normW) > kotlin.math.abs(authorScore)) {
                            authorScore = normW
                        }
                        if (normW > 0.0 && (bestAuthorMatch == null || normW > bestAuthorMatch!!.second)) {
                            bestAuthorMatch = (profile.authorDisplayNames[key] ?: author) to normW
                        }
                    }
                }

                var genreScore = 0.0
                var bestGenreMatch: Pair<String, Double>? = null
                c.genres.flatMap { extractGenres(it) }.forEach { g ->
                    val key = normalizeKey(g)
                    val w = profile.genreWeights[key] ?: 0.0
                    if (w != 0.0) {
                        val normW = (w / maxGenreAbs).coerceIn(-1.0, 1.0)
                        if (normW > genreScore) genreScore = normW
                        if (normW > 0.0 && (bestGenreMatch == null || normW > bestGenreMatch!!.second)) {
                            bestGenreMatch = (profile.genreDisplayNames[key] ?: g) to normW
                        }
                    }
                }

                val kwOverlap = if (profile.keywordWeights.isNotEmpty()) {
                    val kw = extractKeywords(listOfNotNull(c.title, c.description).joinToString(" "))
                    val matched = kw.sumOf { profile.keywordWeights[it] ?: 0.0 }
                    (matched / totalKwWeight * 4.0).coerceIn(0.0, 1.0)
                } else 0.0

                val langBonus = if (!c.language.isNullOrBlank() && c.language.equals(profile.preferredLanguage, true)) 0.8 else 0.0
                val coverBonus = if (!c.coverUrl.isNullOrBlank()) 0.6 else 0.0
                val descBonus = if (!c.description.isNullOrBlank()) 0.4 else 0.0

                val totalScore = (4.0 * authorScore) + (3.0 * genreScore) + (2.2 * kwOverlap) + langBonus + coverBonus + descBonus

                val reason = when {
                    !profile.isPersonalized -> "Classique incontournable"
                    bestAuthorMatch != null && (4.0 * bestAuthorMatch!!.second) >= (3.0 * (bestGenreMatch?.second ?: 0.0)) ->
                        "Parce que vous aimez ${bestAuthorMatch!!.first}"
                    bestGenreMatch != null -> "Genre apprécié : ${bestGenreMatch!!.first}"
                    kwOverlap >= 0.15 -> "Proche de vos lectures"
                    else -> "Découverte recommandée"
                }

                scored += BookRecommendation(
                    title = c.title,
                    author = c.author,
                    genre = c.genres.firstOrNull(),
                    description = c.description,
                    coverUrl = c.coverUrl,
                    year = c.year,
                    language = c.language,
                    score = totalScore,
                    reason = reason,
                )
            }

            // Diversity re-ranking: limit books per author
            val authorCounts = mutableMapOf<String, Int>()
            val result = mutableListOf<BookRecommendation>()
            for (rec in scored.sortedByDescending { it.score }) {
                val authorKey = rec.author?.split(',')?.firstOrNull()?.let { normalizeKey(it) }.orEmpty()
                if (authorKey.isNotBlank()) {
                    val count = authorCounts[authorKey] ?: 0
                    if (count >= maxPerAuthor) continue
                    authorCounts[authorKey] = count + 1
                }
                result += rec
                if (result.size >= maxItems) break
            }
            return result
        }

        private fun normalizeKey(raw: String): String =
            ReleaseName.normalizeForMatch(raw)

        private fun extractGenres(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(GENRE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.length >= 3 }
                .distinct()
        }

        private fun extractKeywords(text: String): Set<String> {
            if (text.isBlank()) return emptySet()
            return text.lowercase()
                .split(TOKEN_SPLIT_REGEX)
                .filter { it.length >= 4 && it !in STOP_WORDS && !it.all { ch -> ch.isDigit() } }
                .toSet()
        }
    }
}
