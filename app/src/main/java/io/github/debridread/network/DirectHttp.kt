package io.github.debridread.network

import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class DirectRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String = "application/x-www-form-urlencoded",
    val limitBytes: Int = 16 * 1024 * 1024,
    val followRedirects: Boolean = true,
)

data class DirectResponse(
    val status: Int,
    val bytes: ByteArray,
    val contentType: String? = null,
    val location: String? = null,
    val retryAfter: String? = null,
) {
    fun text(): String = bytes.toString(Charsets.UTF_8)

    fun json(service: String = "Service"): JsonObject = try {
        Json.parseToJsonElement(text()).jsonObject
    } catch (e: Exception) {
        throw DirectFailure(service, "INVALID_RESPONSE", cause = e)
    }

    fun requireSuccess(service: String): DirectResponse {
        if (status in 200..299) return this
        val reason = when (status) {
            401, 403 -> "AUTH"
            429 -> "LIMIT"
            else -> "UNAVAILABLE"
        }
        throw DirectFailure(service, reason, statusCode = status)
    }
}

class DirectFailure(
    val service: String,
    val reason: String = "UNAVAILABLE",
    val statusCode: Int? = null,
    cause: Throwable? = null,
) : IOException(friendlyMessage(service, reason, statusCode), cause) {
    companion object {
        fun friendlyMessage(service: String, reason: String, statusCode: Int?): String = when (reason) {
            "AUTH" -> "$service : clé API ou identifiant invalide."
            "AUTH_BLOCKED" -> "$service : connexion bloquée (vérifiez l'e-mail de confirmation)."
            "PREMIUM" -> "$service : un abonnement premium actif est requis."
            "LIMIT" -> "$service : limite de requêtes atteinte, réessayez plus tard."
            "INVALID_RESPONSE" -> "$service : réponse inattendue ou invalide."
            "NETWORK" -> "$service : impossible de joindre le service."
            "TOO_LARGE" -> "$service : réponse trop volumineuse."
            else -> if (statusCode != null) "$service indisponible (HTTP $statusCode)." else "$service indisponible."
        }
    }
}

interface DirectTransport {
    suspend fun execute(request: DirectRequest): DirectResponse
}

object DirectHttp : DirectTransport {
    private const val USER_AGENT = "DebridRead/1.0 (Android)"

    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val noRedirectClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    val redirectClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val downloadClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    override suspend fun execute(request: DirectRequest): DirectResponse = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(request.url)
            .header("User-Agent", USER_AGENT)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        if (request.body != null) {
            builder.post(request.body.toRequestBody(request.contentType.toMediaType()))
        } else {
            builder.get()
        }
        val activeClient = if (request.followRedirects) redirectClient else noRedirectClient
        val call = activeClient.newCall(builder.build())
        try {
            call.execute().use { response ->
                val body = response.body
                val bytes = if (body != null) readBounded(body.byteStream(), request.limitBytes) else ByteArray(0)
                DirectResponse(
                    status = response.code,
                    bytes = bytes,
                    contentType = response.header("Content-Type"),
                    location = response.header("Location"),
                    retryAfter = response.header("Retry-After"),
                )
            }
        } catch (cancel: CancellationException) {
            call.cancel()
            throw cancel
        } catch (failure: DirectFailure) {
            throw failure
        } catch (e: IOException) {
            throw DirectFailure(serviceName(request.url), "NETWORK", cause = e)
        }
    }

    suspend fun downloadToFile(
        url: String,
        target: File,
        maxBytes: Long = 500L * 1024 * 1024,
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
    ): Long = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val call = downloadClient.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw DirectFailure("Téléchargement", if (response.code in 401..403) "AUTH" else "UNAVAILABLE", response.code)
                }
                val body = response.body ?: throw DirectFailure("Téléchargement", "INVALID_RESPONSE")
                val total = body.contentLength().takeIf { it > 0L }
                var copied = 0L
                var lastReport = 0L
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            copied += read
                            if (copied > maxBytes) {
                                throw DirectFailure("Téléchargement", "TOO_LARGE")
                            }
                            output.write(buffer, 0, read)
                            if (copied - lastReport >= 64 * 1024 || copied == total) {
                                lastReport = copied
                                onProgress(copied, total)
                            }
                        }
                    }
                }
                onProgress(copied, total)
                copied
            }
        } catch (cancel: CancellationException) {
            call.cancel()
            target.delete()
            throw cancel
        } catch (e: Exception) {
            target.delete()
            if (e is DirectFailure) throw e
            throw DirectFailure("Téléchargement", "NETWORK", cause = e)
        }
    }

    private fun readBounded(stream: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw DirectFailure("HTTP", "TOO_LARGE")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun serviceName(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Réseau"
}

class RequestGate(private val minDelayMs: Long) {
    private val mutex = Mutex()
    private var lastRunAt = 0L

    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock {
        val now = System.currentTimeMillis()
        val wait = minDelayMs - (now - lastRunAt)
        if (wait > 0) delay(wait)
        lastRunAt = System.currentTimeMillis()
        block()
    }
}

fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

fun queryParams(params: List<Pair<String, String>>): String =
    params.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
