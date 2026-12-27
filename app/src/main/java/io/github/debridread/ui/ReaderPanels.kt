package io.github.debridread.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.debridread.data.BookmarkEntity
import io.github.debridread.data.HighlightEntity
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.ReaderFont
import io.github.debridread.domain.ReaderMode
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.domain.ReaderTheme
import io.github.debridread.domain.TextAlignMode
import io.github.debridread.domain.TocEntry
import io.github.debridread.reader.DictionaryEntry
import io.github.debridread.reader.TextSelectionPayload
import io.github.debridread.reader.TtsState
import java.util.Locale
import kotlin.math.roundToInt

private fun parseColorHex(hex: String): Color =
    Color(android.graphics.Color.parseColor(hex))

fun themePreviewColors(theme: ReaderTheme): Pair<Color, Color> = when (theme) {
    ReaderTheme.LIGHT -> Color(0xFFFFFFFF) to Color(0xFF1D1B1A)
    ReaderTheme.PAPER -> Color(0xFFFBF8F3) to Color(0xFF2A2520)
    ReaderTheme.SEPIA -> Color(0xFFF2E5C9) to Color(0xFF3B2D1F)
    ReaderTheme.SAGE -> Color(0xFFE7EFE5) to Color(0xFF233326)
    ReaderTheme.DARK -> Color(0xFF1D1E22) to Color(0xFFE3E0DB)
    ReaderTheme.AMOLED -> Color(0xFF000000) to Color(0xFFCFCFCF)
}

/** Subtle Koodo-style header strip visible while reading when top/bottom chrome is hidden. */
@Composable
fun ReadingStatusHeader(
    bookTitle: String,
    chapterTitle: String,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = themePreviewColors(theme)
    val subtleFg = fg.copy(alpha = 0.58f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg.copy(alpha = 0.90f))
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = bookTitle,
            color = subtleFg,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = chapterTitle,
            color = subtleFg,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Subtle Koodo-style footer strip visible while reading when top/bottom chrome is hidden. */
@Composable
fun ReadingStatusFooter(
    state: ReaderUiState,
    theme: ReaderTheme,
    mode: ReaderMode,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = themePreviewColors(theme)
    val subtleFg = fg.copy(alpha = 0.65f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg.copy(alpha = 0.92f)),
    ) {
        LinearProgressIndicator(
            progress = { state.overallProgress },
            color = fg.copy(alpha = 0.45f),
            trackColor = fg.copy(alpha = 0.1f),
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = state.chapterTitle,
                color = subtleFg,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state.estimatedChapterMinutesLeft > 0) {
                Text(
                    text = "~${state.estimatedChapterMinutesLeft} min",
                    color = subtleFg,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            val posText = when {
                state.format == EbookFormat.PDF -> "${state.pageIndex + 1}/${state.totalPages}"
                (mode == ReaderMode.PAGINATED || mode == ReaderMode.DOUBLE_PAGE) && state.epubSubTotal > 1 ->
                    "p.${state.epubSubPage}/${state.epubSubTotal}"
                else -> "${state.chapterIndex + 1}/${state.totalChapters}"
            }
            Text(text = posText, color = subtleFg, style = MaterialTheme.typography.labelSmall)
            Text(
                text = "${(state.overallProgress * 100f).roundToInt()} %",
                color = subtleFg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Koodo-style floating popup toolbar shown when text is selected inside an EPUB. */
@Composable
fun SelectionActionBar(
    selection: TextSelectionPayload,
    onHighlight: (HighlightColor, HighlightStyle) -> Unit,
    onNote: () -> Unit,
    onDictionary: () -> Unit,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var style by remember { mutableStateOf(HighlightStyle.BACKGROUND) }
    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HighlightColor.entries.forEach { color ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(parseColorHex(color.bgHex))
                            .border(1.5.dp, parseColorHex(color.accentHex), CircleShape)
                            .clickable { onHighlight(color, style) },
                    )
                }
                IconButton(
                    onClick = {
                        style = if (style == HighlightStyle.BACKGROUND) HighlightStyle.UNDERLINE else HighlightStyle.BACKGROUND
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.FormatUnderlined,
                        contentDescription = "Style surligné / souligné",
                        tint = if (style == HighlightStyle.UNDERLINE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer", modifier = Modifier.size(18.dp))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onNote) {
                    Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Note")
                }
                TextButton(onClick = onDictionary) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Dico")
                }
                TextButton(onClick = onCopy) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copier")
                }
                if (selection.quote.isNotBlank()) {
                    TextButton(onClick = onSpeak) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lire")
                    }
                }
            }
        }
    }
}

