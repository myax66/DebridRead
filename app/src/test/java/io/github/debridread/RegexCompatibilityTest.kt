package io.github.debridread

import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.ReleaseName
import io.github.debridread.network.AllDebridClient
import io.github.debridread.network.DirectFailure
import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import io.github.debridread.network.RecommendationEngine
import io.github.debridread.network.SearchEngine
import io.github.debridread.network.StandaloneConfig
import io.github.debridread.network.TorznabIndexerConfig
import io.github.debridread.network.TorznabParser
import io.github.debridread.reader.DictionaryClient
import io.github.debridread.reader.TextBookParser
import io.github.debridread.reader.TtsTextSplitter
import java.lang.reflect.Field
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RegexCompatibilityTest {

    @Test
    fun allRegexPatternsAreIcu4cSafe() {
        val objectsToInspect = listOf(
            ReleaseName,
            FormatUtils,
            TorznabParser,
            AllDebridClient.Companion,
            TextBookParser,
            TtsTextSplitter,
            DictionaryClient.Companion,
            RecommendationEngine.Companion,
        )
        val checked = mutableListOf<String>()

        fun checkPattern(label: String, pattern: String) {
            checked += "$label=$pattern"
            assertIcuSafeRegex(label, pattern)
        }

        for (target in objectsToInspect) {
            val clazz = target.javaClass
            clazz.declaredFields.forEach { field: Field ->
                field.isAccessible = true
                val value = runCatching { field.get(target) }.getOrNull() ?: return@forEach
                when (value) {
                    is Regex -> checkPattern("${clazz.simpleName}.${field.name}", value.pattern)
                    is Map<*, *> -> value.forEach { (k, v) ->
                        if (v is Regex) checkPattern("${clazz.simpleName}.${field.name}[$k]", v.pattern)
                    }
                }
            }
        }
        assertTrue("Expected to inspect multiple Regex patterns", checked.size >= 10)
    }

    /**
     * Checks Android ICU4C stricter syntax rules:
     * - Outside character classes [...], bare unescaped ']' is forbidden.
     * - Outside character classes [...], bare unescaped '}' is forbidden unless closing a valid quantifier {m}, {m,}, or {m,n}.
     */
    private fun assertIcuSafeRegex(label: String, pattern: String) {
        var i = 0
        var inCharClass = false
        while (i < pattern.length) {
            val ch = pattern[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (inCharClass) {
                if (ch == ']') inCharClass = false
                i++
                continue
            }
            when (ch) {
                '[' -> inCharClass = true
                ']' -> fail("ICU4C unsafe unescaped ']' in $label: $pattern")
                '{' -> {
                    val close = pattern.indexOf('}', i + 1)
                    if (close < 0) fail("Unclosed '{' in $label: $pattern")
                    val body = pattern.substring(i + 1, close)
                    if (!Regex("^\\d+(,\\d*)?$").matches(body)) {
                        fail("ICU4C unsafe '{$body}' in $label: $pattern")
                    }
                    i = close
                }
                '}' -> fail("ICU4C unsafe unescaped '}' in $label: $pattern")
            }
            i++
        }
    }

    @Test
    fun releaseNameStripsSquareRoundAndCurlyBrackets() {
        val parsed = ReleaseName.parse("Victor Hugo - Les Misérables [EPUB] (1862) {TeamX}")
        assertEquals("Les Misérables", parsed.title)
        assertEquals("Victor Hugo", parsed.author)
        assertFalse(parsed.title.contains("{"))
        assertFalse(parsed.title.contains("}"))
        assertFalse(parsed.title.contains("["))
    }

    @Test
    fun directResponseJsonWrapsNonJsonErrorsAsDirectFailure() {
        val htmlResp = DirectResponse(200, "<html><body>Cloudflare error</body></html>".toByteArray())
        try {
            htmlResp.json("TestService")
            fail("Expected DirectFailure for non-JSON body")
        } catch (e: DirectFailure) {
            assertEquals("TestService", e.service)
            assertEquals("INVALID_RESPONSE", e.reason)
        }
    }

    @Test
    fun searchEngineDeduplicatesDuplicateIdsSafely() = runTest {
        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                return DirectResponse(
                    200,
                    """
                    <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
                      <channel>
                        <item>
                          <title>Candide [EPUB]</title>
                          <link>https://idx.example.org/candide.torrent</link>
                        </item>
                        <item>
                          <title>Candide [EPUB]</title>
                          <link>https://idx.example.org/candide.torrent</link>
                        </item>
                      </channel>
                    </rss>
                    """.trimIndent().toByteArray(),
                )
            }
        }
        val config = StandaloneConfig(
            gutendexEnabled = false,
            indexers = listOf(
                TorznabIndexerConfig(
                    id = "1",
                    name = "TestIdx",
                    url = "https://idx.example.org/api",
                    apiKey = "k",
                    delayMs = 0,
                ),
            ),
        )
        val page = SearchEngine(config, transport, enrichMetadata = false).search("Candide")
        assertEquals(1, page.results.size)
    }
}
