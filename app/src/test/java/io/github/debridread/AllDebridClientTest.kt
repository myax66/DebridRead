package io.github.debridread

import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.ResolverItem
import io.github.debridread.network.AllDebridClient
import io.github.debridread.network.DirectFailure
import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectResponse
import io.github.debridread.network.DirectTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AllDebridClientTest {

    private class FakeTransport(val handler: (DirectRequest) -> DirectResponse) : DirectTransport {
        val calls = mutableListOf<DirectRequest>()
        override suspend fun execute(request: DirectRequest): DirectResponse {
            calls += request
            return handler(request)
        }
    }

    @Test
    fun validatePremiumAccount() = runTest {
        val transport = FakeTransport {
            DirectResponse(200, """{"status":"success","data":{"user":{"username":"lecteur","isPremium":true}}}""".toByteArray())
        }
        val account = AllDebridClient("secret-key", transport, pollDelayMs = 0L).validate()
        assertEquals("lecteur", account.username)
        assertTrue(account.isPremium)
    }

    @Test
    fun validateRejectsNonPremiumAndBadKey() = runTest {
        val nonPrem = FakeTransport {
            DirectResponse(200, """{"status":"success","data":{"user":{"username":"free","isPremium":false}}}""".toByteArray())
        }
        try {
            AllDebridClient("key", nonPrem, pollDelayMs = 0L).validate()
            fail("Expected PREMIUM error")
        } catch (e: DirectFailure) {
            assertEquals("PREMIUM", e.reason)
        }

        val badKey = FakeTransport {
            DirectResponse(200, """{"status":"error","error":{"code":"AUTH_BAD_APIKEY","message":"bad"}}""".toByteArray())
        }
        try {
            AllDebridClient("bad", badKey, pollDelayMs = 0L).validate()
            fail("Expected AUTH error")
        } catch (e: DirectFailure) {
            assertEquals("AUTH", e.reason)
        }
    }

    @Test
    fun readyHashesReturnsLowercaseSet() = runTest {
        val transport = FakeTransport {
            DirectResponse(
                200,
                """{"status":"success","data":{"magnets":[
                    {"id":1,"hash":"AABBCCDDEEFF00112233445566778899AABBCCDD","statusCode":4},
                    {"id":2,"hash":"1111111111111111111111111111111111111111","statusCode":1}
                ]}}""".toByteArray(),
            )
        }
        val ready = AllDebridClient("key", transport, pollDelayMs = 0L).readyHashes()
        assertEquals(setOf("aabbccddeeff00112233445566778899aabbccdd"), ready)
    }

    @Test
    fun resolveHandlesSingleObjectStatusAndUnencodedCdnUrls() = runTest {
        val hash = "aabbccddeeff00112233445566778899aabbccdd"
        val transport = FakeTransport { req ->
            when {
                req.url.endsWith("/v4.1/magnet/status") && req.body?.toString(Charsets.UTF_8).orEmpty().contains("id=") ->
                    // Real AllDebrid v4.1 single-object shape when querying by id
                    DirectResponse(
                        200,
                        """{"status":"success","data":{"magnets":{"id":99,"filename":"Les Miserables","hash":"$hash","statusCode":4,"ready":true}}}""".toByteArray(),
                    )
                req.url.endsWith("/v4.1/magnet/status") ->
                    // Real AllDebrid empty account shape
                    DirectResponse(200, """{"status":"success","data":{"magnets":{}}}""".toByteArray())
                req.url.endsWith("/v4/magnet/upload") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":[{"id":99,"hash":"$hash"}]}}""".toByteArray())
                req.url.endsWith("/v4/magnet/files") ->
                    DirectResponse(
                        200,
                        """{"status":"success","data":{"magnets":{"id":99,"files":[
                            {"n":"pack","e":[
                                {"n":"cover.jpg","l":"https://alldebrid.com/f/img","s":5000},
                                {"n":"Les Miserables [EPUB].epub","l":"https://alldebrid.com/f/b1","s":120000},
                                {"filename":"Guide.pdf","link":"https://alldebrid.com/f/b2","size":"340000"}
                            ]}
                        ]}}}""".toByteArray(),
                    )
                req.url.endsWith("/v4/link/unlock") -> {
                    val body = req.body?.toString(Charsets.UTF_8).orEmpty()
                    val url = if (body.contains("b1")) {
                        "https://cdn.alldebrid.com/Les Miserables [EPUB].epub"
                    } else {
                        "https://cdn.alldebrid.com/Guide.pdf"
                    }
                    DirectResponse(200, """{"status":"success","data":{"link":"$url"}}""".toByteArray())
                }
                else -> error("Unexpected request: ${req.url}")
            }
        }
        val res = AllDebridClient("key", transport, pollDelayMs = 0L).resolve(
            ResolverItem(hash = hash, name = "Mon Pack Ebooks"),
        )
        assertTrue(res.ready)
        assertEquals(2, res.files.size)
        assertEquals(EbookFormat.PDF, res.files[0].format)
        assertEquals(EbookFormat.EPUB, res.files[1].format)
        assertFalse(res.files[0].isArchive)
        assertEquals("https://cdn.alldebrid.com/Les Miserables [EPUB].epub", res.files[1].downloadUrl)
    }

    @Test
    fun resolvePollsUntilReadyAndParsesKeyedMagnetsDictionary() = runTest {
        val hash = "1122334455667788990011223344556677889900"
        var statusChecks = 0
        val transport = FakeTransport { req ->
            when {
                req.url.endsWith("/v4.1/magnet/status") && req.body?.toString(Charsets.UTF_8).orEmpty().contains("id=") -> {
                    statusChecks++
                    val code = if (statusChecks < 3) 1 else 4
                    DirectResponse(
                        200,
                        """{"status":"success","data":{"magnets":{"77":{"id":77,"hash":"$hash","statusCode":$code}}}}""".toByteArray(),
                    )
                }
                req.url.endsWith("/v4.1/magnet/status") ->
                    DirectResponse(
                        200,
                        """{"status":"success","data":{"magnets":{"77":{"id":77,"hash":"$hash","statusCode":1}}}}""".toByteArray(),
                    )
                req.url.endsWith("/v4/magnet/files") ->
                    DirectResponse(
                        200,
                        """{"status":"success","data":{"magnets":[{"id":77,"files":[{"n":"roman.epub","l":"https://alldebrid.com/f/r","s":50000}]}]}}""".toByteArray(),
                    )
                req.url.endsWith("/v4/link/unlock") ->
                    DirectResponse(200, """{"status":"success","data":{"link":"https://cdn.alldebrid.com/roman.epub"}}""".toByteArray())
                else -> error("Unexpected request: ${req.url}")
            }
        }
        val res = AllDebridClient("key", transport, pollDelayMs = 0L).resolve(ResolverItem(hash = hash, name = "Roman"))
        assertTrue(res.ready)
        assertEquals(3, statusChecks)
        assertEquals(1, res.files.size)
        assertEquals("roman.epub", res.files[0].filename)
    }

    @Test
    fun resolveHandlesDirect302RedirectToMagnet() = runTest {
        val hash = "cafebabecafebabecafebabecafebabecafebabe"
        val transport = FakeTransport { req ->
            when {
                req.url.startsWith("https://tracker.example.org/dl") -> {
                    assertFalse(req.followRedirects)
                    DirectResponse(302, ByteArray(0), location = "magnet:?xt=urn:btih:$hash&dn=Livre")
                }
                req.url.endsWith("/v4.1/magnet/status") && req.body?.toString(Charsets.UTF_8).orEmpty().contains("id=") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":{"id":12,"hash":"$hash","statusCode":4}}}""".toByteArray())
                req.url.endsWith("/v4.1/magnet/status") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":[]}}""".toByteArray())
                req.url.endsWith("/v4/magnet/upload") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":[{"id":12,"hash":"$hash"}]}}""".toByteArray())
                req.url.endsWith("/v4/magnet/files") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":{"id":12,"files":[{"n":"livre.epub","l":"https://alldebrid.com/f/l","s":12345}]}}}""".toByteArray())
                req.url.endsWith("/v4/link/unlock") ->
                    DirectResponse(200, """{"status":"success","data":{"link":"https://cdn.alldebrid.com/livre.epub"}}""".toByteArray())
                else -> error("Unexpected request: ${req.url}")
            }
        }
        val res = AllDebridClient("key", transport, pollDelayMs = 0L).resolve(
            ResolverItem(torrentUrl = "https://tracker.example.org/dl?id=1", name = "Livre"),
        )
        assertTrue(res.ready)
        assertEquals("livre.epub", res.files.single().filename)
    }

    @Test
    fun resolveFallsBackToZipArchiveWhenNoDirectEbook() = runTest {
        val hash = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
        val transport = FakeTransport { req ->
            when {
                req.url.endsWith("/v4.1/magnet/status") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":{"id":5,"hash":"$hash","statusCode":4}}}""".toByteArray())
                req.url.endsWith("/v4/magnet/files") ->
                    DirectResponse(200, """{"status":"success","data":{"magnets":[{"id":5,"files":[{"n":"collection.zip","l":"https://alldebrid.com/f/z","s":900000}]}]}}""".toByteArray())
                req.url.endsWith("/v4/link/unlock") ->
                    DirectResponse(200, """{"status":"success","data":{"link":"https://cdn.alldebrid.com/collection.zip"}}""".toByteArray())
                else -> error("Unexpected: ${req.url}")
            }
        }
        val res = AllDebridClient("key", transport, pollDelayMs = 0L).resolve(ResolverItem(hash = hash, name = "Collection"))
        assertTrue(res.ready)
        assertEquals(1, res.files.size)
        assertTrue(res.files[0].isArchive)
    }
}