/** Floating Koodo-style Text-to-Speech controller bar. */
@Composable
fun TtsControlBar(
    ttsState: TtsState,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val speeds = listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = ttsState.error ?: ttsState.currentText,
                style = MaterialTheme.typography.bodySmall,
                color = if (ttsState.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${ttsState.sentenceIndex + 1} / ${ttsState.totalSentences}",
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Phrase précédente")
                    }
                    IconButton(onClick = onTogglePlay, modifier = Modifier.size(38.dp)) {
                        Icon(
                            if (ttsState.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (ttsState.playing) "Pause" else "Reprendre",
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Phrase suivante")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            val idx = speeds.indexOfFirst { it >= ttsState.speed - 0.01f }
                            val next = speeds[(idx + 1) % speeds.size]
                            onSpeedChange(next)
                        },
                    ) {
                        Text("${String.format(Locale.FRANCE, "%.2f", ttsState.speed)}×")
                    }
                    IconButton(onClick = onStop, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Stop, contentDescription = "Arrêter")
                    }
                }
            }
        }
    }
}

/** Add/edit note dialog for a highlight (new or existing). */
@Composable
fun HighlightEditDialog(
    quote: String,
    initialColor: HighlightColor,
    initialStyle: HighlightStyle,
    initialNote: String,
    isExisting: Boolean,
    onSave: (HighlightColor, HighlightStyle, String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var color by remember { mutableStateOf(initialColor) }
    var style by remember { mutableStateOf(initialStyle) }
    var note by remember { mutableStateOf(initialNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExisting) "Modifier le surlignage" else "Ajouter une note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = parseColorHex(color.bgHex).copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "« ${quote.take(220)}${if (quote.length > 220) "…" else ""} »",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HighlightColor.entries.forEach { c ->
                        val selected = c == color
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(parseColorHex(c.bgHex))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else parseColorHex(c.accentHex),
                                    shape = CircleShape,
                                )
                                .clickable { color = c },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    FilterChip(
                        selected = style == HighlightStyle.UNDERLINE,
                        onClick = {
                            style = if (style == HighlightStyle.BACKGROUND) HighlightStyle.UNDERLINE else HighlightStyle.BACKGROUND
                        },
                        label = { Text(style.label) },
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note personnelle") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(color, style, note) }) { Text("Enregistrer") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Supprimer", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        },
    )
}

