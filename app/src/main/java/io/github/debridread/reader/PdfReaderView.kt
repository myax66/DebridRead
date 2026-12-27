package io.github.debridread.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.debridread.domain.ReaderMode
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.domain.ReaderTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val invertMatrix = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

private val sepiaMatrix = ColorMatrix(
    floatArrayOf(
        0.95f, 0.05f, 0f, 0f, 0f,
        0f, 0.90f, 0.03f, 0f, 0f,
        0f, 0f, 0.78f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

@Composable
fun PdfReaderView(
    document: PdfBookDocument,
    initialPage: Int,
    settings: ReaderSettings,
    modifier: Modifier = Modifier,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit = {},
    onPageChanged: (Int) -> Unit,
) {
    val bgColor = when (settings.theme) {
        ReaderTheme.LIGHT -> Color(0xFFEEEEEE)
        ReaderTheme.PAPER -> Color(0xFFEDEAE4)
        ReaderTheme.SEPIA -> Color(0xFFE6DCC5)
        ReaderTheme.SAGE -> Color(0xFFD8E4D5)
        ReaderTheme.DARK -> Color(0xFF141418)
        ReaderTheme.AMOLED -> Color(0xFF000000)
    }
    val colorFilter = remember(settings.theme, settings.pdfInvertDark) {
        when {
            (settings.theme == ReaderTheme.DARK || settings.theme == ReaderTheme.AMOLED) && settings.pdfInvertDark ->
                ColorFilter.colorMatrix(invertMatrix)
            settings.theme == ReaderTheme.SEPIA -> ColorFilter.colorMatrix(sepiaMatrix)
            else -> null
        }
    }

    val screenWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.roundToPx().coerceIn(720, 1600)
    }

    val scope = rememberCoroutineScope()
    val pageCount = document.pageCount.coerceAtLeast(1)
    val clampedInitial = initialPage.coerceIn(0, pageCount - 1)
    val isPaginated = settings.mode == ReaderMode.PAGINATED || settings.mode == ReaderMode.DOUBLE_PAGE
    val pagerState = rememberPagerState(initialPage = clampedInitial) { pageCount }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = clampedInitial)

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + panChange else Offset.Zero
    }

    fun turnPage(forward: Boolean) {
        onHideChrome()
        if (isPaginated) {
            val target = (pagerState.currentPage + if (forward) 1 else -1).coerceIn(0, pageCount - 1)
            if (target != pagerState.currentPage) {
                scope.launch { pagerState.animateScrollToPage(target) }
            }
        } else {
            val target = (listState.firstVisibleItemIndex + if (forward) 1 else -1).coerceIn(0, pageCount - 1)
            if (target != listState.firstVisibleItemIndex) {
                scope.launch { listState.animateScrollToItem(target) }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .pointerInput(settings.tapZonesEnabled, settings.rtlPageTurn, isPaginated, scale) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        val width = size.width.coerceAtLeast(1)
                        val ratio = tapOffset.x / width
                        if (scale <= 1.05f && settings.tapZonesEnabled) {
                            when {
                                ratio < 0.28f -> turnPage(forward = settings.rtlPageTurn)
                                ratio > 0.72f -> turnPage(forward = !settings.rtlPageTurn)
                                else -> onToggleChrome()
                            }
                        } else {
                            onToggleChrome()
                        }
                    },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.1f
                        }
                    },
                )
            }
            .transformable(state = transformState, enabled = scale > 1.02f),
    ) {
        if (isPaginated) {
            LaunchedEffect(initialPage) {
                if (initialPage in 0 until pageCount && pagerState.currentPage != initialPage) {
                    pagerState.scrollToPage(initialPage)
                }
            }
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { page ->
                    onPageChanged(page)
                }
            }
            HorizontalPager(
                state = pagerState,
                reverseLayout = settings.rtlPageTurn,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            ) { pageIndex ->
                PdfPageImage(document, pageIndex, screenWidthPx, colorFilter, Modifier.fillMaxSize())
            }
        } else {
            LaunchedEffect(initialPage) {
                if (initialPage in 0 until pageCount && listState.firstVisibleItemIndex != initialPage) {
                    listState.scrollToItem(initialPage)
                }
            }
            LaunchedEffect(listState) {
                snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { page ->
                    onPageChanged(page)
                }
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            ) {
                items(pageCount) { pageIndex ->
                    PdfPageImage(
                        document = document,
                        pageIndex = pageIndex,
                        widthPx = screenWidthPx,
                        colorFilter = colorFilter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.71f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPageImage(
    document: PdfBookDocument,
    pageIndex: Int,
    widthPx: Int,
    colorFilter: ColorFilter?,
    modifier: Modifier,
) {
    var bitmap by remember(document, pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(document, pageIndex, widthPx) {
        bitmap = document.renderPage(pageIndex, widthPx)
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val current = bitmap
        if (current != null && !current.isRecycled) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
    }
}
