package io.github.debridread.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.debridread.DebridReadApplication
import io.github.debridread.data.BookWithProgress
import io.github.debridread.domain.EbookFilePart
import io.github.debridread.domain.OpeningProgress
import io.github.debridread.domain.RecommendationFeed
import io.github.debridread.domain.ResolverItem
import io.github.debridread.domain.ShelfStatus
import io.github.debridread.domain.SourceType
import io.github.debridread.network.AllDebridClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryFilter(val label: String) {
    ALL("Tous"),
    READING("En cours"),
    DOWNLOADED("Téléchargés"),
    FINISHED("Terminés"),
    FAVORITES("Favoris"),
}

data class MagnetJobState(
    val busy: Boolean = false,
    val progress: OpeningProgress? = null,
    val error: String? = null,
    val message: String? = null,
    val pendingFiles: List<EbookFilePart> = emptyList(),
    val pendingLabel: String = "",
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DebridReadApplication

    val books: StateFlow<List<BookWithProgress>> = app.library.booksWithProgress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _recommendations = MutableStateFlow(RecommendationFeed())
    val recommendations: StateFlow<RecommendationFeed> = _recommendations.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _magnetState = MutableStateFlow(MagnetJobState())
    val magnetState: StateFlow<MagnetJobState> = _magnetState.asStateFlow()

    private var activeJob: Job? = null
    private var recJob: Job? = null

    init {
        viewModelScope.launch {
            books.collect { list ->
                if (list.isNotEmpty()) {
                    refreshRecommendations(list, forceRefresh = false)
                }
            }
        }
    }

    fun refreshRecommendations(
        snapshot: List<BookWithProgress> = books.value,
        forceRefresh: Boolean = true,
    ) {
        recJob?.cancel()
        recJob = viewModelScope.launch {
            try {
                val langOverride = app.config.value.languageFilter.takeIf { it == "fr" || it == "en" }
                val feed = withContext(Dispatchers.IO) {
                    val times = app.library.readingTimeByBook()
                    app.recommendations.recommend(
                        books = snapshot,
                        readingTimeMsByBook = times,
                        preferredLanguageOverride = langOverride,
                        forceRefresh = forceRefresh,
                        maxItems = 10,
                    )
                }
                _recommendations.value = feed
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.w("DebridRead", "Library recommendations failed", t)
            }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun clearMagnetState() {
        _magnetState.value = MagnetJobState()
    }

    fun cancelActiveJob() {
        activeJob?.cancel()
        activeJob = null
        _magnetState.value = MagnetJobState(message = "Opération annulée.")
    }

    fun importLocalFile(uri: Uri, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val book = app.library.importLocalFile(uri)
                _notice.value = "« ${book.title} » ajouté à la bibliothèque."
                onImported(book.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _notice.value = e.message ?: "Impossible d'importer ce fichier."
            }
        }
    }

    fun addMagnet(magnetInput: String, onReadyBook: (String) -> Unit = {}) {
        val trimmed = magnetInput.trim()
        if (!trimmed.startsWith("magnet:?", true) && !Regex("(?i)^[a-f0-9]{40}$").matches(trimmed)) {
            _magnetState.value = MagnetJobState(error = "Saisissez un lien magnet:? valide ou un hash SHA-1 (40 caractères).")
            return
        }
        val config = app.config.value
        if (!config.hasAllDebrid) {
            _magnetState.value = MagnetJobState(error = "Configurez d'abord votre clé API AllDebrid dans Réglages.")
            return
        }
        val magnet = if (trimmed.startsWith("magnet:?", true)) trimmed else "magnet:?xt=urn:btih:$trimmed"
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _magnetState.value = MagnetJobState(busy = true)
            try {
                val client = AllDebridClient(config.allDebridApiKey, registry = app.magnetRegistry)
                val resolution = client.resolve(
                    ResolverItem(magnet = magnet, name = "Livre AllDebrid", sourceName = "Magnet"),
                ) { prog ->
                    _magnetState.value = _magnetState.value.copy(progress = prog)
                }
                handleResolution(resolution, "Magnet", AllDebridClient.extractInfoHash(magnet), onReadyBook)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.e("DebridRead", "Magnet/torrent action failed", e)
                _magnetState.value = MagnetJobState(error = e.message ?: "Erreur AllDebrid.")
            }
        }
    }

    fun addTorrentUri(uri: Uri, onReadyBook: (String) -> Unit = {}) {
        val config = app.config.value
        if (!config.hasAllDebrid) {
            _magnetState.value = MagnetJobState(error = "Configurez d'abord votre clé API AllDebrid dans Réglages.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _magnetState.value = MagnetJobState(busy = true)
            try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Impossible de lire le fichier .torrent.")
                val client = AllDebridClient(config.allDebridApiKey, registry = app.magnetRegistry)
                val resolution = client.uploadLocalTorrentBytes(bytes, "book.torrent") { prog ->
                    _magnetState.value = _magnetState.value.copy(progress = prog)
                }
                handleResolution(resolution, "Torrent local", null, onReadyBook)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.e("DebridRead", "Magnet/torrent action failed", e)
                _magnetState.value = MagnetJobState(error = e.message ?: "Erreur AllDebrid.")
            }
        }
    }

    private suspend fun handleResolution(
        resolution: io.github.debridread.domain.Resolution,
        label: String,
        hash: String?,
        onReadyBook: (String) -> Unit,
    ) {
        if (!resolution.ready) {
            _magnetState.value = MagnetJobState(message = resolution.message)
            return
        }
        if (resolution.files.size == 1) {
            downloadPart(resolution.files.first(), label, hash, onReadyBook)
        } else {
            _magnetState.value = MagnetJobState(pendingFiles = resolution.files, pendingLabel = label)
        }
    }

    fun downloadSelectedParts(
        parts: List<EbookFilePart>,
        label: String,
        hash: String? = null,
        onReadyBook: (String) -> Unit = {},
    ) {
        if (parts.isEmpty()) return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _magnetState.value = MagnetJobState(busy = true)
            try {
                var lastBookId: String? = null
                parts.forEach { part ->
                    val savedId = downloadPartInternal(part, label, hash)
                    if (lastBookId == null) lastBookId = savedId
                }
                _magnetState.value = MagnetJobState(message = "${parts.size} livre(s) ajouté(s).")
                _notice.value = "${parts.size} livre(s) téléchargé(s) dans votre bibliothèque."
                lastBookId?.let(onReadyBook)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.e("DebridRead", "Magnet/torrent action failed", e)
                _magnetState.value = MagnetJobState(error = e.message ?: "Échec du téléchargement.")
            }
        }
    }

    private suspend fun downloadPart(
        part: EbookFilePart,
        label: String,
        hash: String?,
        onReadyBook: (String) -> Unit,
    ) {
        val bookId = downloadPartInternal(part, label, hash)
        _magnetState.value = MagnetJobState(message = "Téléchargement terminé !")
        _notice.value = "Livre ajouté à votre bibliothèque."
        onReadyBook(bookId)
    }

    private suspend fun downloadPartInternal(part: EbookFilePart, label: String, hash: String?): String {
        val files = app.downloads.downloadAndExtract(part) { prog ->
            _magnetState.value = _magnetState.value.copy(busy = true, progress = prog)
        }
        var firstId = ""
        files.forEach { file ->
            val saved = app.library.saveDownloadedEbook(
                tempFile = file,
                fallbackTitle = file.name.substringBeforeLast('.'),
                sourceType = SourceType.MAGNET,
                sourceName = label,
                infoHash = hash,
            )
            if (firstId.isEmpty()) firstId = saved.id
        }
        return firstId
    }

    fun updateRating(bookId: String, rating: Int) {
        viewModelScope.launch { app.library.updateRating(bookId, rating) }
    }

    fun updateFavorite(bookId: String, favorite: Boolean) {
        viewModelScope.launch { app.library.updateFavorite(bookId, favorite) }
    }

    fun updateShelfStatus(bookId: String, status: ShelfStatus) {
        viewModelScope.launch { app.library.updateShelfStatus(bookId, status) }
    }

    fun deleteBook(bookId: String, deleteFileOnly: Boolean) {
        viewModelScope.launch {
            app.library.deleteBook(bookId, deleteFileOnly)
            _notice.value = if (deleteFileOnly) "Fichier local supprimé." else "Livre retiré de la bibliothèque."
        }
    }

    fun removeDuplicateBooks(onRemovedIds: (List<String>) -> Unit = {}) {
        viewModelScope.launch {
            val removed = app.library.removeDuplicateBooks()
            if (removed.isNotEmpty()) {
                onRemovedIds(removed)
                _notice.value = "${removed.size} doublon(s) supprimé(s)."
            } else {
                _notice.value = "Aucun doublon trouvé."
            }
        }
    }
}
