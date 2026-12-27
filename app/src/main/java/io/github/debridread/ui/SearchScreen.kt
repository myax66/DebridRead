package io.github.debridread.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.debridread.domain.BookRecommendation
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.RecommendationFeed
import io.github.debridread.domain.SearchItem
import io.github.debridread.domain.SearchSourceProgress
import io.github.debridread.domain.SearchSourceState
import io.github.debridread.domain.SourceType
import io.github.debridread.network.StandaloneConfig

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    model: SearchViewModel,
    config: StandaloneConfig,
    onBookReady: (String) -> Unit,
    onGoToSettings: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    fun triggerSearch() {
        keyboard?.hide()
        model.runSearch()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            "Recherche",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )

        OutlinedTextField(
            value = state.query,
            onValueChange = model::setQuery,
            placeholder = { Text("Titre, auteur (ex. Victor Hugo, Dune…)") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { model.setQuery("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Effacer")
                        }
                        IconButton(onClick = ::triggerSearch) {
                            Icon(Icons.Default.Search, contentDescription = "Rechercher")
                        }
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        )

        // Filter row: Language, Format, Cached only
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = state.languageFilter == "",
                    onClick = { model.setLanguageFilter("") },
                    label = { Text("Toutes") },
                )
            }
            item {
                FilterChip(
                    selected = state.languageFilter == "fr",
                    onClick = { model.setLanguageFilter("fr") },
                    label = { Text("FR") },
                )
            }
            item {
                FilterChip(
                    selected = state.languageFilter == "en",
                    onClick = { model.setLanguageFilter("en") },
                    label = { Text("EN") },
                )
            }
            item {
                FilterChip(
                    selected = state.formatFilter == EbookFormat.EPUB,
                    onClick = { model.setFormatFilter(if (state.formatFilter == EbookFormat.EPUB) null else EbookFormat.EPUB) },
                    label = { Text("EPUB") },
                )
            }
            item {
                FilterChip(
                    selected = state.formatFilter == EbookFormat.PDF,
                    onClick = { model.setFormatFilter(if (state.formatFilter == EbookFormat.PDF) null else EbookFormat.PDF) },
                    label = { Text("PDF") },
                )
            }
            item {
                FilterChip(
                    selected = state.formatFilter == EbookFormat.TXT,
                    onClick = { model.setFormatFilter(if (state.formatFilter == EbookFormat.TXT) null else EbookFormat.TXT) },
                    label = { Text("TXT") },
                )
            }
            item {
                FilterChip(
                    selected = state.cachedOnly,
                    onClick = { model.setCachedOnly(!state.cachedOnly) },
                    label = { Text("En cache") },
                )
            }
        }

        // Helpful banner if no AllDebrid / Torznab indexers are configured
        if (!config.hasAllDebrid || !config.hasTorrentSources) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (!config.hasTorrentSources) "Project Gutenberg actif" else "AllDebrid non configuré",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Ajoutez votre clé AllDebrid et vos sources (C411, YggReborn, V3X, Torznab, Jackett ou Prowlarr) dans Réglages.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = onGoToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Réglages")
                    }
                }
            }
        }

        // Live per-source progress chips
        if (state.sources.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(state.sources, key = { idx, src -> "$idx:${src.name}" }) { _, src ->
                    SourceProgressPill(src)
                }
            }
        }

        if (state.actionError != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.actionError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = model::clearActionFeedback) { Text("OK") }
                }
            }
        } else if (state.actionMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.actionMessage!!, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = model::clearActionFeedback) { Text("OK") }
                }
            }
        }

        if (state.searching && state.results.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text("Recherche en cours sur vos sources…", style = MaterialTheme.typography.bodyMedium)
            }
        } else if (state.hasSearched && !state.searching && state.results.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Aucun résultat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Essayez un autre mot-clé, retirez un filtre ou vérifiez vos sources dans Réglages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (!state.hasSearched && state.query.isBlank()) {
            RecommendationsSection(
                feed = state.recommendations,
                loading = state.loadingRecommendations,
                onRefresh = { model.loadRecommendations(forceRefresh = true) },
                onSearchRecommendation = { query ->
                    keyboard?.hide()
                    model.searchFor(query)
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.warnings.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.warnings.take(3).forEach { w ->
                                Text(
                                    "⚠ $w",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
                itemsIndexed(state.results, key = { idx, item -> "${item.id}#$idx" }) { _, item ->
                    val isActive = state.activeItemId == item.id
                    SearchResultCard(
                        item = item,
                        isActive = isActive,
                        busyAny = state.activeItemId != null,
                        progress = if (isActive) state.openingProgress else null,
                        onOpen = { model.openOrDownload(item, onBookReady) },
                        onCancel = model::cancelOpen,
                    )
                }
            }
        }
    }

    if (state.pendingItem != null && state.pendingFiles.isNotEmpty()) {
        FilePickerSheet(
            title = state.pendingItem!!.title,
            files = state.pendingFiles,
            onConfirm = { chosen ->
                model.downloadSelectedFiles(state.pendingItem!!, chosen, onBookReady)
            },
            onDismiss = model::dismissFilePicker,
        )
    }
}

@Composable
private fun SourceProgressPill(src: SearchSourceProgress) {
    val bg = when (src.state) {
        SearchSourceState.Pending -> MaterialTheme.colorScheme.surfaceContainerHigh
        SearchSourceState.Complete -> Color(0xFFD7F2DF)
        SearchSourceState.Warning -> Color(0xFFFFF0C7)
        SearchSourceState.Failed -> MaterialTheme.colorScheme.errorContainer
    }
    val fg = when (src.state) {
        SearchSourceState.Pending -> MaterialTheme.colorScheme.onSurfaceVariant
        SearchSourceState.Complete -> Color(0xFF14532D)
        SearchSourceState.Warning -> Color(0xFF7A4F01)
        SearchSourceState.Failed -> MaterialTheme.colorScheme.onErrorContainer
    }
    val text = when (src.state) {
        SearchSourceState.Pending -> "${src.name}…"
        SearchSourceState.Complete -> "${src.name}: ${src.count}"
        SearchSourceState.Warning -> "${src.name} (!)"
        SearchSourceState.Failed -> "${src.name}: échec"
    }
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(999.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResultCard(
    item: SearchItem,
    isActive: Boolean,
    busyAny: Boolean,
    progress: io.github.debridread.domain.OpeningProgress?,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                BookCover(
                    localCoverPath = null,
                    coverUrl = item.coverUrl,
                    title = item.title,
                    modifier = Modifier.size(width = 62.dp, height = 90.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!item.author.isNullOrBlank()) {
                        Text(
                            item.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FormatBadge(item.format)
                        if (item.cached && item.sourceType == SourceType.ALLDEBRID) {
                            CachedBadge("En cache")
                        } else if (item.sourceType == SourceType.GUTENDEX) {
                            CachedBadge("Direct")
                        }
                        if (!item.language.isNullOrBlank()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(6.dp)) {
                                Text(item.language.uppercase(), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        if (!item.sizeText.isNullOrBlank()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(6.dp)) {
                                Text(item.sizeText, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                    Text(
                        buildString {
                            append(item.sourceName)
                            if (item.seeders > 0) append(" · ${item.seeders} seeds")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isActive) {
                OpeningProgressCard(progress = progress, onCancel = onCancel)
            } else {
                Button(
                    onClick = onOpen,
                    enabled = !busyAny,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (item.sourceType == SourceType.GUTENDEX) "Télécharger et lire" else "Récupérer via AllDebrid")
                }
            }
        }
    }
}

@Composable
private fun RecommendationsSection(
    feed: RecommendationFeed,
    loading: Boolean,
    onRefresh: () -> Unit,
    onSearchRecommendation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (feed.isPersonalized) "Recommandé pour vous" else "Découvertes classiques",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val basis = (feed.topAuthors.take(2) + feed.topGenres.take(2)).joinToString(" · ")
                    if (basis.isNotBlank()) {
                        Text(
                            "Basé sur : $basis",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onRefresh, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualiser les recommandations")
                    }
                }
            }
        }

        val quickChips = (feed.topAuthors.take(3) + feed.topGenres.take(3)).distinct()
        if (quickChips.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickChips) { term ->
                        AssistChip(
                            onClick = { onSearchRecommendation(term) },
                            label = { Text(term) },
                        )
                    }
                }
            }
        }

        if (loading && feed.items.isEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Analyse de vos lectures…", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (feed.items.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Explorez des classiques ou recherchez un titre",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRefresh) {
                        Text("Charger des suggestions")
                    }
                }
            }
        } else {
            itemsIndexed(feed.items, key = { idx, rec -> "rec:${rec.title}#$idx" }) { _, rec ->
                RecommendationCard(
                    rec = rec,
                    onSearch = { onSearchRecommendation(rec.searchQuery) },
                )
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    rec: BookRecommendation,
    onSearch: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            BookCover(
                localCoverPath = null,
                coverUrl = rec.coverUrl,
                title = rec.title,
                modifier = Modifier.size(width = 64.dp, height = 94.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        rec.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    rec.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(rec.author, rec.year?.toString()).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onSearch,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rechercher", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
