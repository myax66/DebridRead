package io.github.debridread

import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import io.github.debridread.reader.DictionaryClient
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryClientTest {

    @Test
    fun parsesFrenchWiktionaryAndStripsHtml() = runTest {
        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                return DirectResponse(
                    200,
                    """{"fr":[{"partOfSpeech":"Nom commun","definitions":[{"definition":"<b>Action</b> de lire un <i>livre</i>."}]}]}""".toByteArray(),
                )
            }
        }
        val entry = DictionaryClient(transport).lookup("«Lecture»", preferredLang = "fr")
        assertNotNull(entry)
        assertEquals("lecture", entry!!.word)
        assertEquals("fr", entry.language)
        assertEquals("Nom commun", entry.partOfSpeech)
        assertEquals("Action de lire un livre.", entry.definitions.first())
    }

    @Test
    fun fallsBackToEnglishFreeDictionaryApi() = runTest {
        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse {
                return if (request.url.contains("dictionaryapi.dev")) {
                    DirectResponse(
                        200,
                        """[{"word":"solitude","meanings":[{"partOfSpeech":"noun","definitions":[{"definition":"The state of being alone."}]}]}]""".toByteArray(),
                    )
                } else {
                    DirectResponse(404, ByteArray(0))
                }
            }
        }
        val entry = DictionaryClient(transport).lookup("Solitude!", preferredLang = "en")
        assertNotNull(entry)
        assertEquals("en", entry!!.language)
        assertTrue(entry.definitions.first().contains("alone"))
    }

    @Test
    fun returnsNullCleanlyWhenOfflineOrNotFound() = runTest {
        val transport = object : DirectTransport {
            override suspend fun execute(request: DirectRequest): DirectResponse =
                DirectResponse(404, ByteArray(0))
        }
        assertNull(DictionaryClient(transport).lookup("inexistantxyz", preferredLang = "fr"))
    }
}
