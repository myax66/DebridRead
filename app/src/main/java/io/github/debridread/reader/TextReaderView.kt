package io.github.debridread.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.debridread.domain.ReaderFont
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.domain.ReaderTheme
import io.github.debridread.domain.TextAlignMode
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun TextReaderView(
    chapter: TextChapter,
    chapterIndex: Int,
    initialScrollFraction: Float,
    settings: ReaderSettings,
    modifier: Modifier = Modifier,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit = {},
    onPrevChapter: () -> Unit = {},
    onNextChapter: () -> Unit = {},
    onScrollChanged: (Float) -> Unit,
) {
    val (bg, fg) = when (settings.theme) {
        ReaderTheme.LIGHT -> Color(0xFFFFFFFF) to Color(0xFF1D1B1A)
        ReaderTheme.PAPER -> Color(0xFFFBF8F3) to Color(0xFF2A2520)
        ReaderTheme.SEPIA -> Color(0xFFF2E5C9) to Color(0xFF3B2D1F)
        ReaderTheme.SAGE -> Color(0xFFE7EFE5) to Color(0xFF233326)
        ReaderTheme.DARK -> Color(0xFF1D1E22) to Color(0xFFE3E0DB)
        ReaderTheme.AMOLED -> Color(0xFF000000) to Color(0xFFCFCFCF)
    }
    val fontFamily = when (settings.font) {
        ReaderFont.SERIF, ReaderFont.BOOK -> FontFamily.Serif
        ReaderFont.SANS -> FontFamily.SansSerif
        ReaderFont.MONO -> FontFamily.Monospace
    }
    val fontWeight = when {
        settings.fontWeight >= 600 -> FontWeight.SemiBold
        settings.fontWeight >= 500 -> FontWeight.Medium
        else -> FontWeight.Normal
    }
    val textAlign = if (settings.textAlign == TextAlignMode.JUSTIFY) TextAlign.Justify else TextAlign.Start
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var viewportHeight by remember { mutableIntStateOf(0) }

    val paragraphs = remember(chapter.content) {
        chapter.content.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    LaunchedEffect(chapterIndex) {
        if (initialScrollFraction > 0.01f && scrollState.maxValue > 0) {
            scrollState.scrollTo((scrollState.maxValue * initialScrollFraction).toInt())
        } else {
            scrollState.scrollTo(0)
        }
    }
    LaunchedEffect(scrollState) {
        snapshotFlow {
            if (scrollState.maxValue <= 0) 0f else (scrollState.value.toFloat() / scrollState.maxValue).coerceIn(0f, 1f)
        }.distinctUntilChanged().collect { onScrollChanged(it) }
    }

    fun stepForward() {
        onHideChrome()
        val step = (viewportHeight * 0.85f).toInt().coerceAtLeast(300)
        if (scrollState.value + 8 < scrollState.maxValue) {
            scope.launch { scrollState.animateScrollTo((scrollState.value + step).coerceAtMost(scrollState.maxValue)) }
        } else {
            onNextChapter()
        }
    }

    fun stepBackward() {
        onHideChrome()
        val step = (viewportHeight * 0.85f).toInt().coerceAtLeast(300)
        if (scrollState.value > 8) {
            scope.launch { scrollState.animateScrollTo((scrollState.value - step).coerceAtLeast(0)) }
        } else {
            onPrevChapter()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .onSizeChanged { viewportHeight = it.height }
            .pointerInput(settings.tapZonesEnabled, settings.rtlPageTurn, viewportHeight, scrollState.maxValue) {
                detectTapGestures { offset ->
                    val width = size.width.coerceAtLeast(1)
                    val ratio = offset.x / width
                    if (settings.tapZonesEnabled) {
                        when {
                            ratio < 0.30f -> if (settings.rtlPageTurn) stepForward() else stepBackward()
                            ratio > 0.70f -> if (settings.rtlPageTurn) stepBackward() else stepForward()
                            else -> onToggleChrome()
                        }
                    } else {
                        onToggleChrome()
                    }
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = settings.horizontalMarginDp.dp, vertical = 28.dp),
        ) {
            Text(
                text = chapter.title,
                color = fg,
                fontFamily = fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = (settings.fontSizeSp + 4).sp,
                lineHeight = ((settings.fontSizeSp + 4) * 1.3f).sp,
            )
            Spacer(Modifier.height(18.dp))
            paragraphs.forEach { para ->
                Text(
                    text = para,
                    color = fg,
                    style = TextStyle(
                        fontFamily = fontFamily,
                        fontWeight = fontWeight,
                        textAlign = textAlign,
                        letterSpacing = settings.letterSpacingPx.sp,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeight).sp,
                        textIndent = if (settings.textIndent) TextIndent(firstLine = 24.sp) else TextIndent.None,
                        hyphens = if (settings.hyphenation) Hyphens.Auto else Hyphens.None,
                    ),
                )
                Spacer(Modifier.height(settings.paragraphSpacingPx.dp))
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onHideChrome()
                        onPrevChapter()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Chapitre précédent", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        onHideChrome()
                        onNextChapter()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Chapitre suivant", maxLines = 1)
                }
            }
            Spacer(Modifier.height(92.dp))
        }
    }
}
