package io.github.debridread.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class TorrentResult(
    val title: String,
    val infoHash: String? = null,
    val magnet: String? = null,
    val torrentUrl: String? = null,
    val sizeBytes: Long = 0L,
    val seeders: Int = 0,
    val tracker: String,
    val language: String? = null,
)

/** Parses Torznab XML (via Jsoup XML parser with XXE guard), Torznab JSON, Jackett JSON, and Prowlarr JSON. */
object TorznabParser {
    private val entityGuard = Regex("(?i)<!DOCTYPE|<!ENTITY")
    private val infoHashRegex = Regex("(?i)^[a-f0-9]{40}$")
    private val btihRegex = Regex("(?i)btih:([a-f0-9]{40})")

    fun parseTorznab(body: String, sourceName: String): List<TorrentResult> {
        val trimmed = body.trimStart()
        if (trimmed.startsWith("{")) {
            return parseTorznabJson(trimmed, sourceName)
        }
        if (entityGuard.containsMatchIn(body)) {
            throw DirectFailure(sourceName, "INVALID_RESPONSE")
        }
        val doc = Jsoup.parse(body, "", Parser.xmlParser())
        val errorEl = doc.selectFirst("error")
        if (errorEl != null) {
            val code = errorEl.attr("code").toIntOrNull()
            val reason = if (code in setOf(100, 101, 102)) "AUTH" else "UNAVAILABLE"
            throw DirectFailure(sourceName, reason)
        }
        return doc.select("item").take(1000).mapNotNull { item ->
            val attrs = mutableMapOf<String, String>()
            item.getElementsByTag("torznab:attr").forEach { attr ->
                attrs[attr.attr("name").lowercase()] = attr.attr("value")
            }
            item.getElementsByTag("newznab:attr").forEach { attr ->
                attrs.putIfAbsent(attr.attr("name").lowercase(), attr.attr("value"))
            }
            val enclosure = item.selectFirst("enclosure")
            val title = item.selectFirst("title")?.text()
            val guid = item.selectFirst("guid")?.text()
            val link = enclosure?.attr("url")?.takeIf { it.isNotBlank() }
                ?: item.selectFirst("link")?.text()
            val size = item.selectFirst("size")?.text()
                ?: attrs["size"]
                ?: enclosure?.attr("length")
            buildResult(
                title = title,
                rawHash = attrs["infohash"] ?: guid,
                rawMagnet = attrs["magneturl"],
                rawLink = link,
                rawSize = size,
                rawSeeders = attrs["seeders"],
                tracker = sourceName,
                language = attrs["language"],
            )
        }
    }

    private fun parseTorznabJson(body: String, sourceName: String): List<TorrentResult> {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw DirectFailure(sourceName, "INVALID_RESPONSE", cause = e)
        }
        if (root["error"] != null) throw DirectFailure(sourceName, "AUTH")
        val channel = (root["rss"] as? JsonObject)?.get("channel") as? JsonObject
            ?: root["channel"] as? JsonObject
            ?: throw DirectFailure(sourceName, "INVALID_RESPONSE")
        val items = channel.objects("item")
        return items.take(1000).mapNotNull { item ->
            val attrs = (item.objects("torznab:attr") + item.objects("newznab:attr")).associate { raw ->
                val obj = raw["@attributes"] as? JsonObject ?: raw
                obj.str("name").orEmpty().lowercase() to obj.str("value").orEmpty()
            }
            val enclosure = (item["enclosure"] as? JsonObject)?.let { it["@attributes"] as? JsonObject ?: it }
            fun scalar(key: String) = item.str(key) ?: (item[key] as? JsonObject)?.str("#text")
            buildResult(
                title = scalar("title"),
                rawHash = attrs["infohash"] ?: scalar("guid"),
                rawMagnet = attrs["magneturl"],
                rawLink = enclosure?.str("url") ?: scalar("link"),
                rawSize = scalar("size") ?: attrs["size"] ?: enclosure?.str("length"),
                rawSeeders = attrs["seeders"],
                tracker = sourceName,
                language = attrs["language"],
            )
        }
    }

    fun parseJackett(body: String): List<TorrentResult> {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw DirectFailure("Jackett", "INVALID_RESPONSE", cause = e)
        }
        val rows = root["Results"] as? JsonArray ?: throw DirectFailure("Jackett", "INVALID_RESPONSE")
        return rows.mapNotNull { it as? JsonObject }.take(1000).mapNotNull { row ->
            buildResult(
                title = row.str("Title"),
                rawHash = row.str("InfoHash"),
                rawMagnet = row.str("MagnetUri"),
                rawLink = row.str("Link"),
                rawSize = (row["Size"] as? JsonPrimitive)?.longOrNull?.toString() ?: row.str("Size"),
                rawSeeders = (row["Seeders"] as? JsonPrimitive)?.intOrNull?.toString() ?: row.str("Seeders"),
                tracker = row.str("Tracker")?.takeIf { it.isNotBlank() } ?: "Jackett",
                language = row.str("Language"),
            )
        }
    }

    fun parseProwlarr(body: String): List<TorrentResult> {
        val array = try {
            Json.parseToJsonElement(body) as? JsonArray
        } catch (e: Exception) {
            throw DirectFailure("Prowlarr", "INVALID_RESPONSE", cause = e)
        } ?: throw DirectFailure("Prowlarr", "INVALID_RESPONSE")

        return array.mapNotNull { it as? JsonObject }.take(1000).mapNotNull { row ->
            buildResult(
                title = row.str("title"),
                rawHash = row.str("infoHash"),
                rawMagnet = row.str("magnetUrl") ?: row.str("guid")?.takeIf { it.startsWith("magnet:?", true) },
                rawLink = row.str("downloadUrl"),
                rawSize = (row["size"] as? JsonPrimitive)?.longOrNull?.toString() ?: row.str("size"),
                rawSeeders = (row["seeders"] as? JsonPrimitive)?.intOrNull?.toString() ?: row.str("seeders"),
                tracker = row.str("indexer")?.takeIf { it.isNotBlank() } ?: "Prowlarr",
                language = row.str("language"),
            )
        }
    }

    private fun buildResult(
        title: String?,
        rawHash: String?,
        rawMagnet: String?,
        rawLink: String?,
        rawSize: String?,
        rawSeeders: String?,
        tracker: String,
        language: String?,
    ): TorrentResult? {
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() && it.length <= 2000 } ?: return null
        val magnet = rawMagnet?.takeIf { it.startsWith("magnet:?", ignoreCase = true) }
            ?: rawLink?.takeIf { it.startsWith("magnet:?", ignoreCase = true) }
        val hashCandidate = rawHash?.trim()
            ?: magnet?.let { btihRegex.find(it)?.groupValues?.get(1) }
        val infoHash = hashCandidate?.takeIf { infoHashRegex.matches(it) }?.lowercase()
        val torrentUrl = rawLink?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
        if (infoHash == null && magnet == null && torrentUrl == null) return null
        return TorrentResult(
            title = cleanTitle,
            infoHash = infoHash,
            magnet = magnet,
            torrentUrl = torrentUrl,
            sizeBytes = rawSize?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            seeders = rawSeeders?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            tracker = tracker,
            language = language?.takeIf { it.isNotBlank() },
        )
    }
}
