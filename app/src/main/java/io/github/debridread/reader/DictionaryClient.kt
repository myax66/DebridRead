package io.github.debridread.reader

import io.github.debridread.network.DirectHttp
import io.github.debridread.network.DirectRequest
import io.github.debridread.network.DirectTransport
import io.github.debridread.network.urlEncode
import java.util.Collections
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup

data class DictionaryEntry(
    val word: String,
    val language: String,
    val partOfSpeech: String?,
    val definitions: List<String>,
)

/** Lightweight dictionary lookup via Wiktionary (FR) and Free Dictionary API (EN), cached in memory. */
class DictionaryClient(private val http: DirectTransport = DirectHttp) {

    suspend fun lookup(rawWord: String, preferredLang: String? = "fr"): DictionaryEntry? {
        val clean = cleanWord(rawWord)
        if (clean.isBlank()) return null
        val lang = preferredLang?.lowercase(Locale.ROOT)?.take(2)?.takeIf { it in setOf("fr", "en") } ?: "fr"
        val cacheKey = "$lang:$clean"
        synchronized(cache) { cache[cacheKey] }?.let { return it }

        val entry = try {
            if (lang == "en") {
                lookupEnglish(clean) ?: lookupFrench(clean)
            } else {
                lookupFrench(clean) ?: lookupEnglish(clean)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }

        if (entry != null) {
            synchronized(cache) {
                if (cache.size >= 128) cache.remove(cache.keys.first())
                cache[cacheKey] = entry
            }
        }
        return entry
    }

    private suspend fun lookupFrench(word: String): DictionaryEntry? {
        val url = "https://fr.wiktionary.org/api/rest_v1/page/definition/${urlEncode(word)}"
        val resp = http.execute(DirectRequest(url))
        if (resp.status !in 200..299) return null
        val root = resp.json("Wiktionary")
        val sections = (root["fr"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return null
        val first = sections.firstOrNull() ?: return null
        val pos = (first["partOfSpeech"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val defs = sections.flatMap { section ->
            (section["definitions"] as? JsonArray).orEmpty().mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val rawDef = (obj["definition"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val plain = Jsoup.parse(rawDef).text().trim()
                plain.takeIf { it.isNotBlank() }
            }
        }.distinct().take(6)
        if (defs.isEmpty()) return null
        return DictionaryEntry(word = word, language = "fr", partOfSpeech = pos, definitions = defs)
    }

    private suspend fun lookupEnglish(word: String): DictionaryEntry? {
        val url = "https://api.dictionaryapi.dev/api/v2/entries/en/${urlEncode(word)}"
        val resp = http.execute(DirectRequest(url))
        if (resp.status !in 200..299) return null
        val arr = try {
            Json.parseToJsonElement(resp.text()) as? JsonArray
        } catch (_: Exception) {
            null
        } ?: return null
        val first = arr.firstOrNull() as? JsonObject ?: return null
        val meanings = (first["meanings"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return null
        val pos = (meanings.firstOrNull()?.get("partOfSpeech") as? JsonPrimitive)?.contentOrNull
        val defs = meanings.flatMap { meaning ->
            (meaning["definitions"] as? JsonArray).orEmpty().mapNotNull { d ->
                ((d as? JsonObject)?.get("definition") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            }
        }.distinct().take(6)
        if (defs.isEmpty()) return null
        return DictionaryEntry(word = word, language = "en", partOfSpeech = pos, definitions = defs)
    }

    companion object {
        private val edgePunctuation = Regex("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$")
        private val cache: MutableMap<String, DictionaryEntry> =
            Collections.synchronizedMap(LinkedHashMap(32, 0.75f, true))

        fun cleanWord(raw: String): String =
            raw.trim()
                .replace(edgePunctuation, "")
                .lowercase(Locale.ROOT)
                .take(64)
    }
}
