package io.github.debridread.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.debridread.MainActivity
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.ReaderMode
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.reader.EpubReaderView
import io.github.debridread.reader.EpubViewController
import io.github.debridread.reader.ExternalReaderLauncher
import io.github.debridread.reader.NotesExporter
import io.github.debridread.reader.PdfReaderView
import io.github.debridread.reader.TextReaderView
import io.github.debridread.reader.TextSelectionPayload
import kotlin.math.roundToInt

private enum class ReaderSheet { NONE, NAV, APPEARANCE }

@Composable
fun ReaderScreen(
    model: ReaderViewModel,
    settings: ReaderSettings,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onBackToLibrary: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val ttsState by model.ttsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val epubController = remember { EpubViewController() }

    var activeSheet by remember { mutableStateOf(ReaderSheet.NONE) }
    var navInitialTab by remember { mutableIntStateOf(0) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var creatingNoteFor by remember { mutableStateOf<TextSelectionPayload?>(null) }

    val markdownExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val md = model.exportNotesMarkdown()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(md.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Notes exportées en Markdown.", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Erreur d'export : ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Keep screen on + custom brightness override (always restored on dispose)
    DisposableEffect(state.isActive, settings.keepScreenOn, settings.brightness) {
        val window = (context as? Activity)?.window
        if (state.isActive && settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = if (state.isActive && settings.brightness >= 0f) {
                settings.brightness.coerceIn(0.05f, 1.0f)
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = attrs
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = attrs
            }
        }
    }

    // Hardware volume keys turn pages while reading
    DisposableEffect(state.isActive, state.format, settings.volumeKeysTurnPages) {
        val activity = context as? MainActivity
        if (state.isActive && settings.volumeKeysTurnPages) {
            activity?.volumeKeyHandler = { isVolumeUp ->
                when (state.format) {
                    EbookFormat.EPUB -> {
                        if (isVolumeUp) epubController.turnPrevPage() else epubController.turnNextPage()
                    }
                    else -> {
                        if (isVolumeUp) model.prevChapterOrPage(openLastPage = true) else model.nextChapterOrPage()
                    }
                }
                true
            }
        }
        onDispose {
            activity?.volumeKeyHandler = null
            model.flushSession()
        }
    }

    // Highlight active TTS sentence inside EPUB WebView
    LaunchedEffect(ttsState.active, ttsState.currentText, state.format) {
        if (state.format == EbookFormat.EPUB) {
            epubController.highlightTtsSentence(if (ttsState.active) ttsState.currentText else null)
        }
    }

    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("Ouverture du livre…")
            }
        }
        return
    }

    if (state.error != null) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onBackToLibrary) { Text("Retour à la bibliothèque") }
            }
        }
        return
    }

    val book = state.book
    if (book == null) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Aucun livre ouvert", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Sélectionnez un livre dans votre bibliothèque pour commencer la lecture.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onBackToLibrary) { Text("Ouvrir la bibliothèque") }
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Active reader surface
        when (state.format) {
            EbookFormat.EPUB -> {
                val parser = model.epubParser
                if (parser != null) {
                    EpubReaderView(
                        parser = parser,
                        chapterIndex = state.chapterIndex,
                        initialScrollFraction = state.scrollFraction,
                        openAtLastPage = state.openAtLastPage,
                        anchorFragment = state.activeAnchor,
                        settings = settings,
                        highlights = state.highlights,
                        controller = epubController,
                        modifier = Modifier.fillMaxSize(),
                        onToggleChrome = model::toggleChrome,
                        onHideChrome = model::hideChrome,
                        onRequestPrevChapter = { model.prevChapterOrPage(openLastPage = true) },
                        onRequestNextChapter = model::nextChapterOrPage,
                        onProgressChanged = model::onScrollFractionChanged,
                        onInternalLinkChapter = { idx, frag -> model.goToChapter(idx, 0f, false, frag) },
                        onPageInfoChanged = model::onEpubPageInfo,
                        onTextSelected = model::onTextSelected,
                        onSelectionCleared = model::clearPendingSelection,
                        onHighlightTapped = model::selectHighlightById,
                        onImageTapped = model::openImageLightbox,
                    )
                }
            }
            EbookFormat.PDF -> {
                val doc = model.pdfDocument
                if (doc != null) {
                    PdfReaderView(
                        document = doc,
                        initialPage = state.pageIndex,
                        settings = settings,
                        modifier = Modifier.fillMaxSize(),
                        onToggleChrome = model::toggleChrome,
                        onHideChrome = model::hideChrome,
                        onPageChanged = model::goToPdfPage,
                    )
                }
            }
            EbookFormat.TXT -> {
                val chapter = model.textChapters.getOrNull(state.chapterIndex)
                if (chapter != null) {
                    TextReaderView(
                        chapter = chapter,
                        chapterIndex = state.chapterIndex,
                        initialScrollFraction = state.scrollFraction,
                        settings = settings,
                        modifier = Modifier.fillMaxSize(),
                        onToggleChrome = model::toggleChrome,
                        onHideChrome = model::hideChrome,
                        onPrevChapter = { model.prevChapterOrPage(openLastPage = true) },
                        onNextChapter = model::nextChapterOrPage,
                        onScrollChanged = model::onScrollFractionChanged,
                    )
                }
            }
            EbookFormat.OTHER -> Unit
        }

        // Subtle Koodo header when chrome is hidden
        if (!state.showChrome && settings.showHeaderTitle && !ttsState.active) {
            ReadingStatusHeader(
                bookTitle = book.title,
                chapterTitle = state.chapterTitle,
                theme = settings.theme,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        // Subtle Koodo status footer when chrome is hidden
        if (!state.showChrome && settings.showStatusFooter && !ttsState.active) {
            ReadingStatusFooter(
                state = state,
                theme = settings.theme,
                mode = settings.mode,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // Floating selection popup bar (EPUB)
        state.pendingSelection?.let { sel ->
            SelectionActionBar(
                selection = sel,
                onHighlight = { color, style ->
                    model.createHighlight(sel, color, style)
                    epubController.clearSelection()
                },
                onNote = {
                    creatingNoteFor = sel
                    model.clearPendingSelection()
                    epubController.clearSelection()
                },
                onDictionary = {
                    val word = sel.quote.split(Regex("\\s+")).firstOrNull() ?: sel.quote
                    model.lookupDictionary(word)
                    epubController.clearSelection()
                },
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Extrait", sel.quote))
                    Toast.makeText(context, "Texte copié", Toast.LENGTH_SHORT).show()
                    model.clearPendingSelection()
                    epubController.clearSelection()
                },
                onSpeak = {
                    model.startTts(fromQuote = sel.quote)
                    epubController.clearSelection()
                },
                onDismiss = {
                    model.clearPendingSelection()
                    epubController.clearSelection()
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (state.showChrome) 72.dp else 20.dp),
            )
        }

        // Floating TTS control bar
        if (ttsState.active) {
            TtsControlBar(
                ttsState = ttsState,
                onTogglePlay = model::toggleTtsPlayPause,
                onPrev = model::ttsPrev,
                onNext = model::ttsNext,
                onSpeedChange = model::ttsSetSpeed,
                onStop = model::stopTts,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (state.showChrome) 112.dp else 18.dp),
            )
        }

        // Top overlay bar
        AnimatedVisibility(
            visible = state.showChrome,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBackToLibrary) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Bibliothèque")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            book.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            state.chapterTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.format != EbookFormat.PDF) {
                        IconButton(onClick = {
                            if (ttsState.active) model.stopTts() else model.startTts()
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Lecture audio (TTS)",
                                tint = if (ttsState.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    IconButton(onClick = {
                        navInitialTab = 0
                        activeSheet = ReaderSheet.NAV
                    }) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Navigation & notes")
                    }
                    IconButton(onClick = { activeSheet = ReaderSheet.APPEARANCE }) {
                        Icon(Icons.Default.FormatSize, contentDescription = "Apparence")
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Plus d'options")
                        }
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Ajouter un repère") },
                                leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    model.addBookmarkHere()
                                    Toast.makeText(context, "Repère ajouté", Toast.LENGTH_SHORT).show()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Rechercher") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    navInitialTab = 3
                                    activeSheet = ReaderSheet.NAV
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Notes & surlignages") },
                                leadingIcon = { Icon(Icons.Default.EditNote, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    navInitialTab = 1
                                    activeSheet = ReaderSheet.NAV
                                },
                            )
                            if (!book.localFilePath.isNullOrBlank()) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Ouvrir dans une autre app") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        ExternalReaderLauncher.openWithExternalReader(context, book.localFilePath, state.format)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom overlay bar
        AnimatedVisibility(
            visible = state.showChrome,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val maxIndex = if (state.format == EbookFormat.PDF) {
                        (state.totalPages - 1).coerceAtLeast(1)
                    } else {
                        (state.totalChapters - 1).coerceAtLeast(1)
                    }
                    val curIndex = if (state.format == EbookFormat.PDF) state.pageIndex else state.chapterIndex
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (state.format == EbookFormat.EPUB) epubController.turnPrevPage()
                                else model.prevChapterOrPage(openLastPage = true)
                            },
                            enabled = curIndex > 0 || state.format == EbookFormat.EPUB,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Précédent")
                        }
                        Slider(
                            value = curIndex.toFloat(),
                            onValueChange = { raw ->
                                val idx = raw.roundToInt()
                                if (state.format == EbookFormat.PDF) model.goToPdfPage(idx)
                                else model.goToChapter(idx, 0f, openAtLastPage = false)
                            },
                            valueRange = 0f..maxIndex.toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                if (state.format == EbookFormat.EPUB) epubController.turnNextPage()
                                else model.nextChapterOrPage()
                            },
                            enabled = curIndex < maxIndex || state.format == EbookFormat.EPUB,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Suivant")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val positionLabel = if (state.format == EbookFormat.PDF) {
                            "Page ${state.pageIndex + 1} sur ${state.totalPages}"
                        } else if ((settings.mode == ReaderMode.PAGINATED || settings.mode == ReaderMode.DOUBLE_PAGE) && state.epubSubTotal > 1) {
                            "Chap. ${state.chapterIndex + 1}/${state.totalChapters} · p.${state.epubSubPage}/${state.epubSubTotal}"
                        } else {
                            "Chapitre ${state.chapterIndex + 1} sur ${state.totalChapters}"
                        }
                        Text(positionLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.estimatedBookMinutesLeft > 0) {
                            Text(
                                "~${state.estimatedBookMinutesLeft} min restantes",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "${(state.overallProgress * 100f).roundToInt()} %",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    // Unified Navigation Sheet (Sommaire, Notes, Repères, Chercher)
    if (activeSheet == ReaderSheet.NAV) {
        ReaderNavigationSheet(
            state = state,
            initialTab = navInitialTab,
            onSelectToc = { entry ->
                model.goToChapter(entry.chapterIndex, 0f, openAtLastPage = false, anchorFragment = entry.fragment)
            },
            onSelectHighlight = { hl ->
                if (hl.chapterIndex != state.chapterIndex) {
                    model.goToChapter(hl.chapterIndex, 0f, openAtLastPage = false)
                }
                epubController.scrollToQuote(hl.quote)
            },
            onEditHighlight = { hl -> model.openHighlightEditor(hl) },
            onDeleteHighlight = { id -> model.deleteHighlight(id) },
            onExportMarkdown = {
                val safe = book.title.replace(Regex("[^\\p{L}\\p{N}._ \\-]+"), "_").take(50)
                markdownExportLauncher.launch("${safe}-notes.md")
            },
            onShareMarkdown = {
                NotesExporter.shareNotes(context, book.title, model.exportNotesMarkdown())
            },
            onAddBookmark = model::addBookmarkHere,
            onJumpBookmark = model::jumpToBookmark,
            onDeleteBookmark = model::deleteBookmark,
            onSearchQuery = model::searchInBook,
            onJumpSearchHit = { ch -> model.goToChapter(ch, 0f, openAtLastPage = false) },
            onDismiss = { activeSheet = ReaderSheet.NONE },
        )
    }

    // Tabbed Appearance Sheet (Thème, Police, Mise en page)
    if (activeSheet == ReaderSheet.APPEARANCE) {
        ReaderAppearanceSheet(
            format = state.format,
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            onDismiss = { activeSheet = ReaderSheet.NONE },
        )
    }

    // Create note dialog from selection
    creatingNoteFor?.let { sel ->
        HighlightEditDialog(
            quote = sel.quote,
            initialColor = HighlightColor.YELLOW,
            initialStyle = HighlightStyle.BACKGROUND,
            initialNote = "",
            isExisting = false,
            onSave = { color, style, note ->
                model.createHighlight(sel, color, style, note)
                creatingNoteFor = null
            },
            onDismiss = { creatingNoteFor = null },
        )
    }

    // Edit existing highlight dialog
    state.editingHighlight?.let { existing ->
        HighlightEditDialog(
            quote = existing.quote,
            initialColor = HighlightColor.fromCode(existing.color),
            initialStyle = HighlightStyle.fromCode(existing.style),
            initialNote = existing.note.orEmpty(),
            isExisting = true,
            onSave = { color, style, note ->
                model.updateHighlight(
                    existing.copy(
                        color = color.name,
                        style = style.name,
                        note = note.trim().takeIf { it.isNotBlank() },
                    ),
                )
            },
            onDelete = { model.deleteHighlight(existing.id) },
            onDismiss = model::dismissHighlightEditor,
        )
    }

    // Dictionary dialog
    state.dictionaryWord?.let { word ->
        DictionaryDialog(
            word = word,
            loading = state.dictionaryLoading,
            entry = state.dictionaryEntry,
            onDismiss = model::dismissDictionary,
        )
    }

    // Fullscreen illustration lightbox
    state.lightboxImageBytes?.let { bytes ->
        ImageLightboxDialog(
            imageBytes = bytes,
            onDismiss = model::closeImageLightbox,
        )
    }
}
