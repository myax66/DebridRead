package io.github.debridread.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.debridread.DebridReadApplication
import io.github.debridread.data.AppPreferences
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

enum class MainTab(val label: String, val icon: ImageVector) {
    LIBRARY("Bibliothèque", Icons.AutoMirrored.Filled.LibraryBooks),
    SEARCH("Recherche", Icons.Default.Search),
    READER("Lecture", Icons.AutoMirrored.Filled.MenuBook),
    SETTINGS("Réglages", Icons.Default.Tune),
}

@Composable
fun DebridReadApp(
    incomingUri: String? = null,
    onIncomingUriConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as DebridReadApplication
    val prefs by app.preferences.preferences.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val config by app.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val libraryModel: LibraryViewModel = viewModel()
    val searchModel: SearchViewModel = viewModel()
    val readerModel: ReaderViewModel = viewModel()
    val settingsModel: SettingsViewModel = viewModel()

    val readerState by readerModel.state.collectAsStateWithLifecycle()
    val notice by libraryModel.notice.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by rememberSaveable { mutableStateOf(MainTab.LIBRARY) }

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice!!)
            libraryModel.clearNotice()
        }
    }

    LaunchedEffect(incomingUri) {
        if (!incomingUri.isNullOrBlank()) {
            val uri = android.net.Uri.parse(incomingUri)
            onIncomingUriConsumed()
            libraryModel.importLocalFile(uri) { bookId ->
                readerModel.openBook(bookId)
                activeTab = MainTab.READER
            }
        }
    }

    BackHandler(enabled = activeTab != MainTab.LIBRARY) {
        activeTab = MainTab.LIBRARY
    }

    DebridReadTheme(
        accent = prefs.accent,
        themeMode = prefs.themeMode,
        dynamicColor = prefs.dynamicColor,
    ) {
        val hideChromeInReader = activeTab == MainTab.READER && readerState.isActive && !readerState.showChrome
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!hideChromeInReader) {
                    Column {
                        if (activeTab != MainTab.READER && readerState.book != null) {
                            MiniReaderBar(
                                title = readerState.book!!.title,
                                chapterTitle = readerState.chapterTitle,
                                progress = readerState.overallProgress,
                                coverPath = readerState.book!!.localCoverPath,
                                coverUrl = readerState.book!!.coverUrl,
                                onClick = { activeTab = MainTab.READER },
                            )
                        }
                        NavigationBar {
                            MainTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = activeTab == tab,
                                    onClick = { activeTab = tab },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                }
            },
        ) { insets ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(insets),
            ) {
                when (activeTab) {
                    MainTab.LIBRARY -> LibraryScreen(
                        model = libraryModel,
                        prefs = prefs,
                        onLayoutChange = { l -> scope.launch { app.preferences.setLibraryLayout(l) } },
                        onSortChange = { s -> scope.launch { app.preferences.setLibrarySort(s) } },
                        onOpenBook = { bookId ->
                            readerModel.openBook(bookId)
                            activeTab = MainTab.READER
                        },
                        onBookDeleted = { bookId ->
                            readerModel.closeBookIfMatches(bookId)
                        },
                        onGoToSearch = { q ->
                            if (!q.isNullOrBlank()) searchModel.searchFor(q)
                            activeTab = MainTab.SEARCH
                        },
                        onGoToSettings = { activeTab = MainTab.SETTINGS },
                    )

                    MainTab.SEARCH -> SearchScreen(
                        model = searchModel,
                        config = config,
                        onBookReady = { bookId ->
                            readerModel.openBook(bookId)
                            activeTab = MainTab.READER
                        },
                        onGoToSettings = { activeTab = MainTab.SETTINGS },
                    )

                    MainTab.READER -> ReaderScreen(
                        model = readerModel,
                        settings = prefs.reader,
                        onUpdateSettings = { transform -> scope.launch { app.preferences.updateReader(transform) } },
                        onBackToLibrary = { activeTab = MainTab.LIBRARY },
                    )

                    MainTab.SETTINGS -> SettingsScreen(
                        model = settingsModel,
                        prefs = prefs,
                        onAccentChange = { a -> scope.launch { app.preferences.setAccent(a) } },
                        onThemeModeChange = { m -> scope.launch { app.preferences.setThemeMode(m) } },
                        onDynamicColorChange = { d -> scope.launch { app.preferences.setDynamicColor(d) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniReaderBar(
    title: String,
    chapterTitle: String,
    progress: Float,
    coverPath: String?,
    coverUrl: String?,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column {
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BookCover(coverPath, coverUrl, title, Modifier.size(width = 32.dp, height = 44.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(chapterTitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "${(progress * 100f).roundToInt()} %",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
