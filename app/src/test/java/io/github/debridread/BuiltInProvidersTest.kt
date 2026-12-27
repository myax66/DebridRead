package io.github.debridread

import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import io.github.debridread.network.SearchEngine
import io.github.debridread.network.SetupProblem
import io.github.debridread.network.StandaloneConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BuiltInProvidersTest {

    @Test
    fun builtInDefaultsMatchDebridBooksEbookCategoriesAndDelays() {
        val config = StandaloneConfig(
            c411ApiKey = "c411-secret",
            yggrebornPasskey = "ygg-passkey",
            v3xApiKey = "v3x-secret",
        ).validate()

        assertTrue(config.hasTorrentSources)
        val builtIns = config.builtInIndexers()
        assertEquals(3, builtIns.size)

        val c411 = builtIns.first { it.name == "C411" }
        assertEquals("builtin:c411", c411.id)
        assertEquals("https://c411.org/api/torznab", c411.url)
        assertEquals("7020", c411.categories)
        assertEquals(4100L, c411.delayMs)
        assertEquals("fr", c411.language)

        val ygg = builtIns.first { it.name == "YggReborn" }
        assertEquals("builtin:yggreborn", ygg.id)
        assertEquals("https://api.yggreborn.org/api", ygg.url)
        assertEquals("7100", ygg.categories)
        assertEquals(2100L, ygg.delayMs)
        assertEquals("fr", ygg.language)

        val v3x = builtIns.first { it.name == "V3X" }
        assertEquals("builtin:v3x", v3x.id)
        assertEquals("https://api.v3x.club/torznab/api", v3x.url)
        assertEquals("7020", v3x.categories)
        assertEquals(2000L, v3x.delayMs)
        assertEquals("fr", v3x.language)
    }

    @Test
    fun validatesBuiltInProviderUrlsAndKeys() {
        try {
            StandaloneConfig(c411ApiKey = "bad key with spaces").validate()
            fail("Expected SetupProblem for key with whitespace")
        } catch (_: SetupProblem) {
            // Expected
        }

        try {
            StandaloneConfig(v3xApiKey = "valid", v3xUrl = "http://public.example.org/api").validate()
            fail("Expected SetupProblem for public HTTP endpoint")
        } catch (_: SetupProblem) {
            // Expected
        }

        val empty = StandaloneConfig()
        assertTrue(empty.builtInIndexers().isEmpty())
        assertFalse(empty.hasTorrentSources)
    }

    @Test
    fun searchEngineQueriesAllThreeProvidersWithExpectedCategoriesAndLanguageFallback() = runTest {
        val cachedHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val yggHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val v3xHash = "cccccccccccccccccccccccccccccccccccccccc"
        val recordedUrls = mutableListOf<String>()

        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                recordedUrls += request.url
                return when {
                    request.url.contains("api.alldebrid.com/v4.1/magnet/status") ->
                        DirectResponse(200, """{"status":"success","data":{"magnets":[{"id":1,"hash":"$cachedHash","statusCode":4}]}}""".toByteArray())
                    request.url.startsWith("https://c411.org/api/torznab") ->
                        DirectResponse(
                            200,
                            """
                            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
                              <channel>
                                <item>
                                  <title>Victor Hugo - Les Miserables [EPUB]</title>
                                  <link>https://c411.org/dl/1.torrent</link>
                                  <torznab:attr name="infohash" value="$cachedHash"/>
                                  <torznab:attr name="seeders" value="3"/>
                                </item>
                              </channel>
                            </rss>
                            """.trimIndent().toByteArray(),
                        )
                    request.url.startsWith("https://api.yggreborn.org/api") ->
                        DirectResponse(
                            200,
                            """
                            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
                              <channel>
                                <item>
                                  <title>Dune [EN] [EPUB]</title>
                                  <link>https://api.yggreborn.org/dl/2.torrent</link>
                                  <torznab:attr name="infohash" value="$yggHash"/>
                                  <torznab:attr name="seeders" value="50"/>
                                </item>
                              </channel>
                            </rss>
                            """.trimIndent().toByteArray(),
                        )
                    request.url.startsWith("https://api.v3x.club/torznab/api") ->
                        DirectResponse(
                            200,
                            """
                            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
                              <channel>
                                <item>
                                  <title>Germinal [EPUB]</title>
                                  <link>https://api.v3x.club/dl/3.torrent</link>
                                  <torznab:attr name="infohash" value="$v3xHash"/>
                                  <torznab:attr name="seeders" value="25"/>
                                </item>
                              </channel>
                            </rss>
                            """.trimIndent().toByteArray(),
                        )
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
        }

        val config = StandaloneConfig(
            allDebridApiKey = "ad-key",
            gutendexEnabled = false,
            c411ApiKey = "c411-k",
            yggrebornPasskey = "ygg-k",
            v3xApiKey = "v3x-k",
        )

        val page = SearchEngine(config, transport, enrichMetadata = false).search("test")

        val c411Url = recordedUrls.single { it.startsWith("https://c411.org/api/torznab") }
        assertTrue(c411Url.contains("apikey=c411-k"))
        assertTrue(c411Url.contains("t=search"))
        assertTrue(c411Url.contains("cat=7020"))
        assertTrue(c411Url.contains("limit=40"))
        assertTrue(c411Url.contains("offset=0"))

        val yggUrl = recordedUrls.single { it.startsWith("https://api.yggreborn.org/api") }
        assertTrue(yggUrl.contains("apikey=ygg-k"))
        assertTrue(yggUrl.contains("cat=7100"))

        val v3xUrl = recordedUrls.single { it.startsWith("https://api.v3x.club/torznab/api") }
        assertTrue(v3xUrl.contains("apikey=v3x-k"))
        assertTrue(v3xUrl.contains("cat=7020"))

        assertEquals(3, page.results.size)
        // Cached hit from C411 sorted first despite fewer seeders
        assertEquals(cachedHash, page.results[0].infoHash)
        assertTrue(page.results[0].cached)
        assertEquals("fr", page.results[0].language)

        // Explicit [EN] tag on YggReborn preserved instead of forced to "fr"
        val yggItem = page.results.single { it.infoHash == yggHash }
        assertEquals("en", yggItem.language)

        // Untagged item on V3X defaults to "fr"
        val v3xItem = page.results.single { it.infoHash == v3xHash }
        assertEquals("fr", v3xItem.language)
    }
}
