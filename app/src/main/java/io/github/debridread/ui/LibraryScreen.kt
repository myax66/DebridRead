package io.github.debridread.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.debridread.data.AppPreferences
import io.github.debridread.data.BookWithProgress
import io.github.debridread.domain.BookRecommendation
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.LibraryLayout
import io.github.debridread.domain.LibrarySort
import io.github.debridread.domain.ShelfStatus
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    model: LibraryViewModel,
    prefs: AppPreferences,
    onLayoutChange: (LibraryLayout) -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onOpenBook: (String) -> Unit,
    onBookDeleted: (String) -> Unit = {},
    onGoToSearch: (String?) -> Unit,
    onGoToSettings: () -> Unit,
) {
    val allBooks by model.books.collectAsStateWithLifecycle()
    val recommendations by model.recommendations.collectAsStateWithLifecycle()
    val magnetState by model.magnetState.collectAsStateWithLifecycle()

    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMagnetDialog by remember { mutableStateOf(false) }
    var selectedBook by remember { mutableStateOf<BookWithProgress?>(null) }
    var bookToDelete by remember { mutableStateOf<BookWithProgress?>(null) }

    val duplicateCount = remember(allBooks) {
        io.github.debridread.data.LibraryRepository.findDuplicateBookIds(
            books = allBooks.map { it.book },
            progressByBook = allBooks.mapNotNull { it.progress }.associateBy { it.bookId },
        ).size
    }

    val localFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importLocalFile(uri) { /* keep in library */ }
    }
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.addTorrentUri(uri) { id -> onOpenBook(id) }
    }

    val heroBook = remember(allBooks) {
        allBooks.firstOrNull { !it.book.localFilePath.isNullOrBlank() && it.book.lastOpenedAt != null }
            ?: allBooks.firstOrNull { !it.book.localFilePath.isNullOrBlank() }
    }

    val filteredBooks = remember(allBooks, filter, searchQuery, prefs.librarySort) {
        val q = searchQuery.trim().lowercase()
        val base = allBooks.filter { item ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.READING -> item.book.shelfStatus == ShelfStatus.READING.name
                LibraryFilter.DOWNLOADED -> !item.book.localFilePath.isNullOrBlank()
                LibraryFilter.FINISHED -> item.book.shelfStatus == ShelfStatus.FINISHED.name
                LibraryFilter.FAVORITES -> item.book.isFavorite
            }
            val matchesQuery = q.isEmpty() ||
                item.book.title.lowercase().contains(q) ||
                item.book.author?.lowercase()?.contains(q) == true
            matchesFilter && matchesQuery
        }
        when (prefs.librarySort) {
            LibrarySort.RECENT -> base.sortedByDescending { it.book.lastOpenedAt ?: it.book.addedAt }
            LibrarySort.TITLE -> base.sortedBy { it.book.title.lowercase() }
            LibrarySort.AUTHOR -> base.sortedBy { it.book.author?.lowercase().orEmpty() }
            LibrarySort.RATING -> base.sortedByDescending { it.book.rating }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Bibliothèque",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showMagnetDialog = true }) {
                Icon(Icons.Default.AddLink, contentDescription = "Ajouter magnet ou .torrent")
            }
            IconButton(
                onClick = {
                    localFilePicker.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "*/*"))
                },
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = "Importer un livre local")
            }
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Trier")
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    LibrarySort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sort.label) },
                            onClick = {
                                onSortChange(sort)
                                showSortMenu = false
                            },
                        )
                    }
                }
            }
            IconButton(
                onClick = {
                    onLayoutChange(if (prefs.libraryLayout == LibraryLayout.GRID) LibraryLayout.LIST else LibraryLayout.GRID)
                },
            ) {
                Icon(
                    if (prefs.libraryLayout == LibraryLayout.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                    contentDescription = "Changer la vue",
                )
            }
        }

        if (magnetState.busy) {
            OpeningProgressCard(
                progress = magnetState.progress,
                onCancel = model::cancelActiveJob,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        } else if (magnetState.error != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        magnetState.error!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = model::clearMagnetState) { Text("OK") }
                }
            }
        } else if (magnetState.message != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        magnetState.message!!,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = model::clearMagnetState) { Text("OK") }
                }
            }
        }

        if (duplicateCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "$duplicateCount doublon(s) détecté(s).",
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            model.removeDuplicateBooks { removedIds ->
                                removedIds.forEach(onBookDeleted)
                            }
                        },
                    ) {
                        Text("Supprimer les doublons ($duplicateCount)")
                    }
                }
            }
        }

        if (allBooks.isEmpty()) {
            EmptyLibraryState(
                onImport = {
                    localFilePicker.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "*/*"))
                },
                onSearch = { onGoToSearch(null) },
                onSettings = onGoToSettings,
            )
        } else {
            // Search inside library
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filtrer par titre ou auteur…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            )

            // Filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(LibraryFilter.entries) { entry ->
                    FilterChip(
                        selected = filter == entry,
                        onClick = { filter = entry },
                        label = { Text(entry.label) },
                    )
                }
            }

            if (prefs.libraryLayout == LibraryLayout.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (heroBook != null && filter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            HeroContinueCard(
                                item = heroBook,
                                onRead = { onOpenBook(heroBook.book.id) },
                                onDetails = { selectedBook = heroBook },
                            )
                        }
                    }
                    if (recommendations.items.isNotEmpty() && filter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LibraryRecommendationsCarousel(
                                items = recommendations.items,
                                onSelect = { rec -> onGoToSearch(rec.searchQuery) },
                            )
                        }
                    }
                    items(filteredBooks, key = { it.book.id }) { item ->
                        BookGridCard(
                            item = item,
                            onClick = {
                                if (!item.book.localFilePath.isNullOrBlank()) onOpenBook(item.book.id)
                                else selectedBook = item
                            },
                            onRead = { onOpenBook(item.book.id) },
                            onDetails = { selectedBook = item },
                            onToggleFavorite = { model.updateFavorite(item.book.id, !item.book.isFavorite) },
                            onDelete = { bookToDelete = item },
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (heroBook != null && filter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        item {
                            HeroContinueCard(
                                item = heroBook,
                                onRead = { onOpenBook(heroBook.book.id) },
                                onDetails = { selectedBook = heroBook },
                            )
                        }
                    }
                    if (recommendations.items.isNotEmpty() && filter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        item {
                            LibraryRecommendationsCarousel(
                                items = recommendations.items,
                                onSelect = { rec -> onGoToSearch(rec.searchQuery) },
                            )
                        }
                    }
                    items(filteredBooks, key = { it.book.id }) { item ->
                        BookListCard(
                            item = item,
                            onClick = {
                                if (!item.book.localFilePath.isNullOrBlank()) onOpenBook(item.book.id)
                                else selectedBook = item
                            },
                            onRead = { onOpenBook(item.book.id) },
                            onDetails = { selectedBook = item },
                            onToggleFavorite = { model.updateFavorite(item.book.id, !item.book.isFavorite) },
                            onDelete = { bookToDelete = item },
                        )
                    }
                }
            }
        }
    }

    if (showMagnetDialog) {
        AddMagnetDialog(
            onDismiss = { showMagnetDialog = false },
            onSubmitMagnet = { magnet ->
                showMagnetDialog = false
                model.addMagnet(magnet) { id -> onOpenBook(id) }
            },
            onPickTorrent = {
                showMagnetDialog = false
                torrentPicker.launch(arrayOf("application/x-bittorrent", "*/*"))
            },
        )
    }

    if (magnetState.pendingFiles.isNotEmpty()) {
        FilePickerSheet(
            title = "Choisir les ebooks",
            files = magnetState.pendingFiles,
            onConfirm = { chosen ->
                model.downloadSelectedParts(chosen, magnetState.pendingLabel) { id -> onOpenBook(id) }
            },
            onDismiss = model::clearMagnetState,
        )
    }

    bookToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { bookToDelete = null },
            title = { Text("Supprimer ce livre ?") },
            text = {
                Text("« ${target.book.title} » sera retiré de votre bibliothèque et son fichier local sera supprimé.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        model.deleteBook(target.book.id, false)
                        onBookDeleted(target.book.id)
                        bookToDelete = null
                    },
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { bookToDelete = null }) { Text("Annuler") }
            },
        )
    }

    selectedBook?.let { current ->
        val fresh = allBooks.firstOrNull { it.book.id == current.book.id } ?: current
        BookDetailsSheet(
            item = fresh,
            onDismiss = { selectedBook = null },
            onRead = { onOpenBook(fresh.book.id) },
            onRating = { model.updateRating(fresh.book.id, it) },
            onFavorite = { model.updateFavorite(fresh.book.id, it) },
            onShelfChange = { model.updateShelfStatus(fresh.book.id, it) },
            onDelete = { fileOnly ->
                model.deleteBook(fresh.book.id, fileOnly)
                if (!fileOnly) onBookDeleted(fresh.book.id)
            },
            onSearchSimilar = { query -> onGoToSearch(query) },
        )
    }
}

