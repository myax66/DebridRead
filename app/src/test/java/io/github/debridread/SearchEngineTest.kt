package io.github.debridread

import io.github.debridread.network.DirectFailure
import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import io.github.debridread.network.SearchEngine
import io.github.debridread.network.StandaloneConfig
import io.github.debridread.network.TorznabIndexerConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    @Test
    fun sortsCachedFirstDeduplicatesAndReportsPartialWarnings() = runTest {
        val hashCached = "1111111111111111111111111111111111111111"
        val hashUncached = "2222222222222222222222222222222222222222"

        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                return when {
                    request.url.contains("api.alldebrid.com/v4.1/magnet/status") ->
                        DirectResponse(200, """{"status":"success","data":{"magnets":[{"id":1,"hash":"$hashCached","statusCode":4}]}}""".toByteArray())
                    request.url.contains("idx1.example.org") ->
                        DirectResponse(
                            200,
                            """
                            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
                              <channel>
                                <item>
                                  <title>Dune Uncached [EPUB][FR]</title>
                                  <link>https://idx1.example.org/2.torrent</link>
                                  <torznab:attr name="infohash" value="$hashUncached"/>
                                  <torznab:attr name="seeders" value="99"/>
                                </item>
                                <item>
                                  <title>Dune Cached [EPUB][FR]</title>
                                  <link>https://idx1.example.org/1.torrent</link>
                                  <torznab:attr name="infohash" value="$hashCached"/>
                                  <torznab:attr name="seeders" value="2"/>
                                </item>
                              </channel>
                            </rss>
                            """.trimIndent().toByteArray(),
                        )
                    request.url.contains("idx2.example.org") ->
                        throw DirectFailure("Indexeur 2", "UNAVAILABLE")
                    else -> DirectResponse(200, """{"results":[]}""".toByteArray())
                }
            }
        }

        val config = StandaloneConfig(
            allDebridApiKey = "test-key",
            gutendexEnabled = false,
            indexers = listOf(
                TorznabIndexerConfig(id = "1", name = "Indexeur 1", url = "https://idx1.example.org/api", apiKey = "k1", delayMs = 0),
                TorznabIndexerConfig(id = "2", name = "Indexeur 2", url = "https://idx2.example.org/api", apiKey = "k2", delayMs = 0),
            ),
        )

        val page = SearchEngine(config, transport, enrichMetadata = false).search("Dune")
        assertTrue(page.partial)
        assertEquals(1, page.warnings.size)
        assertEquals(2, page.results.size)
        assertEquals(hashCached, page.results[0].infoHash)
        assertTrue(page.results[0].cached)
    }
}
