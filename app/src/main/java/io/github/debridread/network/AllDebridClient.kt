package io.github.debridread.network

import io.github.debridread.domain.EbookFilePart
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.OpeningProgress
import io.github.debridread.domain.OpeningStage
import io.github.debridread.domain.Resolution
import io.github.debridread.domain.ResolverItem
import java.io.File
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

interface MagnetRegistryStore {
    suspend fun entries(scope: String): List<RegistryRecord>
    suspend fun save(scope: String, identity: String, providerId: String, infoHash: String?)
    suspend fun remove(scope: String, identity: String)
}

data class RegistryRecord(
    val identity: String,
    val providerId: String,
    val infoHash: String?,
)

object InMemoryMagnetRegistry : MagnetRegistryStore {
    private val data = mutableMapOf<String, MutableMap<String, RegistryRecord>>()

    override suspend fun entries(scope: String): List<RegistryRecord> =
        synchronized(data) { data[scope]?.values?.toList().orEmpty() }

    override suspend fun save(scope: String, identity: String, providerId: String, infoHash: String?) {
        synchronized(data) {
            data.getOrPut(scope) { mutableMapOf() }[identity] = RegistryRecord(identity, providerId, infoHash)
        }
    }

    override suspend fun remove(scope: String, identity: String) {
        synchronized(data) { data[scope]?.remove(identity) }
    }
}

data class AllDebridAccount(
    val username: String,
    val isPremium: Boolean,
)

