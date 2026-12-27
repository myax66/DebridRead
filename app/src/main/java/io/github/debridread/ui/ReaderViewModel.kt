package io.github.debridread.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.debridread.DebridReadApplication
import io.github.debridread.data.BookEntity
import io.github.debridread.data.BookmarkEntity
import io.github.debridread.data.HighlightEntity
import io.github.debridread.data.ReadingProgressEntity
import io.github.debridread.domain.BookSearchHit
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.TocEntry
import io.github.debridread.reader.DictionaryClient
import io.github.debridread.reader.DictionaryEntry
import io.github.debridread.reader.EpubParser
import io.github.debridread.reader.NotesExporter
import io.github.debridread.reader.PdfBookDocument
import io.github.debridread.reader.ReaderTtsController
import io.github.debridread.reader.TextBookParser
import io.github.debridread.reader.TextChapter
import io.github.debridread.reader.TextSelectionPayload
import io.github.debridread.reader.TtsState
import io.github.debridread.reader.TtsTextSplitter
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReaderUiState(
    val book: BookEntity? = null,
    val format: EbookFormat = EbookFormat.OTHER,
    val loading: Boolean = false,
    val error: String? = null,
    val chapterIndex: Int = 0,
    val totalChapters: Int = 1,
    val chapterTitle: String = "",
    val pageIndex: Int = 0,
    val totalPages: Int = 1,
    val scrollFraction: Float = 0f,
    val epubSubPage: Int = 1,
    val epubSubTotal: Int = 1,
    val openAtLastPage: Boolean = false,
    val activeAnchor: String? = null,
    val toc: List<TocEntry> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
    val pendingSelection: TextSelectionPayload? = null,
    val editingHighlight: HighlightEntity? = null,
    val lightboxImageBytes: ByteArray? = null,
    val dictionaryWord: String? = null,
    val dictionaryLoading: Boolean = false,
    val dictionaryEntry: DictionaryEntry? = null,
    val chapterWordCounts: IntArray = IntArray(0),
    val totalReadingTimeMs: Long = 0L,
    val searchQuery: String = "",
    val searchHits: List<BookSearchHit> = emptyList(),
    val searchingInBook: Boolean = false,
    val showChrome: Boolean = true,
) {
    val overallProgress: Float
        get() = when (format) {
            EbookFormat.PDF -> if (totalPages <= 1) 1f else (pageIndex.toFloat() / (totalPages - 1)).coerceIn(0f, 1f)
            else -> ((chapterIndex.toFloat() + scrollFraction) / totalChapters.coerceAtLeast(1)).coerceIn(0f, 1f)
        }

    val totalWords: Int
        get() = chapterWordCounts.sum()

    val estimatedChapterMinutesLeft: Int
        get() {
            val words = chapterWordCounts.getOrNull(chapterIndex) ?: return 0
            val remaining = (words * (1f - scrollFraction.coerceIn(0f, 1f))).roundToInt()
            return if (remaining <= 0) 0 else TtsTextSplitter.estimateMinutes(remaining)
        }

    val estimatedBookMinutesLeft: Int
        get() {
            if (chapterWordCounts.isEmpty()) return 0
            val currentRemaining = ((chapterWordCounts.getOrNull(chapterIndex) ?: 0) * (1f - scrollFraction.coerceIn(0f, 1f))).roundToInt()
            var total = currentRemaining
            for (i in (chapterIndex + 1) until chapterWordCounts.size) {
                total += chapterWordCounts[i]
            }
            return if (total <= 0) 0 else TtsTextSplitter.estimateMinutes(total)
        }

    val isActive: Boolean get() = book != null
}