@Composable
private fun HeroContinueCard(
    item: BookWithProgress,
    onRead: () -> Unit,
    onDetails: () -> Unit,
) {
    val pct = ((item.progress?.overallProgress ?: 0f) * 100f).roundToInt()
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                localCoverPath = item.book.localCoverPath,
                coverUrl = item.book.coverUrl,
                title = item.book.title,
                modifier = Modifier.size(width = 86.dp, height = 124.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Continuer la lecture",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    item.book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!item.book.author.isNullOrBlank()) {
                    Text(
                        item.book.author,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LinearProgressIndicator(
                    progress = { (item.progress?.overallProgress ?: 0f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("$pct % lu", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onRead, modifier = Modifier.weight(1f)) {
                        Text(if (pct > 0) "Reprendre" else "Lire")
                    }
                    IconButton(onClick = onDetails) {
                        Icon(Icons.Default.Info, contentDescription = "Détails")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    item: BookWithProgress,
    onClick: () -> Unit,
    onRead: () -> Unit,
    onDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val book = item.book
    val pct = ((item.progress?.overallProgress ?: 0f) * 100f).roundToInt()
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menuExpanded = true },
            ),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                BookCover(
                    localCoverPath = book.localCoverPath,
                    coverUrl = book.coverUrl,
                    title = book.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.72f),
                )
                if (book.isFavorite) {
                    Icon(
                        Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFD93850),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(18.dp),
                    )
                }
            }
            Text(
                book.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!book.author.isNullOrBlank()) {
                Text(
                    book.author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FormatBadge(EbookFormat.fromCode(book.format))
                if (pct > 0) {
                    Text("$pct %", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                if (book.rating > 0) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFD4931E), modifier = Modifier.size(13.dp))
                    Text("${book.rating}", style = MaterialTheme.typography.labelSmall)
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options", modifier = Modifier.size(18.dp))
                    }
                    BookActionsMenu(
                        expanded = menuExpanded,
                        hasLocalFile = !book.localFilePath.isNullOrBlank(),
                        isStarted = pct > 0,
                        isFavorite = book.isFavorite,
                        onDismiss = { menuExpanded = false },
                        onRead = onRead,
                        onDetails = onDetails,
                        onToggleFavorite = onToggleFavorite,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListCard(
    item: BookWithProgress,
    onClick: () -> Unit,
    onRead: () -> Unit,
    onDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val book = item.book
    val pct = ((item.progress?.overallProgress ?: 0f) * 100f).roundToInt()
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menuExpanded = true },
            ),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                localCoverPath = book.localCoverPath,
                coverUrl = book.coverUrl,
                title = book.title,
                modifier = Modifier.size(width = 56.dp, height = 82.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!book.author.isNullOrBlank()) {
                    Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FormatBadge(EbookFormat.fromCode(book.format))
                    if (pct > 0) Text("$pct % lu", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    if (book.isFavorite) Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFD93850), modifier = Modifier.size(14.dp))
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Options")
                }
                BookActionsMenu(
                    expanded = menuExpanded,
                    hasLocalFile = !book.localFilePath.isNullOrBlank(),
                    isStarted = pct > 0,
                    isFavorite = book.isFavorite,
                    onDismiss = { menuExpanded = false },
                    onRead = onRead,
                    onDetails = onDetails,
                    onToggleFavorite = onToggleFavorite,
                    onDelete = onDelete,
                )
            }
        }
    }
}

