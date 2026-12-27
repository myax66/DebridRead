package io.github.debridread.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.debridread.DebridReadApplication
import io.github.debridread.domain.EbookFilePart
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.OpeningProgress
import io.github.debridread.domain.RecommendationFeed
import io.github.debridread.domain.SearchItem
import io.github.debridread.domain.SearchSourceProgress
import io.github.debridread.domain.SourceType
import io.github.debridread.network.AllDebridClient
import io.github.debridread.network.SearchEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchUiState(
    val query: String = "",
    val languageFilter: String = "",
    val formatFilter: EbookFormat? = null,
    val cachedOnly: Boolean = false,
    val searching: Boolean = false,
    val hasSearched: Boolean = false,
    val results: List<SearchItem> = emptyList(),
    val sources: List<SearchSourceProgress> = emptyList(),
    val warnings: List<String> = emptyList(),
    val recommendations: RecommendationFeed = RecommendationFeed(),
    val loadingRecommendations: Boolean = false,
    val activeItemId: String? = null,
    val openingProgress: OpeningProgress? = null,
    val actionError: String? = null,
    val actionMessage: String? = null,
    val pendingItem: SearchItem? = null,
    val pendingFiles: List<EbookFilePart> = emptyList(),
)

class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DebridReadApplication

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var openJob: Job? = null
    private var recJob: Job? = null

    init {
        viewModelScope.launch {
            app.library.booksWithProgress.collect { books ->
                loadRecommendations(forceRefresh = false, snapshot = books)
            }
        }
    }

    fun loadRecommendations(
        forceRefresh: Boolean = false,
        snapshot: List<io.github.debridread.data.BookWithProgress>? = null,
    ) {
        recJob?.cancel()
        recJob = viewModelScope.launch {
            _state.update { it.copy(loadingRecommendations = true) }
            try {
                val langOverride = app.config.value.languageFilter.takeIf { it == "fr" || it == "en" }
                val feed = withContext(Dispatchers.IO) {
                    val books = snapshot ?: app.library.booksWithProgress.first()
                    val times = app.library.readingTimeByBook()
                    app.recommendations.recommend(
                        books = books,
                        readingTimeMsByBook = times,
                        preferredLanguageOverride = langOverride,
                        forceRefresh = forceRefresh,
                    )
                }
                _state.update { it.copy(recommendations = feed, loadingRecommendations = false) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.w("DebridRead", "Recommendations failed", t)
                _state.update { it.copy(loadingRecommendations = false) }
            }
        }
    }

    fun setQuery(q: String) {
        _state.update { it.copy(query = q) }
    }

    fun setLanguageFilter(lang: String) {
        _state.update { it.copy(languageFilter = lang) }
        if (_state.value.hasSearched && _state.value.query.isNotBlank()) runSearch()
    }

    fun setFormatFilter(format: EbookFormat?) {
        _state.update { it.copy(formatFilter = format) }
        if (_state.value.hasSearched && _state.value.query.isNotBlank()) runSearch()
    }

    fun setCachedOnly(enabled: Boolean) {
        _state.update { it.copy(cachedOnly = enabled) }
        if (_state.value.hasSearched && _state.value.query.isNotBlank()) runSearch()
    }

    fun searchFor(query: String) {
        _state.update { it.copy(query = query) }
        runSearch()
    }

    fun runSearch() {
        val q = _state.value.query.trim()
        if (q.isBlank()) return
        searchJob?.cancel()
        val cfg = app.config.value
        val current = _state.value
        searchJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    searching = true,
                    hasSearched = true,
                    results = emptyList(),
                    sources = emptyList(),
                    warnings = emptyList(),
                    actionError = null,
                )
            }
            try {
                withContext(Dispatchers.Default) {
                    val engine = SearchEngine(
                        config = cfg,
                        registry = app.magnetRegistry,
                        catalog = app.catalog,
                    )
                    engine.search(
                        query = q,
                        languageOverride = current.languageFilter,
                        formatOverride = current.formatFilter,
                        cachedOnly = current.cachedOnly,
                    ) { progress ->
                        _state.update {
                            it.copy(
                                searching = !progress.finished,
                                results = progress.page.results,
                                sources = progress.sources,
                                warnings = progress.page.warnings,
                            )
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (t: Throwable) {
                Log.e("DebridRead", "Search failed", t)
                _state.update {
                    it.copy(searching = false, actionError = t.message ?: "Erreur pendant la recherche.")
                }
            } finally {
                _state.update { it.copy(searching = false) }
            }
        }
    }

    fun cancelOpen() {
        openJob?.cancel()
        openJob = null
        _state.update { it.copy(activeItemId = null, openingProgress = null, actionMessage = "Téléchargement annulé.") }
    }

    fun clearActionFeedback() {
        _state.update { it.copy(actionError = null, actionMessage = null) }
    }

    fun dismissFilePicker() {
        _state.update { it.copy(pendingItem = null, pendingFiles = emptyList()) }
    }

    fun openOrDownload(item: SearchItem, onBookReady: (String) -> Unit) {
        val cfg = app.config.value
        if (item.sourceType == SourceType.ALLDEBRID && !cfg.hasAllDebrid) {
            _state.update {
                it.copy(actionError = "Configurez votre clé API AllDebrid dans Réglages pour télécharger ce torrent.")
            }
            return
        }
        openJob?.cancel()
        openJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    activeItemId = item.id,
                    openingProgress = null,
                    actionError = null,
                    actionMessage = null,
                )
            }
            try {
                val resolution = withContext(Dispatchers.IO) {
                    val client = AllDebridClient(cfg.allDebridApiKey, registry = app.magnetRegistry)
                    client.resolve(item.resolver) { prog ->
                        _state.update { it.copy(openingProgress = prog) }
                    }
                }
                if (!resolution.ready) {
                    _state.update {
                        it.copy(
                            activeItemId = null,
                            openingProgress = null,
                            actionMessage = resolution.message,
                        )
                    }
                    return@launch
                }
                if (resolution.files.size > 1) {
                    _state.update {
                        it.copy(
                            activeItemId = null,
                            openingProgress = null,
                            pendingItem = item,
                            pendingFiles = resolution.files,
                        )
                    }
                } else {
                    val part = resolution.files.first()
                    val bookId = withContext(Dispatchers.IO) { downloadPart(item, part) }
                    _state.update {
                        it.copy(
                            activeItemId = null,
                            openingProgress = null,
                            actionMessage = "« ${item.title} » ajouté à la bibliothèque !",
                        )
                    }
                    onBookReady(bookId)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.e("DebridRead", "Open/download failed", e)
                _state.update {
                    it.copy(
                        activeItemId = null,
                        openingProgress = null,
                        actionError = e.message ?: "Impossible d'ouvrir ce livre.",
                    )
                }
            }
        }
    }

    fun downloadSelectedFiles(item: SearchItem, selected: List<EbookFilePart>, onBookReady: (String) -> Unit) {
        if (selected.isEmpty()) return
        dismissFilePicker()
        openJob?.cancel()
        openJob = viewModelScope.launch {
            _state.update { it.copy(activeItemId = item.id, actionError = null) }
            try {
                val firstId = withContext(Dispatchers.IO) {
                    var id = ""
                    selected.forEach { part ->
                        val saved = downloadPart(item, part)
                        if (id.isEmpty()) id = saved
                    }
                    id
                }
                _state.update {
                    it.copy(
                        activeItemId = null,
                        openingProgress = null,
                        actionMessage = "${selected.size} livre(s) ajouté(s) à votre bibliothèque !",
                    )
                }
                if (firstId.isNotEmpty()) onBookReady(firstId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.e("DebridRead", "Open/download failed", e)
                _state.update {
                    it.copy(activeItemId = null, openingProgress = null, actionError = e.message ?: "Échec du téléchargement.")
                }
            }
        }
    }

    private suspend fun downloadPart(item: SearchItem, part: EbookFilePart): String {
        val files = app.downloads.downloadAndExtract(part) { prog ->
            _state.update { it.copy(openingProgress = prog) }
        }
        var firstId = ""
        files.forEachIndexed { idx, file ->
            val fallbackTitle = if (files.size == 1) item.title else file.name.substringBeforeLast('.')
            val saved = app.library.saveDownloadedEbook(
                tempFile = file,
                fallbackTitle = fallbackTitle,
                fallbackAuthor = item.author,
                sourceType = item.sourceType,
                sourceName = item.sourceName,
                coverUrl = item.coverUrl,
                language = item.language,
                infoHash = item.infoHash,
            )
            if (idx == 0) firstId = saved.id
        }
        return firstId
    }
}