class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DebridReadApplication
    private val dictionary = DictionaryClient()

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val ttsController = ReaderTtsController(application) {
        onTtsChapterComplete()
    }
    val ttsState: StateFlow<TtsState> = ttsController.state

    var epubParser: EpubParser? = null
        private set
    var pdfDocument: PdfBookDocument? = null
        private set
    var textChapters: List<TextChapter> = emptyList()
        private set

    private var bookmarkJob: Job? = null
    private var highlightJob: Job? = null
    private var statsJob: Job? = null
    private var saveJob: Job? = null
    private var sessionStartedAt: Long = 0L

    fun openBook(bookId: String) {
        if (_state.value.book?.id == bookId && (epubParser != null || pdfDocument != null || textChapters.isNotEmpty())) {
            return
        }
        ttsController.stop()
        flushSession()
        closeResources()
        viewModelScope.launch {
            _state.value = ReaderUiState(loading = true)
            val book = app.library.getBook(bookId)
            if (book == null || book.localFilePath.isNullOrBlank()) {
                _state.value = ReaderUiState(error = "Fichier du livre introuvable. Téléchargez-le à nouveau.")
                return@launch
            }
            val file = File(book.localFilePath)
            if (!file.exists()) {
                _state.value = ReaderUiState(error = "Le fichier n'existe plus sur l'appareil.")
                return@launch
            }
            val format = EbookFormat.fromCode(book.format)
            val saved = app.library.getProgress(bookId)
            try {
                when (format) {
                    EbookFormat.EPUB -> {
                        val parser = withContext(Dispatchers.IO) { EpubParser(file) }
                        epubParser = parser
                        val total = parser.getChapterCount().coerceAtLeast(1)
                        val ch = (saved?.chapterIndex ?: 0).coerceIn(0, total - 1)
                        _state.value = ReaderUiState(
                            book = book,
                            format = format,
                            chapterIndex = ch,
                            totalChapters = total,
                            chapterTitle = parser.getChapterTitle(ch),
                            scrollFraction = saved?.scrollFraction ?: 0f,
                            toc = parser.toc,
                            showChrome = true,
                        )
                    }
                    EbookFormat.PDF -> {
                        val doc = withContext(Dispatchers.IO) { PdfBookDocument(file) }
                        pdfDocument = doc
                        val total = doc.pageCount.coerceAtLeast(1)
                        val page = (saved?.pageIndex ?: 0).coerceIn(0, total - 1)
                        _state.value = ReaderUiState(
                            book = book,
                            format = format,
                            pageIndex = page,
                            totalPages = total,
                            chapterTitle = "Page ${page + 1} / $total",
                            showChrome = true,
                        )
                    }
                    EbookFormat.TXT -> {
                        val chapters = withContext(Dispatchers.IO) { TextBookParser.parse(file) }
                        textChapters = chapters
                        val total = chapters.size.coerceAtLeast(1)
                        val ch = (saved?.chapterIndex ?: 0).coerceIn(0, total - 1)
                        _state.value = ReaderUiState(
                            book = book,
                            format = format,
                            chapterIndex = ch,
                            totalChapters = total,
                            chapterTitle = chapters.getOrNull(ch)?.title ?: "Texte",
                            scrollFraction = saved?.scrollFraction ?: 0f,
                            toc = TextBookParser.toToc(chapters),
                            showChrome = true,
                        )
                    }
                    EbookFormat.OTHER -> {
                        _state.value = ReaderUiState(error = "Format non pris en charge par le lecteur intégré.")
                        return@launch
                    }
                }
                sessionStartedAt = System.currentTimeMillis()
                app.library.markOpened(bookId)
                observeBookmarks(bookId)
                observeHighlights(bookId)
                loadStatsAsync(bookId, format)
            } catch (e: Exception) {
                closeResources()
                _state.value = ReaderUiState(error = e.message ?: "Impossible d'ouvrir ce fichier.")
            }
        }
    }

    private fun loadStatsAsync(bookId: String, format: EbookFormat) {
        statsJob?.cancel()
        statsJob = viewModelScope.launch {
            val timeMs = withContext(Dispatchers.IO) { app.library.totalReadingTimeMs(bookId) }
            val counts = withContext(Dispatchers.IO) {
                when (format) {
                    EbookFormat.EPUB -> runCatching { epubParser?.computeChapterWordCounts() }.getOrNull() ?: IntArray(0)
                    EbookFormat.TXT -> IntArray(textChapters.size) { TtsTextSplitter.countWords(textChapters[it].content) }
                    else -> IntArray(0)
                }
            }
            _state.update { it.copy(totalReadingTimeMs = timeMs, chapterWordCounts = counts) }
        }
    }

    private fun observeBookmarks(bookId: String) {
        bookmarkJob?.cancel()
        bookmarkJob = viewModelScope.launch {
            app.library.observeBookmarks(bookId).collect { list ->
                _state.update { it.copy(bookmarks = list) }
            }
        }
    }

    private fun observeHighlights(bookId: String) {
        highlightJob?.cancel()
        highlightJob = viewModelScope.launch {
            app.library.observeHighlights(bookId).collect { list ->
                _state.update { it.copy(highlights = list) }
            }
        }
    }

    fun toggleChrome() {
        _state.update { it.copy(showChrome = !it.showChrome) }
    }

    fun hideChrome() {
        if (_state.value.showChrome) {
            _state.update { it.copy(showChrome = false) }
        }
    }

    fun goToChapter(
        index: Int,
        scrollFraction: Float = 0f,
        openAtLastPage: Boolean = false,
        anchorFragment: String? = null,
    ) {
        val current = _state.value
        val clamped = index.coerceIn(0, current.totalChapters - 1)
        val title = when (current.format) {
            EbookFormat.EPUB -> epubParser?.getChapterTitle(clamped) ?: "Chapitre ${clamped + 1}"
            EbookFormat.TXT -> textChapters.getOrNull(clamped)?.title ?: "Section ${clamped + 1}"
            else -> current.chapterTitle
        }
        _state.update {
            it.copy(
                chapterIndex = clamped,
                chapterTitle = title,
                scrollFraction = if (openAtLastPage) 1f else scrollFraction.coerceIn(0f, 1f),
                openAtLastPage = openAtLastPage,
                activeAnchor = anchorFragment,
                pendingSelection = null,
                epubSubPage = 1,
                epubSubTotal = 1,
            )
        }
        scheduleSave()
    }

    fun nextChapterOrPage() {
        val s = _state.value
        if (s.format == EbookFormat.PDF) {
            goToPdfPage(s.pageIndex + 1)
        } else if (s.chapterIndex < s.totalChapters - 1) {
            goToChapter(s.chapterIndex + 1, 0f, openAtLastPage = false)
        }
    }

    fun prevChapterOrPage(openLastPage: Boolean = true) {
        val s = _state.value
        if (s.format == EbookFormat.PDF) {
            goToPdfPage(s.pageIndex - 1)
        } else if (s.chapterIndex > 0) {
            goToChapter(s.chapterIndex - 1, if (openLastPage) 1f else 0f, openAtLastPage = openLastPage)
        }
    }

    fun goToPdfPage(page: Int) {
        val s = _state.value
        val clamped = page.coerceIn(0, s.totalPages - 1)
        _state.update {
            it.copy(
                pageIndex = clamped,
                chapterTitle = "Page ${clamped + 1} / ${s.totalPages}",
            )
        }
        scheduleSave()
    }

    fun onScrollFractionChanged(fraction: Float) {
        _state.update { it.copy(scrollFraction = fraction.coerceIn(0f, 1f)) }
        scheduleSave()
    }

    fun onEpubPageInfo(current: Int, total: Int) {
        _state.update { it.copy(epubSubPage = current, epubSubTotal = total) }
    }

    // Text selection & Highlights
    fun onTextSelected(selection: TextSelectionPayload) {
        _state.update { it.copy(pendingSelection = selection) }
    }

    fun clearPendingSelection() {
        _state.update { it.copy(pendingSelection = null) }
    }

    fun createHighlight(
        selection: TextSelectionPayload,
        color: HighlightColor,
        style: HighlightStyle = HighlightStyle.BACKGROUND,
        note: String? = null,
    ) {
        val s = _state.value
        val bookId = s.book?.id ?: return
        val entity = HighlightEntity(
            id = UUID.randomUUID().toString(),
            bookId = bookId,
            chapterIndex = s.chapterIndex,
            chapterTitle = s.chapterTitle,
            quote = selection.quote.trim(),
            prefix = selection.prefix,
            suffix = selection.suffix,
            color = color.name,
            style = style.name,
            note = note?.trim()?.takeIf { it.isNotBlank() },
            createdAt = System.currentTimeMillis(),
        )
        _state.update { it.copy(pendingSelection = null) }
        viewModelScope.launch {
            app.library.saveHighlight(entity)
        }
    }

    fun openHighlightEditor(highlight: HighlightEntity) {
        _state.update { it.copy(editingHighlight = highlight, pendingSelection = null) }
    }

    fun selectHighlightById(id: String) {
        val found = _state.value.highlights.firstOrNull { it.id == id } ?: return
        openHighlightEditor(found)
    }

    fun dismissHighlightEditor() {
        _state.update { it.copy(editingHighlight = null) }
    }

    fun updateHighlight(highlight: HighlightEntity) {
        _state.update { it.copy(editingHighlight = null) }
        viewModelScope.launch {
            app.library.saveHighlight(highlight)
        }
    }

    fun deleteHighlight(id: String) {
        _state.update { it.copy(editingHighlight = null) }
        viewModelScope.launch {
            app.library.deleteHighlight(id)
        }
    }

    // Dictionary
    fun lookupDictionary(rawWord: String) {
        val cleaned = DictionaryClient.cleanWord(rawWord)
        if (cleaned.isBlank()) return
        val lang = _state.value.book?.language ?: "fr"
        _state.update {
            it.copy(
                dictionaryWord = cleaned,
                dictionaryLoading = true,
                dictionaryEntry = null,
                pendingSelection = null,
            )
        }
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { dictionary.lookup(cleaned, lang) }
            _state.update { it.copy(dictionaryLoading = false, dictionaryEntry = entry) }
        }
    }

    fun dismissDictionary() {
        _state.update { it.copy(dictionaryWord = null, dictionaryLoading = false, dictionaryEntry = null) }
    }

    // Image lightbox
    fun openImageLightbox(resourcePath: String) {
        val parser = epubParser ?: return
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { parser.readResource(resourcePath) }
            if (bytes != null && bytes.isNotEmpty()) {
                _state.update { it.copy(lightboxImageBytes = bytes) }
            }
        }
    }

    fun closeImageLightbox() {
        _state.update { it.copy(lightboxImageBytes = null) }
    }

    // Text-to-Speech
    fun startTts(fromQuote: String? = null) {
        val s = _state.value
        val lang = s.book?.language ?: "fr"
        viewModelScope.launch {
            val plain = withContext(Dispatchers.IO) {
                when (s.format) {
                    EbookFormat.EPUB -> epubParser?.getChapterPlainText(s.chapterIndex).orEmpty()
                    EbookFormat.TXT -> textChapters.getOrNull(s.chapterIndex)?.content.orEmpty()
                    else -> ""
                }
            }
            val sentences = TtsTextSplitter.splitSentences(plain)
            val startIdx = if (!fromQuote.isNullOrBlank()) {
                val needle = fromQuote.trim().take(30).lowercase()
                sentences.indexOfFirst { it.lowercase().contains(needle) }.coerceAtLeast(0)
            } else {
                0
            }
            _state.update { it.copy(pendingSelection = null) }
            ttsController.start(sentences, startIndex = startIdx, languageTag = lang)
        }
    }

    private fun onTtsChapterComplete() {
        val s = _state.value
        if (s.chapterIndex < s.totalChapters - 1) {
            goToChapter(s.chapterIndex + 1, 0f, openAtLastPage = false)
            startTts()
        } else {
            ttsController.stop()
        }
    }

    fun toggleTtsPlayPause() = ttsController.togglePlayPause()
    fun ttsNext() = ttsController.nextSentence()
    fun ttsPrev() = ttsController.prevSentence()
    fun ttsSetSpeed(speed: Float) = ttsController.setSpeed(speed)
    fun stopTts() = ttsController.stop()

    // Notes Export
    fun exportNotesMarkdown(): String {
        val s = _state.value
        return NotesExporter.toMarkdown(
            bookTitle = s.book?.title ?: "Livre",
            bookAuthor = s.book?.author,
            highlights = s.highlights,
            bookmarks = s.bookmarks,
        )
    }

    // Bookmarks
    fun addBookmarkHere(note: String? = null) {
        val s = _state.value
        val bookId = s.book?.id ?: return
        val label = if (s.format == EbookFormat.PDF) {
            "Page ${s.pageIndex + 1}"
        } else {
            val pct = (s.scrollFraction * 100).toInt()
            "${s.chapterTitle} ($pct %)"
        }
        viewModelScope.launch {
            app.library.addBookmark(bookId, s.chapterIndex, s.pageIndex, s.scrollFraction, label, note)
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch { app.library.deleteBookmark(bookmarkId) }
    }

    fun jumpToBookmark(bookmark: BookmarkEntity) {
        if (_state.value.format == EbookFormat.PDF) {
            goToPdfPage(bookmark.pageIndex)
        } else {
            goToChapter(bookmark.chapterIndex, bookmark.scrollFraction, openAtLastPage = false)
        }
    }

    fun searchInBook(query: String) {
        _state.update { it.copy(searchQuery = query, searchingInBook = true) }
        val q = query.trim()
        if (q.length < 2) {
            _state.update { it.copy(searchHits = emptyList(), searchingInBook = false) }
            return
        }
        viewModelScope.launch {
            val hits = withContext(Dispatchers.IO) {
                when (_state.value.format) {
                    EbookFormat.EPUB -> epubParser?.searchInBook(q).orEmpty()
                    EbookFormat.TXT -> TextBookParser.search(textChapters, q)
                    else -> emptyList()
                }
            }
            _state.update { it.copy(searchHits = hits, searchingInBook = false) }
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(450L)
            persistProgress()
        }
    }

    private suspend fun persistProgress() {
        val s = _state.value
        val bookId = s.book?.id ?: return
        val overall = s.overallProgress
        app.library.checkpoint(
            ReadingProgressEntity(
                bookId = bookId,
                chapterIndex = s.chapterIndex,
                chapterTitle = s.chapterTitle,
                totalChapters = s.totalChapters,
                pageIndex = s.pageIndex,
                totalPages = s.totalPages,
                scrollFraction = s.scrollFraction,
                overallProgress = overall,
                completed = overall >= 0.99f,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun flushSession() {
        val bookId = _state.value.book?.id
        val started = sessionStartedAt
        if (bookId != null && started > 0L) {
            val elapsed = System.currentTimeMillis() - started
            sessionStartedAt = 0L
            viewModelScope.launch {
                persistProgress()
                app.library.recordSession(bookId, started, elapsed)
            }
        }
    }

    private fun closeResources() {
        runCatching { epubParser?.close() }
        epubParser = null
        runCatching { pdfDocument?.close() }
        pdfDocument = null
        textChapters = emptyList()
        bookmarkJob?.cancel()
        highlightJob?.cancel()
        statsJob?.cancel()
    }

    fun closeBookIfMatches(bookId: String) {
        if (_state.value.book?.id == bookId) {
            ttsController.stop()
            flushSession()
            closeResources()
            _state.value = ReaderUiState()
        }
    }

    override fun onCleared() {
        ttsController.release()
        flushSession()
        closeResources()
        super.onCleared()
    }
}
