package io.github.debridread

import io.github.debridread.data.BookEntity
import io.github.debridread.data.BookWithProgress
import io.github.debridread.data.ReadingProgressEntity
import io.github.debridread.domain.ShelfStatus
import io.github.debridread.network.CatalogClient
import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import io.github.debridread.network.RecommendationEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    @Test
    fun buildTasteProfileWeightsFavoritesRatingsTimeAndNegativeFeedback() {
        val now = 1_000_000_000_000L
        val books = listOf(
            BookWithProgress(
                book = BookEntity(
                    id = "b1",
                    title = "Vingt mille lieues sous les mers",
                    author = "Jules Verne",
                    genre = "Science Fiction, Aventure",
                    language = "fr",
                    description = "Exploration sous-marine extraordinaire du capitaine Nemo.",
                    rating = 5,
                    isFavorite = true,
                    shelfStatus = ShelfStatus.FINISHED.name,
                    lastOpenedAt = now - 86_400_000L,
                ),
                progress = ReadingProgressEntity(bookId = "b1", overallProgress = 1.0f, completed = true),
            ),
            BookWithProgress(
                book = BookEntity(
                    id = "b2",
                    title = "Mauvais roman oublié",
                    author = "Auteur Rejeté",
                    genre = "Horreur",
                    language = "fr",
                    rating = 1,
                    isFavorite = false,
                    shelfStatus = ShelfStatus.TO_READ.name,
                    lastOpenedAt = now - 100L * 86_400_000L,
                ),
                progress = null,
            ),
        )
        val times = mapOf("b1" to 90L * 60_000L) // 1h30 -> +1.5

        val profile = RecommendationEngine.buildTasteProfile(books, times, nowMs = now)
        assertTrue(profile.isPersonalized)
        assertEquals("fr", profile.preferredLanguage)
        assertTrue("Expected positive weight for Jules Verne", (profile.authorWeights["jules verne"] ?: 0.0) > 8.0)
        assertTrue("Expected negative weight for Auteur Rejeté", (profile.authorWeights["auteur rejete"] ?: 0.0) < 0.0)
        assertTrue("Expected negative weight for Horreur", (profile.genreWeights["horreur"] ?: 0.0) < 0.0)
        assertTrue(profile.ownedNormalizedTitles.contains("vingt mille lieues sous les mers"))
        assertTrue(profile.keywordWeights.containsKey("exploration") || profile.keywordWeights.containsKey("capitaine"))
    }

    @Test
    fun scoreAndRankFiltersOwnedEnforcesDiversityAndExplainsReasons() {
        val books = listOf(
            BookWithProgress(
                book = BookEntity(
                    id = "b1",
                    title = "Vingt mille lieues sous les mers",
                    author = "Jules Verne",
                    genre = "Aventure",
                    language = "fr",
                    description = "Voyage extraordinaire sous les océans.",
                    rating = 5,
                    isFavorite = true,
                    shelfStatus = ShelfStatus.FINISHED.name,
                ),
                progress = ReadingProgressEntity(bookId = "b1", overallProgress = 1.0f, completed = true),
            ),
        )
        val profile = RecommendationEngine.buildTasteProfile(books, mapOf("b1" to 60L * 60_000L))
        val candidates = listOf(
            // Already owned -> must be excluded
            CatalogClient.CatalogCandidate(
                title = "Vingt mille lieues sous les mers",
                author = "Jules Verne",
                genres = listOf("Aventure"),
                description = "Classique",
                coverUrl = "https://img/owned.jpg",
                year = 1870,
                language = "fr",
            ),
            // Three books by Jules Verne -> max 2 should remain due to diversity cap
            CatalogClient.CatalogCandidate(
                title = "L'Île mystérieuse",
                author = "Jules Verne",
                genres = listOf("Aventure"),
                description = "Un grand voyage extraordinaire sur une île.",
                coverUrl = "https://img/1.jpg",
                year = 1875,
                language = "fr",
            ),
            CatalogClient.CatalogCandidate(
                title = "Voyage au centre de la Terre",
                author = "Jules Verne",
                genres = listOf("Aventure"),
                description = "Une expédition extraordinaire.",
                coverUrl = "https://img/2.jpg",
                year = 1864,
                language = "fr",
            ),
            CatalogClient.CatalogCandidate(
                title = "De la Terre à la Lune",
                author = "Jules Verne",
                genres = listOf("Aventure"),
                description = "Aventure spatiale.",
                coverUrl = "https://img/3.jpg",
                year = 1865,
                language = "fr",
            ),
            // Genre match by another author
            CatalogClient.CatalogCandidate(
                title = "Les Trois Mousquetaires",
                author = "Alexandre Dumas",
                genres = listOf("Aventure"),
                description = "Roman de cape et d'épée.",
                coverUrl = "https://img/dumas.jpg",
                year = 1844,
                language = "fr",
            ),
        )

        val ranked = RecommendationEngine.scoreAndRank(profile, candidates, maxItems = 10, maxPerAuthor = 2)
        assertFalse(ranked.any { it.title == "Vingt mille lieues sous les mers" })
        assertEquals(2, ranked.count { it.author == "Jules Verne" })
        assertTrue(ranked.any { it.author == "Alexandre Dumas" })
        assertTrue(ranked.first().reason.contains("Jules Verne"))
        val dumasRec = ranked.first { it.author == "Alexandre Dumas" }
        assertTrue(dumasRec.reason.contains("Aventure"))
    }

    @Test
    fun recommendEndToEndWithMockTransport() = runTest {
        val mockTransport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                val json = """
                    {
                      "items": [
                        {
                          "volumeInfo": {
                            "title": "Les Misérables",
                            "authors": ["Victor Hugo"],
                            "categories": ["Fiction"],
                            "description": "Un chef-d'œuvre français.",
                            "publishedDate": "1862",
                            "language": "fr",
                            "imageLinks": {"thumbnail": "http://books.example/miserables.jpg"}
                          }
                        },
                        {
                          "volumeInfo": {
                            "title": "Notre-Dame de Paris",
                            "authors": ["Victor Hugo"],
                            "categories": ["Fiction"],
                            "publishedDate": "1831",
                            "language": "fr"
                          }
                        }
                      ]
                    }
                """.trimIndent()
                return DirectResponse(200, json.toByteArray(Charsets.UTF_8))
            }
        }
        val engine = RecommendationEngine(CatalogClient(mockTransport))

        // Cold start
        val coldFeed = engine.recommend(emptyList(), emptyMap(), forceRefresh = true)
        assertFalse(coldFeed.isPersonalized)
        assertTrue(coldFeed.items.isNotEmpty())
        assertEquals("Classique incontournable", coldFeed.items.first().reason)

        // Personalized
        val library = listOf(
            BookWithProgress(
                book = BookEntity(
                    id = "h1",
                    title = "Les Misérables",
                    author = "Victor Hugo",
                    genre = "Fiction",
                    language = "fr",
                    rating = 5,
                    isFavorite = true,
                ),
            ),
        )
        val personalFeed = engine.recommend(library, emptyMap(), forceRefresh = true)
        assertTrue(personalFeed.isPersonalized)
        assertFalse(personalFeed.items.any { it.title == "Les Misérables" })
        assertTrue(personalFeed.items.any { it.title == "Notre-Dame de Paris" })
        assertEquals("Victor Hugo", personalFeed.topAuthors.first())
    }
}