@Composable
private fun BookActionsMenu(
    expanded: Boolean,
    hasLocalFile: Boolean,
    isStarted: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onRead: () -> Unit,
    onDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (hasLocalFile) {
            DropdownMenuItem(
                text = { Text(if (isStarted) "Reprendre" else "Lire") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onRead()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("Détails") },
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
            onClick = {
                onDismiss()
                onDetails()
            },
        )
        DropdownMenuItem(
            text = { Text(if (isFavorite) "Retirer des favoris" else "Ajouter aux favoris") },
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = null,
                    tint = if (isFavorite) Color(0xFFD93850) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = {
                onDismiss()
                onToggleFavorite()
            },
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Supprimer", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}

@Composable
private fun EmptyLibraryState(
    onImport: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Votre bibliothèque est vide",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Recherchez des ebooks sur Project Gutenberg ou vos indexeurs Torznab, ou importez vos fichiers EPUB, PDF et TXT.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSearch, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Rechercher un livre")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Importer un fichier local")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSettings) {
            Text("Configurer AllDebrid et mes sources")
        }
    }
}

@Composable
private fun AddMagnetDialog(
    onDismiss: () -> Unit,
    onSubmitMagnet: (String) -> Unit,
    onPickTorrent: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter un magnet ou .torrent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Le torrent sera envoyé à votre compte AllDebrid pour récupérer les fichiers EPUB, PDF ou TXT.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Lien magnet:? ou hash SHA-1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = onPickTorrent, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choisir un fichier .torrent local")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSubmitMagnet(input) }, enabled = input.isNotBlank()) {
                Text("Envoyer à AllDebrid")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun LibraryRecommendationsCarousel(
    items: List<BookRecommendation>,
    onSelect: (BookRecommendation) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                "Pour vous",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items) { rec ->
                Column(
                    modifier = Modifier
                        .width(104.dp)
                        .clickable { onSelect(rec) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BookCover(
                        localCoverPath = null,
                        coverUrl = rec.coverUrl,
                        title = rec.title,
                        modifier = Modifier.size(width = 104.dp, height = 148.dp),
                    )
                    Text(
                        rec.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        rec.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