/** Serverless AllDebrid v4 / v4.1 client tailored for ebook torrents (.epub, .pdf, .txt, .zip). */
class AllDebridClient(
    private val apiKey: String,
    private val http: DirectTransport = DirectHttp,
    private val registry: MagnetRegistryStore = InMemoryMagnetRegistry,
    private val pollDelayMs: Long = 1500L,
) {
    private val scope = FormatUtils.localId("alldebrid:$apiKey")

    private suspend fun api(
        path: String,
        params: List<Pair<String, String>>? = null,
        version: String = "v4",
        torrentFile: ByteArray? = null,
        torrentFileName: String = "book.torrent",
    ): JsonObject = apiGate.run {
        val boundary = "DebridRead${UUID.randomUUID().toString().replace("-", "")}"
        val body = torrentFile?.let { bytes ->
            val header = "--$boundary\r\nContent-Disposition: form-data; name=\"files[]\"; filename=\"$torrentFileName\"\r\nContent-Type: application/x-bittorrent\r\n\r\n".toByteArray()
            val footer = "\r\n--$boundary--\r\n".toByteArray()
            header + bytes + footer
        } ?: params?.let { queryParams(it).toByteArray(Charsets.UTF_8) }

        val request = DirectRequest(
            url = "https://api.alldebrid.com/$version/$path",
            headers = mapOf("Authorization" to "Bearer $apiKey"),
            body = body,
            contentType = if (torrentFile != null) "multipart/form-data; boundary=$boundary" else "application/x-www-form-urlencoded",
        )
        val root = http.execute(request).requireSuccess("AllDebrid").json("AllDebrid")
        if (root.str("status") != "success") {
            val code = (root["error"] as? JsonObject)?.str("code")
            throw DirectFailure(
                "AllDebrid",
                when (code) {
                    "AUTH_BLOCKED" -> "AUTH_BLOCKED"
                    "AUTH_BAD_APIKEY", "AUTH_MISSING_APIKEY", "AUTH_USER_BANNED" -> "AUTH"
                    "AUTH_USER_NOT_PREMIUM" -> "PREMIUM"
                    "RATE_LIMIT", "TOO_MANY_REQUESTS" -> "LIMIT"
                    else -> "UNAVAILABLE"
                },
            )
        }
        root["data"] as? JsonObject ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
    }

    suspend fun validate(): AllDebridAccount {
        if (apiKey.isBlank()) throw DirectFailure("AllDebrid", "AUTH")
        val user = api("user")["user"] as? JsonObject ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
        val username = user.str("username")?.takeIf { it.isNotBlank() } ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
        val premium = user.str("isPremium") != "false"
        if (!premium) throw DirectFailure("AllDebrid", "PREMIUM")
        return AllDebridAccount(username = username, isPremium = true)
    }

    private suspend fun accountMagnets(): List<JsonObject> {
        val data = api("magnet/status", emptyList(), version = "v4.1")
        if (data["magnets"] !is JsonArray && data["magnets"] !is JsonObject) {
            throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
        }
        return data.objects("magnets")
    }

    private fun isReady(item: JsonObject): Boolean =
        item.str("ready") == "true" || item.str("statusCode") == "4"

    suspend fun readyHashes(): Set<String> {
        val ready = accountMagnets().filter(::isReady)
        val ids = ready.mapNotNull { it.str("id") }.toSet()
        val fromAccount = ready.mapNotNull { it.str("hash")?.lowercase() }
        val fromRegistry = registry.entries(scope)
            .filter { it.providerId in ids }
            .mapNotNull { it.infoHash?.lowercase() }
        return (fromAccount + fromRegistry).toSet()
    }

    suspend fun resolve(
        item: ResolverItem,
        onProgress: (OpeningProgress) -> Unit = {},
    ): Resolution {
        if (!item.directUrl.isNullOrBlank()) {
            val format = FormatUtils.detectFormat(item.name, item.format)
            return Resolution(
                ready = true,
                files = listOf(
                    EbookFilePart(
                        id = FormatUtils.localId(item.directUrl),
                        filename = FormatUtils.safeFilename(item.name, format.extension),
                        title = item.name,
                        downloadUrl = item.directUrl,
                        sizeBytes = item.size,
                        format = format,
                    ),
                ),
                message = "ok",
            )
        }

        if (apiKey.isBlank()) throw DirectFailure("AllDebrid", "AUTH")
        onProgress(OpeningProgress(OpeningStage.WaitingForProvider))

        return resolverMutex.withLock {
            val hash = item.hash?.lowercase()
                ?: item.magnet?.let { extractInfoHash(it) }
            val identity = hash ?: FormatUtils.localId(item.encode())
            val known = registry.entries(scope).firstOrNull { it.identity == identity }

            onProgress(OpeningProgress(OpeningStage.CheckingAccount))
            val existing = accountMagnets()
            var torrent = existing.firstOrNull { hash != null && it.str("hash").equals(hash, true) }
                ?: existing.firstOrNull { known != null && it.str("id") == known.providerId }
            if (known != null && torrent == null) {
                registry.remove(scope, identity)
            }

            var id = torrent?.str("id")
            if (id == null) {
                val uploaded = when {
                    !item.torrentUrl.isNullOrBlank() -> {
                        onProgress(OpeningProgress(OpeningStage.FetchingTorrent))
                        when (val fetched = fetchTorrentSource(item.torrentUrl)) {
                            is TorrentSource.File -> {
                                onProgress(OpeningProgress(OpeningStage.AddingTorrent))
                                api("magnet/upload/file", torrentFile = fetched.bytes)
                            }
                            is TorrentSource.Magnet -> {
                                onProgress(OpeningProgress(OpeningStage.AddingTorrent))
                                api("magnet/upload", listOf("magnets[]" to fetched.value))
                            }
                        }
                    }
                    !item.magnet.isNullOrBlank() -> {
                        onProgress(OpeningProgress(OpeningStage.AddingTorrent))
                        api("magnet/upload", listOf("magnets[]" to item.magnet))
                    }
                    hash != null -> {
                        onProgress(OpeningProgress(OpeningStage.AddingTorrent))
                        api("magnet/upload", listOf("magnets[]" to "magnet:?xt=urn:btih:$hash"))
                    }
                    else -> throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
                }
                val entry = (uploaded.objects("magnets") + uploaded.objects("files")).firstOrNull()
                    ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
                if (entry["error"] != null && entry["error"] != JsonNull) {
                    throw DirectFailure("AllDebrid", "UNAVAILABLE")
                }
                id = entry.str("id")?.takeIf { Regex("[0-9]{1,30}").matches(it) }
                    ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
                val resolvedHash = hash ?: entry.str("hash")?.takeIf { Regex("[a-fA-F0-9]{40}").matches(it) }?.lowercase()
                registry.save(scope, identity, id, resolvedHash)
            }

            resolveByProviderId(id, onProgress)
        }
    }

    suspend fun uploadLocalTorrentBytes(
        bytes: ByteArray,
        fileName: String,
        onProgress: (OpeningProgress) -> Unit = {},
    ): Resolution {
        if (apiKey.isBlank()) throw DirectFailure("AllDebrid", "AUTH")
        onProgress(OpeningProgress(OpeningStage.AddingTorrent))
        return resolverMutex.withLock {
            val uploaded = api("magnet/upload/file", torrentFile = bytes, torrentFileName = fileName.ifBlank { "book.torrent" })
            val entry = (uploaded.objects("files") + uploaded.objects("magnets")).firstOrNull()
                ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
            if (entry["error"] != null && entry["error"] != JsonNull) {
                throw DirectFailure("AllDebrid", "UNAVAILABLE")
            }
            val id = entry.str("id")?.takeIf { Regex("[0-9]{1,30}").matches(it) }
                ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
            val hash = entry.str("hash")?.lowercase()?.takeIf { Regex("[a-f0-9]{40}").matches(it) }
            val identity = hash ?: FormatUtils.localId("file:$id:$fileName")
            registry.save(scope, identity, id, hash)
            resolveByProviderId(id, onProgress)
        }
    }

    private suspend fun resolveByProviderId(
        id: String,
        onProgress: (OpeningProgress) -> Unit,
    ): Resolution {
        onProgress(OpeningProgress(OpeningStage.CheckingTransfer))
        var torrent: JsonObject? = null
        for (attempt in 0 until 5) {
            val current = api("magnet/status", listOf("id" to id), version = "v4.1")
                .objects("magnets")
                .firstOrNull { it.str("id") == id }
                ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
            torrent = current
            if (isReady(current)) break
            val statusCode = current.str("statusCode")?.toIntOrNull() ?: 0
            if (statusCode > 4) throw DirectFailure("AllDebrid", "UNAVAILABLE")
            if (attempt < 4 && pollDelayMs > 0L) delay(pollDelayMs)
        }

        val finalTorrent = torrent ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
        if (!isReady(finalTorrent)) {
            return Resolution(
                ready = false,
                message = "En préparation sur AllDebrid. Réessayez dans quelques instants.",
            )
        }

        onProgress(OpeningProgress(OpeningStage.ReadingFiles))
        val filesData = api("magnet/files", listOf("id[]" to id))
            .objects("magnets")
            .firstOrNull { it.str("id") == id }
            ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
        if (filesData["error"] != null && filesData["error"] != JsonNull) {
            throw DirectFailure("AllDebrid", "UNAVAILABLE")
        }

        val allFiles = flattenFiles(filesData["files"])
        val directEbooks = allFiles.filter { FormatUtils.isSupportedEbook(it.name) }
        val candidates = if (directEbooks.isNotEmpty()) {
            directEbooks.map { it to false }
        } else {
            allFiles.filter { FormatUtils.isSupportedArchive(it.name) }.map { it to true }
        }.sortedWith { a, b -> FormatUtils.naturalCompare(a.first.name, b.first.name) }

        if (candidates.isEmpty()) {
            val present = allFiles.map { FormatUtils.extensionOf(it.name) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(5)
            val suffix = if (present.isNotEmpty()) " (formats présents : ${present.joinToString(", ")})" else ""
            return Resolution(
                ready = false,
                message = "Aucun fichier EPUB, PDF, TXT ou ZIP trouvé dans ce torrent$suffix.",
            )
        }

        val limited = candidates.take(200)
        onProgress(OpeningProgress(OpeningStage.UnlockingLinks, 0, limited.size))
        val parts = limited.mapIndexed { index, (file, isArchive) ->
            val unlocked = api("link/unlock", listOf("link" to file.link)).str("link")
                ?: throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
            if (unlocked.toHttpUrlOrNull()?.isHttps != true) {
                throw DirectFailure("AllDebrid", "INVALID_RESPONSE")
            }
            onProgress(OpeningProgress(OpeningStage.UnlockingLinks, index + 1, limited.size))
            val baseName = File(file.name).name.ifBlank { file.name }
            EbookFilePart(
                id = FormatUtils.localId("$id:${file.name}"),
                filename = baseName,
                title = baseName.substringBeforeLast('.'),
                downloadUrl = unlocked,
                sizeBytes = file.size.takeIf { it > 0L },
                format = FormatUtils.detectFormat(baseName),
                isArchive = isArchive,
            )
        }
        return Resolution(ready = true, files = parts, message = "ok")
    }

    private sealed interface TorrentSource {
        class File(val bytes: ByteArray) : TorrentSource
        class Magnet(val value: String) : TorrentSource
    }

    private suspend fun fetchTorrentSource(url: String): TorrentSource {
        var current = url
        repeat(6) {
            val response = http.execute(DirectRequest(current, limitBytes = 10 * 1024 * 1024, followRedirects = false))
            if (response.status in setOf(301, 302, 303, 307, 308)) {
                val loc = response.location ?: throw DirectFailure("Source torrent", "INVALID_RESPONSE")
                if (loc.startsWith("magnet:?", ignoreCase = true)) return TorrentSource.Magnet(loc)
                val next = current.toHttpUrlOrNull()?.resolve(loc)?.toString()
                    ?: throw DirectFailure("Source torrent", "INVALID_RESPONSE")
                current = next
                return@repeat
            }
            response.requireSuccess("Source torrent")
            return TorrentSource.File(response.bytes)
        }
        throw DirectFailure("Source torrent", "UNAVAILABLE")
    }

    private data class RemoteFile(val name: String, val link: String, val size: Long)

    private fun flattenFiles(node: JsonElement?): List<RemoteFile> {
        val result = mutableListOf<RemoteFile>()
        fun walk(el: JsonElement?) {
            when (el) {
                is JsonArray -> el.forEach(::walk)
                is JsonObject -> {
                    val entries = el["e"]
                    val name = el.str("n") ?: el.str("filename")
                    val link = el.str("l") ?: el.str("link")
                    val size = (el["s"] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
                        ?: (el["size"] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
                        ?: 0L
                    if (!name.isNullOrBlank() && !link.isNullOrBlank()) {
                        result += RemoteFile(name, link, size)
                    }
                    if (entries != null) walk(entries)
                }
                else -> Unit
            }
        }
        walk(node)
        return result
    }

    companion object {
        private val apiGate = RequestGate(200L)
        private val resolverMutex = Mutex()

        fun extractInfoHash(magnet: String): String? =
            Regex("(?i)btih:([a-f0-9]{40})").find(magnet)?.groupValues?.get(1)?.lowercase()
    }
}

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.objects(key: String): List<JsonObject> = when (val value = this[key]) {
    is JsonArray -> value.mapNotNull { it as? JsonObject }
    is JsonObject -> when {
        value.isEmpty() -> emptyList()
        value.values.all { it is JsonObject } -> value.values.mapNotNull { it as? JsonObject }
        else -> listOf(value)
    }
    else -> emptyList()
}