/** Unified Koodo-style Navigation panel: Sommaire, Notes, Marque-pages, Recherche + reading stats banner. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderNavigationSheet(
    state: ReaderUiState,
    initialTab: Int,
    onSelectToc: (TocEntry) -> Unit,
    onSelectHighlight: (HighlightEntity) -> Unit,
    onEditHighlight: (HighlightEntity) -> Unit,
    onDeleteHighlight: (String) -> Unit,
    onExportMarkdown: () -> Unit,
    onShareMarkdown: () -> Unit,
    onAddBookmark: (String?) -> Unit,
    onJumpBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onSearchQuery: (String) -> Unit,
    onJumpSearchHit: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var colorFilter by remember { mutableStateOf<HighlightColor?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            // Compact reading stats banner (inspired by Koodo Reader stats)
            val minsRead = (state.totalReadingTimeMs / 60_000L).toInt()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (minsRead > 0) {
                    StatBadge("Temps lu", "$minsRead min")
                }
                if (state.totalWords > 0) {
                    StatBadge("Mots", "${state.totalWords}")
                }
                if (state.estimatedBookMinutesLeft > 0) {
                    StatBadge("Reste", formatDurationMinutes(state.estimatedBookMinutesLeft))
                }
                StatBadge("Notes", "${state.highlights.size}")
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Sommaire", maxLines = 1) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Notes", maxLines = 1) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Repères", maxLines = 1) })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Chercher", maxLines = 1) })
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                when (tab) {
                    0 -> {
                        if (state.toc.isEmpty()) {
                            Text("Aucune table des matières disponible.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            LazyColumn {
                                items(state.toc) { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onSelectToc(entry)
                                                onDismiss()
                                            }
                                            .padding(start = (entry.depth * 14).dp, top = 11.dp, bottom = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (entry.chapterIndex == state.chapterIndex) FontWeight.Bold else FontWeight.Normal,
                                            color = if (entry.chapterIndex == state.chapterIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        val words = state.chapterWordCounts.getOrNull(entry.chapterIndex) ?: 0
                                        if (words > 0) {
                                            Text(
                                                "~${io.github.debridread.reader.TtsTextSplitter.estimateMinutes(words)}m",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(onClick = onExportMarkdown, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export .md")
                                }
                                OutlinedButton(onClick = onShareMarkdown, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Partager")
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = colorFilter == null,
                                        onClick = { colorFilter = null },
                                        label = { Text("Toutes") },
                                    )
                                }
                                items(HighlightColor.entries) { c ->
                                    FilterChip(
                                        selected = colorFilter == c,
                                        onClick = { colorFilter = if (colorFilter == c) null else c },
                                        label = { Text(c.label) },
                                    )
                                }
                            }
                            val visible = if (colorFilter == null) state.highlights
                            else state.highlights.filter { HighlightColor.fromCode(it.color) == colorFilter }
                            if (visible.isEmpty()) {
                                Text(
                                    "Sélectionnez du texte dans un EPUB pour créer un surlignage ou une note.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(visible, key = { it.id }) { hl ->
                                        val c = HighlightColor.fromCode(hl.color)
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onSelectHighlight(hl)
                                                    onDismiss()
                                                },
                                        ) {
                                            Row(modifier = Modifier.padding(10.dp)) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(4.dp)
                                                        .height(54.dp)
                                                        .clip(RoundedCornerShape(2.dp))
                                                        .background(parseColorHex(c.accentHex)),
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(hl.chapterTitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                    Text(hl.quote, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                                    if (!hl.note.isNullOrBlank()) {
                                                        Text(
                                                            "Note : ${hl.note}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontStyle = FontStyle.Italic,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                                Column {
                                                    IconButton(onClick = { onEditHighlight(hl) }, modifier = Modifier.size(30.dp)) {
                                                        Icon(Icons.Default.EditNote, contentDescription = "Éditer", modifier = Modifier.size(18.dp))
                                                    }
                                                    IconButton(onClick = { onDeleteHighlight(hl.id) }, modifier = Modifier.size(30.dp)) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        var note by remember { mutableStateOf("") }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = note,
                                    onValueChange = { note = it },
                                    placeholder = { Text("Note optionnelle…") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Button(onClick = {
                                    onAddBookmark(note.takeIf { it.isNotBlank() })
                                    note = ""
                                }) {
                                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ajouter")
                                }
                            }
                            if (state.bookmarks.isEmpty()) {
                                Text("Aucun marque-page pour ce livre.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn {
                                    items(state.bookmarks, key = { it.id }) { bm ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onJumpBookmark(bm)
                                                    onDismiss()
                                                }
                                                .padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(bm.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                if (!bm.note.isNullOrBlank()) {
                                                    Text(bm.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = onSearchQuery,
                                placeholder = { Text("Rechercher dans le livre…") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (state.searchingInBook) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else if (state.searchHits.isEmpty() && state.searchQuery.length >= 2) {
                                Text("Aucune occurrence trouvée.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                LazyColumn {
                                    items(state.searchHits) { hit ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onJumpSearchHit(hit.chapterIndex)
                                                    onDismiss()
                                                }
                                                .padding(vertical = 10.dp),
                                        ) {
                                            Text(hit.chapterTitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            Text(hit.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBadge(label: String, value: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun formatDurationMinutes(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    else -> "${minutes / 60} h ${minutes % 60}"
}

/** Tabbed Koodo-style Appearance sheet: Thème, Police, Mise en page. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderAppearanceSheet(
    format: EbookFormat,
    settings: ReaderSettings,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Thème") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Police") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Mise en page") })
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (tab) {
                    0 -> {
                        Text("Thème de lecture", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ReaderTheme.entries.forEach { t ->
                                val (bg, fg) = themePreviewColors(t)
                                val selected = settings.theme == t
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.clickable { onUpdateSettings { it.copy(theme = t) } },
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(bg)
                                            .border(
                                                width = if (selected) 3.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                                shape = CircleShape,
                                            ),
                                    ) {
                                        Text("Aa", color = fg, fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        t.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                if (settings.brightness < 0f) "Luminosité : Système" else "Luminosité : ${(settings.brightness * 100).roundToInt()} %",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onUpdateSettings { it.copy(brightness = -1f) } }) {
                                Text("Auto")
                            }
                        }
                        Slider(
                            value = if (settings.brightness < 0f) 0.5f else settings.brightness,
                            onValueChange = { v -> onUpdateSettings { it.copy(brightness = v) } },
                            valueRange = 0.05f..1.0f,
                        )

                        if (format == EbookFormat.PDF) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Inverser les couleurs PDF en mode sombre", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.pdfInvertDark,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(pdfInvertDark = v) } },
                                )
                            }
                        }
                    }

                    1 -> {
                        if (format == EbookFormat.PDF) {
                            Text(
                                "Les réglages de police s'appliquent aux fichiers EPUB et TXT.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("Famille de police", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReaderFont.entries.forEach { f ->
                                    FilterChip(
                                        selected = settings.font == f,
                                        onClick = { onUpdateSettings { it.copy(font = f) } },
                                        label = { Text(f.label) },
                                    )
                                }
                            }

                            Text("Alignement", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextAlignMode.entries.forEach { a ->
                                    FilterChip(
                                        selected = settings.textAlign == a,
                                        onClick = { onUpdateSettings { it.copy(textAlign = a) } },
                                        label = { Text(a.label) },
                                    )
                                }
                            }

                            Text("Graisse", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(400 to "Normale", 500 to "Médium", 600 to "Grasse").forEach { (w, label) ->
                                    FilterChip(
                                        selected = settings.fontWeight == w,
                                        onClick = { onUpdateSettings { it.copy(fontWeight = w) } },
                                        label = { Text(label) },
                                    )
                                }
                            }

                            Text("Taille du texte : ${settings.fontSizeSp} sp", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = settings.fontSizeSp.toFloat(),
                                onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.roundToInt()) } },
                                valueRange = 12f..30f,
                            )

                            Text("Interligne : ${String.format(Locale.FRANCE, "%.2f", settings.lineHeight)}", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = settings.lineHeight,
                                onValueChange = { v -> onUpdateSettings { it.copy(lineHeight = v) } },
                                valueRange = 1.2f..2.2f,
                            )

                            Text("Espacement paragraphes : ${settings.paragraphSpacingPx} px", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = settings.paragraphSpacingPx.toFloat(),
                                onValueChange = { v -> onUpdateSettings { it.copy(paragraphSpacingPx = v.roundToInt()) } },
                                valueRange = 0f..28f,
                            )

                            Text("Espacement lettres : ${String.format(Locale.FRANCE, "%.1f", settings.letterSpacingPx)} px", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = settings.letterSpacingPx,
                                onValueChange = { v -> onUpdateSettings { it.copy(letterSpacingPx = v) } },
                                valueRange = -0.5f..2.5f,
                            )
                        }
                    }

                    2 -> {
                        Text("Mode de lecture", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReaderMode.entries.forEach { m ->
                                FilterChip(
                                    selected = settings.mode == m,
                                    onClick = { onUpdateSettings { it.copy(mode = m) } },
                                    label = { Text(m.label) },
                                )
                            }
                        }
                        Text("Marges horizontales : ${settings.horizontalMarginDp} dp", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = settings.horizontalMarginDp.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(horizontalMarginDp = v.roundToInt()) } },
                            valueRange = 8f..48f,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Barre d'état discrète en bas", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.showStatusFooter,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(showStatusFooter = v) } },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("En-tête discret (titre et chapitre)", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.showHeaderTitle,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(showHeaderTitle = v) } },
                            )
                        }
                        if (format != EbookFormat.PDF) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Retrait de première ligne (paragraphes)", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.textIndent,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(textIndent = v) } },
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Césure automatique des mots", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.hyphenation,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(hyphenation = v) } },
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Tourner les pages au toucher des bords", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.tapZonesEnabled,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(tapZonesEnabled = v) } },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Sens de lecture droite → gauche", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.rtlPageTurn,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(rtlPageTurn = v) } },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Touches volume pour tourner les pages", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.volumeKeysTurnPages,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(volumeKeysTurnPages = v) } },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Garder l'écran allumé pendant la lecture", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.keepScreenOn,
                                onCheckedChange = { v -> onUpdateSettings { it.copy(keepScreenOn = v) } },
                            )
                        }
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = { onUpdateSettings { ReaderSettings() } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Réinitialiser l'apparence")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DictionaryDialog(
    word: String,
    loading: Boolean,
    entry: DictionaryEntry?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(word, fontWeight = FontWeight.Bold)
                if (!entry?.partOfSpeech.isNullOrBlank()) {
                    Text(
                        entry!!.partOfSpeech!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        text = {
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Recherche dans le dictionnaire…")
                }
                entry == null -> Text("Aucune définition trouvée (hors ligne ou mot inconnu).")
                else -> Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entry.definitions.forEachIndexed { idx, def ->
                        Text("${idx + 1}. $def", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        "Source : ${if (entry.language == "fr") "Wiktionnaire" else "Free Dictionary"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fermer") }
        },
    )
}

@Composable
fun ImageLightboxDialog(
    imageBytes: ByteArray,
    onDismiss: () -> Unit,
) {
    val bitmap = remember(imageBytes) {
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 4f)
        scale = next
        offset = if (next > 1f) offset + panChange else Offset.Zero
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { if (scale <= 1.05f) onDismiss() },
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.4f
                            }
                        },
                    )
                }
                .transformable(state = transformState),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Illustration",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
            }
        }
    }
}
