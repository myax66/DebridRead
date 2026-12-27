package io.github.debridread.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.debridread.DebridReadApplication
import io.github.debridread.data.BookWithProgress
import io.github.debridread.domain.BookDetails
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.ShelfStatus
import io.github.debridread.domain.SimilarBook
import io.github.debridread.reader.ExternalReaderLauncher
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookDetailsSheet(
    item: BookWithProgress,
    onDismiss: () -> Unit,
    onRead: () -> Unit,
    onRating: (Int) -> Unit,
    onFavorite: (Boolean) -> Unit,
    onShelfChange: (ShelfStatus) -> Unit,
    onDelete: (deleteFileOnly: Boolean) -> Unit,
    onSearchSimilar: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as DebridReadApplication
    val book = item.book
    val format = EbookFormat.fromCode(book.format)

    var details by remember(book.id) { mutableStateOf<BookDetails?>(null) }
    var similar by remember(book.id) { mutableStateOf<List<SimilarBook>>(emptyList()) }
    var loadingMeta by remember(book.id) { mutableStateOf(true) }

    LaunchedEffect(book.id) {
        loadingMeta = true
        try {
            val loaded = app.catalog.details(book.title, book.author, book.language)
            details = loaded
            app.library.enrichBookMetadata(
                bookId = book.id,
                description = loaded.description,
                genre = loaded.genre,
                year = loaded.publicationYear,
                coverUrl = loaded.coverUrl,
            )
            similar = app.catalog.similar(book.title, book.author, loaded.genre, book.language)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Keep offline details silently
        } finally {
            loadingMeta = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                BookCover(
                    localCoverPath = book.localCoverPath,
                    coverUrl = details?.coverUrl ?: book.coverUrl,
                    title = book.title,
                    modifier = Modifier.size(width = 96.dp, height = 140.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (!book.author.isNullOrBlank()) {
                        Text(book.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FormatBadge(format)
                        val year = details?.publicationYear ?: book.publicationYear
                        if (year != null) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(6.dp)) {
                                Text(year.toString(), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        if (book.fileSizeBytes > 0L) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(6.dp)) {
                                Text(FormatUtils.fileSizeLabel(book.fileSizeBytes), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                    val genre = details?.genre ?: book.genre
                    if (!genre.isNullOrBlank()) {
                        Text(genre, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        "Source : ${book.sourceName.ifBlank { "Locale" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    IconButton(onClick = { onFavorite(!book.isFavorite) }) {
                        Icon(
                            if (book.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favori",
                            tint = if (book.isFavorite) Color(0xFFD93850) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        onDelete(false)
                        onDismiss()
                    }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Supprimer le livre",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // Primary actions
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        onDismiss()
                        onRead()
                    },
                    enabled = !book.localFilePath.isNullOrBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if ((item.progress?.overallProgress ?: 0f) > 0.01f) "Reprendre" else "Lire")
                }
                if (!book.localFilePath.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            ExternalReaderLauncher.openWithExternalReader(context, book.localFilePath, format)
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ouvrir avec")
                    }
                }
            }

            // Star rating
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Note :", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 6.dp))
                (1..5).forEach { star ->
                    IconButton(onClick = { onRating(if (book.rating == star) 0 else star) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (star <= book.rating) Icons.Default.Star else Icons.Default.StarOutline,
                            contentDescription = "$star étoile(s)",
                            tint = if (star <= book.rating) Color(0xFFD4931E) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Shelf status
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShelfStatus.entries.forEach { st ->
                    FilterChip(
                        selected = book.shelfStatus == st.name,
                        onClick = { onShelfChange(st) },
                        label = { Text(st.label) },
                    )
                }
            }

            // Description
            val desc = details?.description ?: book.description
            if (loadingMeta && desc.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Chargement du résumé…", style = MaterialTheme.typography.bodySmall)
                }
            } else if (!desc.isNullOrBlank()) {
                Text("Résumé", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(desc.take(2500), style = MaterialTheme.typography.bodyMedium)
            }

            // Similar books carousel
            if (similar.isNotEmpty()) {
                HorizontalDivider()
                Text("Livres similaires", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(similar) { rec ->
                        Column(
                            modifier = Modifier
                                .width(92.dp)
                                .clickable {
                                    onDismiss()
                                    onSearchSimilar(rec.title)
                                },
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BookCover(null, rec.coverUrl, rec.title, Modifier.size(width = 92.dp, height = 130.dp))
                            Text(rec.title, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (!rec.author.isNullOrBlank()) {
                                Text(
                                    rec.author,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (!book.localFilePath.isNullOrBlank()) {
                    TextButton(onClick = {
                        onDelete(true)
                        onDismiss()
                    }) {
                        Text("Supprimer le fichier local")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                TextButton(onClick = {
                    onDelete(false)
                    onDismiss()
                }) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    Text("Retirer", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
