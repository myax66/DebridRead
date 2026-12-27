package io.github.debridread.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.debridread.domain.EbookFilePart
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.OpeningProgress
import io.github.debridread.domain.OpeningStage
import java.io.File

@Composable
fun BookCover(
    localCoverPath: String?,
    coverUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val model: Any? = remember(localCoverPath, coverUrl) {
        when {
            !localCoverPath.isNullOrBlank() && File(localCoverPath).exists() -> File(localCoverPath)
            !coverUrl.isNullOrBlank() -> coverUrl
            else -> null
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = "Couverture de $title",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(8.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = title.take(36),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun FormatBadge(format: EbookFormat, modifier: Modifier = Modifier) {
    val bg = when (format) {
        EbookFormat.EPUB -> MaterialTheme.colorScheme.primaryContainer
        EbookFormat.PDF -> Color(0xFFFFE4DE)
        EbookFormat.TXT -> Color(0xFFDFEFEA)
        EbookFormat.OTHER -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when (format) {
        EbookFormat.EPUB -> MaterialTheme.colorScheme.onPrimaryContainer
        EbookFormat.PDF -> Color(0xFF8B2E1E)
        EbookFormat.TXT -> Color(0xFF1A5A4A)
        EbookFormat.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            text = format.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun CachedBadge(label: String = "En cache", modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xFFD7F2DF),
        contentColor = Color(0xFF14532D),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(12.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun OpeningProgressCard(
    progress: OpeningProgress?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = progress?.stage?.label ?: "Préparation…",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Annuler")
                }
            }
            if (progress?.stage == OpeningStage.Downloading && progress.bytesTotal != null && progress.bytesTotal > 0L) {
                val frac = (progress.bytesDownloaded.toFloat() / progress.bytesTotal).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                Text(
                    "${FormatUtils.fileSizeLabel(progress.bytesDownloaded)} / ${FormatUtils.fileSizeLabel(progress.bytesTotal)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (progress?.total != null && progress.total > 0) {
                val frac = (progress.completed.toFloat() / progress.total).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                Text(
                    "${progress.completed} / ${progress.total}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePickerSheet(
    title: String,
    files: List<EbookFilePart>,
    onConfirm: (List<EbookFilePart>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedIds = remember(files) {
        mutableStateListOf<String>().apply {
            files.firstOrNull()?.id?.let { add(it) }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Ce torrent contient ${files.size} fichiers. Sélectionnez ceux à ajouter à votre bibliothèque.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier.height((files.size * 68).coerceAtMost(340).dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(files, key = { it.id }) { part ->
                    val checked = part.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (checked) selectedIds.remove(part.id) else selectedIds.add(part.id)
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it && !checked) selectedIds.add(part.id)
                                else if (!it) selectedIds.remove(part.id)
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = part.filename,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FormatBadge(part.format)
                                if (part.sizeBytes != null) {
                                    Text(
                                        FormatUtils.fileSizeLabel(part.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (part.isArchive) {
                                    Text("ZIP", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    onClick = {
                        if (selectedIds.size == files.size) selectedIds.clear()
                        else {
                            selectedIds.clear()
                            selectedIds.addAll(files.map { it.id })
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (selectedIds.size == files.size) "Tout désélectionner" else "Tout sélectionner")
                }
                Button(
                    onClick = { onConfirm(files.filter { it.id in selectedIds }) },
                    enabled = selectedIds.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Télécharger (${selectedIds.size})")
                }
            }
        }
    }
}
