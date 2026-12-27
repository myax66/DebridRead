package io.github.debridread.network

import java.net.URI
import java.util.UUID
import kotlinx.serialization.Serializable

class SetupProblem(message: String) : IllegalArgumentException(message)

@Serializable
data class TorznabIndexerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val apiKey: String,
    val categories: String = "7020",
    val language: String = "",
    val delayMs: Long = 1500L,
    val enabled: Boolean = true,
)

@Serializable
data class StandaloneConfig(
    val allDebridApiKey: String = "",
    val c411ApiKey: String = "",
    val c411Url: String = DEFAULT_C411_URL,
    val c411Category: String = DEFAULT_C411_CATEGORY,
    val yggrebornPasskey: String = "",
    val yggrebornUrl: String = DEFAULT_YGGREBORN_URL,
    val yggrebornCategory: String = DEFAULT_YGGREBORN_CATEGORY,
    val v3xApiKey: String = "",
    val v3xUrl: String = DEFAULT_V3X_URL,
    val v3xCategory: String = DEFAULT_V3X_CATEGORY,
    val indexers: List<TorznabIndexerConfig> = emptyList(),
    val jackettEnabled: Boolean = false,
    val jackettUrl: String = "",
    val jackettApiKey: String = "",
    val jackettCategories: String = "7020",
    val prowlarrEnabled: Boolean = false,
    val prowlarrUrl: String = "",
    val prowlarrApiKey: String = "",
    val prowlarrCategories: String = "7020",
    val gutendexEnabled: Boolean = true,
    val languageFilter: String = "",
    val preferredFormat: String = "epub",
    val maxSizeMb: Int = 200,
) {
    val hasAllDebrid: Boolean get() = allDebridApiKey.isNotBlank()

    fun builtInIndexers(): List<TorznabIndexerConfig> = listOfNotNull(
        if (c411ApiKey.isNotBlank()) {
            TorznabIndexerConfig(
                id = "builtin:c411",
                name = "C411",
                url = c411Url,
                apiKey = c411ApiKey,
                categories = c411Category.ifBlank { DEFAULT_C411_CATEGORY },
                language = "fr",
                delayMs = DEFAULT_C411_DELAY_MS,
                enabled = true,
            )
        } else null,
        if (yggrebornPasskey.isNotBlank()) {
            TorznabIndexerConfig(
                id = "builtin:yggreborn",
                name = "YggReborn",
                url = yggrebornUrl,
                apiKey = yggrebornPasskey,
                categories = yggrebornCategory.ifBlank { DEFAULT_YGGREBORN_CATEGORY },
                language = "fr",
                delayMs = DEFAULT_YGGREBORN_DELAY_MS,
                enabled = true,
            )
        } else null,
        if (v3xApiKey.isNotBlank()) {
            TorznabIndexerConfig(
                id = "builtin:v3x",
                name = "V3X",
                url = v3xUrl,
                apiKey = v3xApiKey,
                categories = v3xCategory.ifBlank { DEFAULT_V3X_CATEGORY },
                language = "fr",
                delayMs = DEFAULT_V3X_DELAY_MS,
                enabled = true,
            )
        } else null,
    )

    fun effectiveIndexers(): List<TorznabIndexerConfig> =
        builtInIndexers() + indexers.filter { it.enabled && it.url.isNotBlank() && it.apiKey.isNotBlank() }

    val hasTorrentSources: Boolean
        get() = effectiveIndexers().isNotEmpty() ||
            (jackettEnabled && jackettUrl.isNotBlank() && jackettApiKey.isNotBlank()) ||
            (prowlarrEnabled && prowlarrUrl.isNotBlank() && prowlarrApiKey.isNotBlank())

    fun validate(): StandaloneConfig = apply {
        if (allDebridApiKey.isNotBlank()) {
            if (allDebridApiKey.length > 1024 || allDebridApiKey.any { it.isWhitespace() || it.isISOControl() }) {
                throw SetupProblem("Clé API AllDebrid invalide.")
            }
        }
        if (languageFilter !in setOf("", "fr", "en")) {
            throw SetupProblem("Filtre de langue invalide.")
        }
        if (preferredFormat !in setOf("", "epub", "pdf", "txt")) {
            throw SetupProblem("Format préféré invalide.")
        }
        if (maxSizeMb !in 1..50000) {
            throw SetupProblem("La taille maximale doit être comprise entre 1 et 50 000 Mo.")
        }
        builtInIndexers().forEach { validateIndexer(it) }
        indexers.forEach { validateIndexer(it) }
        if (jackettEnabled && (jackettUrl.isBlank() || jackettApiKey.isBlank())) {
            throw SetupProblem("Renseignez l'URL et la clé API Jackett.")
        }
        if (jackettUrl.isNotBlank()) validateEndpoint(jackettUrl, "Jackett", allowPrivateHttp = true)
        if (prowlarrEnabled && (prowlarrUrl.isBlank() || prowlarrApiKey.isBlank())) {
            throw SetupProblem("Renseignez l'URL et la clé API Prowlarr.")
        }
        if (prowlarrUrl.isNotBlank()) validateEndpoint(prowlarrUrl, "Prowlarr", allowPrivateHttp = true)
    }

    companion object {
        const val DEFAULT_C411_URL = "https://c411.org/api/torznab"
        const val DEFAULT_C411_CATEGORY = "7020"
        const val DEFAULT_C411_DELAY_MS = 4100L

        const val DEFAULT_YGGREBORN_URL = "https://api.yggreborn.org/api"
        const val DEFAULT_YGGREBORN_CATEGORY = "7100"
        const val DEFAULT_YGGREBORN_DELAY_MS = 2100L

        const val DEFAULT_V3X_URL = "https://api.v3x.club/torznab/api"
        const val DEFAULT_V3X_CATEGORY = "7020"
        const val DEFAULT_V3X_DELAY_MS = 2000L

        fun validateIndexer(indexer: TorznabIndexerConfig) {
            if (indexer.name.isBlank()) throw SetupProblem("Donnez un nom à l'indexeur Torznab.")
            if (indexer.apiKey.isBlank() || indexer.apiKey.any { it.isWhitespace() || it.isISOControl() }) {
                throw SetupProblem("Clé API invalide pour ${indexer.name}.")
            }
            validateEndpoint(indexer.url, indexer.name, allowPrivateHttp = true)
            if (indexer.delayMs !in 0L..30_000L) {
                throw SetupProblem("Le délai pour ${indexer.name} doit être entre 0 et 30 000 ms.")
            }
        }

        fun validateEndpoint(raw: String, label: String, allowPrivateHttp: Boolean = false) {
            val uri = try {
                URI(raw.trim())
            } catch (_: Exception) {
                throw SetupProblem("URL invalide pour $label.")
            }
            val host = uri.host?.lowercase() ?: throw SetupProblem("URL invalide pour $label.")
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https" && !(allowPrivateHttp && scheme == "http" && isPrivateHost(host))) {
                throw SetupProblem("L'URL de $label doit utiliser HTTPS (HTTP autorisé uniquement sur réseau local).")
            }
            if (uri.rawUserInfo != null || uri.rawFragment != null) {
                throw SetupProblem("L'URL de $label ne doit pas contenir d'identifiants ni de fragment.")
            }
        }

        fun isPrivateHost(host: String): Boolean {
            if (host == "localhost" || host == "127.0.0.1" || host.endsWith(".local")) return true
            val parts = host.split('.').mapNotNull { it.toIntOrNull() }
            if (parts.size != 4) return false
            val (a, b) = parts
            return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
        }
    }
}
