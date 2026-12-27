package io.github.debridread.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.debridread.DebridReadApplication
import io.github.debridread.data.LibraryBackup
import io.github.debridread.network.AllDebridClient
import io.github.debridread.network.SearchEngine
import io.github.debridread.network.StandaloneConfig
import io.github.debridread.network.TorznabIndexerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val busy: Boolean = false,
    val accountStatus: String? = null,
    val accountError: String? = null,
    val frenchProvidersStatus: String? = null,
    val frenchProvidersError: String? = null,
    val indexerStatus: String? = null,
    val backupMessage: String? = null,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DebridReadApplication

    val config: StateFlow<StandaloneConfig> = app.config

    private val _status = MutableStateFlow(SettingsUiState())
    val status: StateFlow<SettingsUiState> = _status.asStateFlow()

    fun clearMessages() {
        _status.value = SettingsUiState()
    }

    fun testAndSaveAllDebrid(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            _status.update { it.copy(accountError = "Saisissez une clé API AllDebrid.") }
            return
        }
        viewModelScope.launch {
            _status.update { it.copy(busy = true, accountStatus = null, accountError = null) }
            try {
                val account = AllDebridClient(trimmed, registry = app.magnetRegistry).validate()
                val next = app.config.value.copy(allDebridApiKey = trimmed).validate()
                app.updateConfig(next)
                _status.update {
                    it.copy(busy = false, accountStatus = "Connecté : ${account.username} (Premium actif)")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _status.update { it.copy(busy = false, accountError = e.message ?: "Clé invalide.") }
            }
        }
    }

    fun disconnectAllDebrid() {
        val next = app.config.value.copy(allDebridApiKey = "")
        app.updateConfig(next)
        _status.update { it.copy(accountStatus = "Compte AllDebrid déconnecté.", accountError = null) }
    }

    fun saveFrenchProviders(
        c411Enabled: Boolean,
        c411Key: String,
        c411Url: String,
        c411Category: String,
        yggEnabled: Boolean,
        yggPasskey: String,
        yggUrl: String,
        yggCategory: String,
        v3xEnabled: Boolean,
        v3xKey: String,
        v3xUrl: String,
        v3xCategory: String,
    ) {
        try {
            if (c411Enabled && c411Key.isBlank()) throw IllegalArgumentException("Renseignez votre clé API C411.")
            if (yggEnabled && yggPasskey.isBlank()) throw IllegalArgumentException("Renseignez votre passkey API YggReborn.")
            if (v3xEnabled && v3xKey.isBlank()) throw IllegalArgumentException("Renseignez votre clé API V3X.")

            val next = app.config.value.copy(
                c411ApiKey = if (c411Enabled) c411Key.trim() else "",
                c411Url = c411Url.trim().ifBlank { StandaloneConfig.DEFAULT_C411_URL },
                c411Category = c411Category.trim().ifBlank { StandaloneConfig.DEFAULT_C411_CATEGORY },
                yggrebornPasskey = if (yggEnabled) yggPasskey.trim() else "",
                yggrebornUrl = yggUrl.trim().ifBlank { StandaloneConfig.DEFAULT_YGGREBORN_URL },
                yggrebornCategory = yggCategory.trim().ifBlank { StandaloneConfig.DEFAULT_YGGREBORN_CATEGORY },
                v3xApiKey = if (v3xEnabled) v3xKey.trim() else "",
                v3xUrl = v3xUrl.trim().ifBlank { StandaloneConfig.DEFAULT_V3X_URL },
                v3xCategory = v3xCategory.trim().ifBlank { StandaloneConfig.DEFAULT_V3X_CATEGORY },
            ).validate()
            app.updateConfig(next)
            val count = next.builtInIndexers().size
            _status.update {
                it.copy(
                    frenchProvidersStatus = "Fournisseurs enregistrés ($count / 3 activé(s)).",
                    frenchProvidersError = null,
                )
            }
        } catch (e: Exception) {
            _status.update {
                it.copy(
                    frenchProvidersStatus = null,
                    frenchProvidersError = e.message ?: "Configuration des fournisseurs invalide.",
                )
            }
        }
    }

    fun testBuiltInProvider(
        name: String,
        url: String,
        key: String,
        categories: String,
        delayMs: Long,
    ) {
        viewModelScope.launch {
            _status.update {
                it.copy(busy = true, frenchProvidersStatus = "Test de $name…", frenchProvidersError = null)
            }
            try {
                val indexer = TorznabIndexerConfig(
                    id = "builtin:${name.lowercase()}",
                    name = name,
                    url = url.trim(),
                    apiKey = key.trim(),
                    categories = categories.trim(),
                    language = "fr",
                    delayMs = delayMs,
                    enabled = true,
                )
                val count = SearchEngine(app.config.value).testIndexer(indexer)
                _status.update {
                    it.copy(
                        busy = false,
                        frenchProvidersStatus = "« $name » OK ($count résultat(s) de test).",
                        frenchProvidersError = null,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _status.update {
                    it.copy(
                        busy = false,
                        frenchProvidersStatus = null,
                        frenchProvidersError = "Erreur $name : ${e.message ?: "échec"}",
                    )
                }
            }
        }
    }

    fun upsertIndexer(indexer: TorznabIndexerConfig) {
        try {
            StandaloneConfig.validateIndexer(indexer)
            val current = app.config.value.indexers.toMutableList()
            val idx = current.indexOfFirst { it.id == indexer.id }
            if (idx >= 0) current[idx] = indexer else current += indexer
            app.updateConfig(app.config.value.copy(indexers = current))
            _status.update { it.copy(indexerStatus = "Indexeur « ${indexer.name} » enregistré.") }
        } catch (e: Exception) {
            _status.update { it.copy(indexerStatus = e.message ?: "Configuration invalide.") }
        }
    }

    fun toggleIndexer(id: String, enabled: Boolean) {
        val next = app.config.value.indexers.map { if (it.id == id) it.copy(enabled = enabled) else it }
        app.updateConfig(app.config.value.copy(indexers = next))
    }

    fun deleteIndexer(id: String) {
        val next = app.config.value.indexers.filterNot { it.id == id }
        app.updateConfig(app.config.value.copy(indexers = next))
    }

    fun testIndexer(indexer: TorznabIndexerConfig) {
        viewModelScope.launch {
            _status.update { it.copy(busy = true, indexerStatus = "Test de ${indexer.name}…") }
            try {
                val count = SearchEngine(app.config.value).testIndexer(indexer)
                _status.update {
                    it.copy(busy = false, indexerStatus = "« ${indexer.name} » OK ($count résultat(s) de test).")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _status.update {
                    it.copy(busy = false, indexerStatus = "Erreur ${indexer.name} : ${e.message ?: "échec"}")
                }
            }
        }
    }

    fun updateConfigField(transform: (StandaloneConfig) -> StandaloneConfig) {
        try {
            val next = transform(app.config.value).validate()
            app.updateConfig(next)
            _status.update { it.copy(indexerStatus = null) }
        } catch (e: Exception) {
            _status.update { it.copy(indexerStatus = e.message ?: "Paramètre invalide.") }
        }
    }

    fun exportBackup(uri: Uri, includeSecrets: Boolean = true) {
        viewModelScope.launch {
            try {
                val prefs = app.preferences.preferences.first()
                val payload = LibraryBackup.exportJson(
                    database = app.database,
                    preferences = prefs,
                    config = if (includeSecrets) app.config.value else null,
                )
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("Impossible d'écrire le fichier de sauvegarde.")
                val msg = if (includeSecrets) {
                    "Sauvegarde complète exportée (bibliothèque, paramètres et clés API)."
                } else {
                    "Sauvegarde exportée (bibliothèque et paramètres, sans clés API)."
                }
                _status.update { it.copy(backupMessage = msg) }
            } catch (e: Exception) {
                _status.update { it.copy(backupMessage = "Erreur d'export : ${e.message}") }
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val raw = app.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: error("Impossible de lire le fichier de sauvegarde.")
                val report = LibraryBackup.importJson(
                    database = app.database,
                    raw = raw,
                    onRestorePreferences = { app.preferences.replaceAll(it) },
                    onRestoreConfig = { app.updateConfig(it) },
                )
                val extras = buildList {
                    if (report.preferencesRestored) add("paramètres")
                    if (report.configRestored) add("clés API & indexeurs")
                }
                val suffix = if (extras.isNotEmpty()) ", ${extras.joinToString(", ")}" else ""
                _status.update {
                    it.copy(
                        backupMessage = "Import réussi : ${report.booksImported} livre(s), ${report.progressImported} progression(s), ${report.bookmarksImported} marque-page(s), ${report.highlightsImported} note(s), ${report.sessionsImported} session(s)$suffix.",
                    )
                }
            } catch (e: Exception) {
                _status.update { it.copy(backupMessage = "Erreur d'import : ${e.message}") }
            }
        }
    }
}
