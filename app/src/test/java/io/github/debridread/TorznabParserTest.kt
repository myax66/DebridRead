package io.github.debridread

import io.github.debridread.network.DirectFailure
import io.github.debridread.network.TorznabParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class TorznabParserTest {

    @Test
    fun parsesTorznabXml() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
              <channel>
                <title>Test Indexer</title>
                <item>
                  <title>Victor Hugo - Les Miserables [EPUB][FR]</title>
                  <guid>abc123</guid>
                  <link>https://indexer.example.org/dl/1</link>
                  <size>2456789</size>
                  <enclosure url="https://indexer.example.org/dl/1.torrent" length="2456789" type="application/x-bittorrent" />
                  <torznab:attr name="infohash" value="0123456789abcdef0123456789abcdef01234567" />
                  <torznab:attr name="seeders" value="42" />
                  <torznab:attr name="language" value="fr" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val results = TorznabParser.parseTorznab(xml, "Mon Indexeur")
        assertEquals(1, results.size)
        val r = results.first()
        assertEquals("Victor Hugo - Les Miserables [EPUB][FR]", r.title)
        assertEquals("0123456789abcdef0123456789abcdef01234567", r.infoHash)
        assertEquals(2456789L, r.sizeBytes)
        assertEquals(42, r.seeders)
        assertEquals("fr", r.language)
        assertEquals("https://indexer.example.org/dl/1.torrent", r.torrentUrl)
    }

    @Test
    fun parsesTorznabJson() {
        val json = """
            {
              "channel": {
                "item": [
                  {
                    "title": "Dune - Frank Herbert.epub",
                    "size": "1500000",
                    "enclosure": { "@attributes": { "url": "https://example.org/dune.torrent", "length": "1500000" } },
                    "torznab:attr": [
                      { "@attributes": { "name": "infohash", "value": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" } },
                      { "@attributes": { "name": "seeders", "value": "19" } }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val results = TorznabParser.parseTorznab(json, "JSON Feed")
        assertEquals(1, results.size)
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", results[0].infoHash)
        assertEquals(19, results[0].seeders)
    }

    @Test
    fun parsesJackettAndProwlarrJson() {
        val jackett = """
            {
              "Results": [
                {
                  "Title": "Germinal.epub",
                  "InfoHash": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                  "MagnetUri": "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                  "Size": 950000,
                  "Seeders": 7,
                  "Tracker": "OpenBooks"
                }
              ]
            }
        """.trimIndent()
        val jResults = TorznabParser.parseJackett(jackett)
        assertEquals(1, jResults.size)
        assertEquals("OpenBooks", jResults[0].tracker)
        assertEquals(7, jResults[0].seeders)

        val prowlarr = """
            [
              {
                "title": "Madame Bovary.pdf",
                "infoHash": "cccccccccccccccccccccccccccccccccccccccc",
                "downloadUrl": "https://prowlarr.local/download/1",
                "size": 3100000,
                "seeders": 12,
                "indexer": "LibIndex"
              }
            ]
        """.trimIndent()
        val pResults = TorznabParser.parseProwlarr(prowlarr)
        assertEquals(1, pResults.size)
        assertEquals("LibIndex", pResults[0].tracker)
        assertNull(pResults[0].magnet)
    }

    @Test
    fun rejectsDoctypeAndEntityXxe() {
        val evil = """<!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><rss><channel></channel></rss>"""
        try {
            TorznabParser.parseTorznab(evil, "Evil")
            fail("Should have rejected DOCTYPE/ENTITY")
        } catch (e: DirectFailure) {
            assertEquals("INVALID_RESPONSE", e.reason)
        }
    }

    @Test
    fun mapsAuthErrorXml() {
        val xml = """<error code="100" description="Incorrect user credentials" />"""
        try {
            TorznabParser.parseTorznab(xml, "AuthTest")
            fail("Should have thrown AUTH DirectFailure")
        } catch (e: DirectFailure) {
            assertEquals("AUTH", e.reason)
        }
    }
}
