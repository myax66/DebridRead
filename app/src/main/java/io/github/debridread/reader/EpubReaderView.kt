package io.github.debridread.reader

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.debridread.data.HighlightEntity
import io.github.debridread.domain.HighlightColor
import io.github.debridread.domain.HighlightStyle
import io.github.debridread.domain.ReaderMode
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.domain.ReaderTheme
import io.github.debridread.domain.TextAlignMode
import java.io.ByteArrayInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup

private const val EPUB_HOST = "epub.local"
private const val EPUB_ORIGIN = "https://$EPUB_HOST/"

data class TextSelectionPayload(
    val quote: String,
    val prefix: String = "",
    val suffix: String = "",
)

@Serializable
private data class JsHighlightItem(
    val id: String,
    val quote: String,
    val prefix: String,
    val suffix: String,
    val color: String,
    val style: String,
)

class EpubViewController {
    internal var webView: WebView? = null

    fun turnNextPage() {
        webView?.post { webView?.evaluateJavascript("if(window.__drTurnNext) window.__drTurnNext();", null) }
    }

    fun turnPrevPage() {
        webView?.post { webView?.evaluateJavascript("if(window.__drTurnPrev) window.__drTurnPrev();", null) }
    }

    fun scrollToQuote(quote: String) {
        val encoded = Json.encodeToString(quote)
        webView?.post { webView?.evaluateJavascript("if(window.__drScrollToQuote) window.__drScrollToQuote($encoded);", null) }
    }

    fun highlightTtsSentence(sentence: String?) {
        val encoded = if (sentence.isNullOrBlank()) "null" else Json.encodeToString(sentence)
        webView?.post { webView?.evaluateJavascript("if(window.__drHighlightTts) window.__drHighlightTts($encoded);", null) }
    }

    fun clearSelection() {
        webView?.post {
            webView?.evaluateJavascript("try { window.getSelection().removeAllRanges(); } catch(e) {}", null)
        }
    }

    fun goToAnchor(anchor: String) {
        val encoded = Json.encodeToString(anchor)
        webView?.post { webView?.evaluateJavascript("if(window.__drGoToAnchor) window.__drGoToAnchor($encoded);", null) }
    }

    internal fun pushHighlights(highlights: List<HighlightEntity>) {
        val payload = highlights.map {
            JsHighlightItem(
                id = it.id,
                quote = it.quote,
                prefix = it.prefix,
                suffix = it.suffix,
                color = HighlightColor.fromCode(it.color).name,
                style = HighlightStyle.fromCode(it.style).name,
            )
        }
        val jsonStr = Json.encodeToString(payload)
        webView?.post { webView?.evaluateJavascript("if(window.__drRenderHighlights) window.__drRenderHighlights($jsonStr);", null) }
    }
}

private class ReaderJsBridge(
    private val onTapCenter: () -> Unit,
    private val onHideChrome: () -> Unit,
    private val onTapPrev: () -> Unit,
    private val onTapNext: () -> Unit,
    private val onProgressChanged: (Float) -> Unit,
    private val onPageInfo: (Int, Int) -> Unit,
    private val textSelectedCallback: (String, String, String) -> Unit,
    private val selectionClearedCallback: () -> Unit,
    private val highlightTappedCallback: (String) -> Unit,
    private val imageTappedCallback: (String) -> Unit,
) {
    @JavascriptInterface fun tapCenter() = onTapCenter()
    @JavascriptInterface fun hideChrome() = onHideChrome()
    @JavascriptInterface fun tapPrev() = onTapPrev()
    @JavascriptInterface fun tapNext() = onTapNext()
    @JavascriptInterface fun reportScroll(fraction: Float) = onProgressChanged(fraction.coerceIn(0f, 1f))
    @JavascriptInterface fun reportPage(current: Int, total: Int) = onPageInfo(current, total)
    @JavascriptInterface fun onTextSelected(quote: String, prefix: String, suffix: String) = textSelectedCallback(quote, prefix, suffix)
    @JavascriptInterface fun onSelectionCleared() = selectionClearedCallback()
    @JavascriptInterface fun onHighlightTapped(id: String) = highlightTappedCallback(id)
    @JavascriptInterface fun onImageTapped(path: String) = imageTappedCallback(path)
}

/** Secure WebView-based EPUB reader strictly isolated to epub.local, with Koodo-inspired highlights, TTS, typography, and lightbox. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EpubReaderView(
    parser: EpubParser,
    chapterIndex: Int,
    initialScrollFraction: Float,
    openAtLastPage: Boolean,
    anchorFragment: String?,
    settings: ReaderSettings,
    highlights: List<HighlightEntity>,
    controller: EpubViewController,
    modifier: Modifier = Modifier,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit = {},
    onRequestPrevChapter: () -> Unit,
    onRequestNextChapter: () -> Unit,
    onProgressChanged: (Float) -> Unit,
    onInternalLinkChapter: (Int, String?) -> Unit,
    onPageInfoChanged: (Int, Int) -> Unit = { _, _ -> },
    onTextSelected: (TextSelectionPayload) -> Unit = {},
    onSelectionCleared: () -> Unit = {},
    onHighlightTapped: (String) -> Unit = {},
    onImageTapped: (String) -> Unit = {},
) {
    val currentToggle by rememberUpdatedState(onToggleChrome)
    val currentHideChrome by rememberUpdatedState(onHideChrome)
    val currentPrev by rememberUpdatedState(onRequestPrevChapter)
    val currentNext by rememberUpdatedState(onRequestNextChapter)
    val currentProgress by rememberUpdatedState(onProgressChanged)
    val currentLink by rememberUpdatedState(onInternalLinkChapter)
    val currentPageInfo by rememberUpdatedState(onPageInfoChanged)
    val currentSelected by rememberUpdatedState(onTextSelected)
    val currentCleared by rememberUpdatedState(onSelectionCleared)
    val currentHlTap by rememberUpdatedState(onHighlightTapped)
    val currentImgTap by rememberUpdatedState(onImageTapped)
    val currentSettings by rememberUpdatedState(settings)
    val currentHighlights by rememberUpdatedState(highlights)
    val currentOpenAtLast by rememberUpdatedState(openAtLastPage)
    val currentAnchor by rememberUpdatedState(anchorFragment)

    val chapterHref = remember(parser, chapterIndex) { parser.getChapterHref(chapterIndex) ?: "" }
    val chapterHighlights = remember(highlights, chapterIndex) {
        highlights.filter { it.chapterIndex == chapterIndex }
    }

    val webViewHolder = remember { arrayOfNulls<WebView>(1) }

    DisposableEffect(Unit) {
        onDispose {
            controller.webView = null
            webViewHolder[0]?.apply {
                stopLoading()
                destroy()
            }
            webViewHolder[0] = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(epubThemeColors(currentSettings.theme).first)
                isVerticalScrollBarEnabled = currentSettings.mode == ReaderMode.SCROLL
                isHorizontalScrollBarEnabled = false
                this.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    builtInZoomControls = false
                    displayZoomControls = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                addJavascriptInterface(
                    ReaderJsBridge(
                        onTapCenter = { post { currentToggle() } },
                        onHideChrome = { post { currentHideChrome() } },
                        onTapPrev = { post { currentPrev() } },
                        onTapNext = { post { currentNext() } },
                        onProgressChanged = { f -> post { currentProgress(f) } },
                        onPageInfo = { c, t -> post { currentPageInfo(c, t) } },
                        textSelectedCallback = { q, p, s -> post { currentSelected(TextSelectionPayload(q, p, s)) } },
                        selectionClearedCallback = { post { currentCleared() } },
                        highlightTappedCallback = { id -> post { currentHlTap(id) } },
                        imageTappedCallback = { path -> post { currentImgTap(path) } },
                    ),
                    "DebridReadBridge",
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val uri = request?.url ?: return blockedResponse()
                        if (!uri.scheme.equals("https", true) || !uri.host.equals(EPUB_HOST, true)) {
                            return blockedResponse()
                        }
                        val path = uri.path?.trimStart('/').orEmpty()
                        if (path.isBlank()) return blockedResponse()
                        val bytes = parser.readResource(path) ?: return WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            404,
                            "Not Found",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                        val mime = parser.resolveResourceMime(path)
                        if (mime == "text/html" || mime == "application/xhtml+xml") {
                            val injected = injectReaderAssets(
                                rawHtml = bytes.toString(Charsets.UTF_8),
                                settings = currentSettings,
                                initialFraction = initialScrollFraction,
                                openAtLastPage = currentOpenAtLast,
                                anchorFragment = currentAnchor,
                                highlights = currentHighlights.filter { it.chapterIndex == chapterIndex },
                            )
                            return WebResourceResponse(
                                "text/html",
                                "UTF-8",
                                ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8)),
                            )
                        }
                        return WebResourceResponse(mime, "UTF-8", ByteArrayInputStream(bytes))
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return true
                        if (!uri.host.equals(EPUB_HOST, true)) return true
                        val path = uri.path?.trimStart('/').orEmpty()
                        val fragment = uri.fragment
                        val idx = parser.spineHrefs.indexOfFirst { it.equals(path, ignoreCase = true) }
                        if (idx >= 0) {
                            currentLink(idx, fragment)
                        }
                        return true
                    }
                }
                webViewHolder[0] = this
                controller.webView = this
                tag = "${chapterIndex}|${settings.hashCode()}|${chapterHighlights.hashCode()}"
                loadUrl("$EPUB_ORIGIN$chapterHref")
            }
        },
        update = { webView ->
            controller.webView = webView
            val bg = epubThemeColors(settings.theme).first
            webView.setBackgroundColor(bg)
            webView.isVerticalScrollBarEnabled = settings.mode == ReaderMode.SCROLL
            val expectedTag = "${chapterIndex}|${settings.hashCode()}|${chapterHighlights.hashCode()}"
            if (webView.tag != expectedTag) {
                val parts = (webView.tag as? String)?.split('|')
                val prevChapter = parts?.getOrNull(0)?.toIntOrNull()
                val prevSettingsHash = parts?.getOrNull(1)?.toIntOrNull()
                val prevHlHash = parts?.getOrNull(2)?.toIntOrNull()
                webView.tag = expectedTag
                if (prevChapter != chapterIndex) {
                    webView.loadUrl("$EPUB_ORIGIN$chapterHref")
                } else {
                    if (prevSettingsHash != settings.hashCode()) {
                        val css = Json.encodeToString(buildReaderCss(settings))
                        val mode = settings.mode.name
                        val tapZones = settings.tapZonesEnabled
                        val rtl = settings.rtlPageTurn
                        webView.evaluateJavascript(
                            """
                            (function() {
                              var s = document.getElementById('dr-style');
                              if (s) s.textContent = $css;
                              if (window.__drApplyConfig) window.__drApplyConfig('$mode', $tapZones, $rtl);
                            })();
                            """.trimIndent(),
                            null,
                        )
                    }
                    if (prevHlHash != chapterHighlights.hashCode()) {
                        controller.pushHighlights(chapterHighlights)
                    }
                }
            }
        },
    )
}

private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "UTF-8",
    403,
    "Blocked",
    emptyMap(),
    ByteArrayInputStream(ByteArray(0)),
)

fun epubThemeColors(theme: ReaderTheme): Pair<Int, Int> = when (theme) {
    ReaderTheme.LIGHT -> Color.parseColor("#FFFFFF") to Color.parseColor("#1D1B1A")
    ReaderTheme.PAPER -> Color.parseColor("#FBF8F3") to Color.parseColor("#2A2520")
    ReaderTheme.SEPIA -> Color.parseColor("#F2E5C9") to Color.parseColor("#3B2D1F")
    ReaderTheme.SAGE -> Color.parseColor("#E7EFE5") to Color.parseColor("#233326")
    ReaderTheme.DARK -> Color.parseColor("#1D1E22") to Color.parseColor("#E3E0DB")
    ReaderTheme.AMOLED -> Color.parseColor("#000000") to Color.parseColor("#CFCFCF")
}

private fun themeHex(theme: ReaderTheme): Triple<String, String, String> = when (theme) {
    ReaderTheme.LIGHT -> Triple("#FFFFFF", "#1D1B1A", "#5A4AE3")
    ReaderTheme.PAPER -> Triple("#FBF8F3", "#2A2520", "#5A4AE3")
    ReaderTheme.SEPIA -> Triple("#F2E5C9", "#3B2D1F", "#8A5A2B")
    ReaderTheme.SAGE -> Triple("#E7EFE5", "#233326", "#2E6F40")
    ReaderTheme.DARK -> Triple("#1D1E22", "#E3E0DB", "#A6B9FF")
    ReaderTheme.AMOLED -> Triple("#000000", "#CFCFCF", "#9ECBFF")
}

private fun buildReaderCss(settings: ReaderSettings): String {
    val (bg, fg, link) = themeHex(settings.theme)
    val isDark = settings.theme == ReaderTheme.DARK || settings.theme == ReaderTheme.AMOLED
    val font = settings.font.cssFamily
    val size = settings.fontSizeSp
    val weight = settings.fontWeight
    val lh = settings.lineHeight
    val paraGap = settings.paragraphSpacingPx
    val letterGap = settings.letterSpacingPx
    val margin = settings.horizontalMarginDp
    val align = if (settings.textAlign == TextAlignMode.JUSTIFY) "justify" else "left"
    val hyphen = if (settings.hyphenation) "auto" else "none"
    val indent = if (settings.textIndent) "1.5em" else "0"
    val hlAlpha = if (isDark) "0.38" else "0.55"
    val borderCol = if (isDark) "rgba(255,255,255,0.18)" else "rgba(0,0,0,0.15)"

    val layoutCss = when (settings.mode) {
        ReaderMode.PAGINATED -> """
            html, body {
              width: 100vw !important;
              height: 100vh !important;
              margin: 0 !important;
              padding: 0 !important;
              overflow: hidden !important;
              background: $bg !important;
            }
            #dr-content {
              box-sizing: border-box !important;
              width: 100vw !important;
              height: 100vh !important;
              padding: 20px ${margin}px 38px ${margin}px !important;
              column-gap: ${margin * 2}px !important;
              column-width: calc(100vw - ${margin * 2}px) !important;
              column-fill: auto !important;
              overflow: visible !important;
              transition: transform 180ms ease-out;
            }
            .dr-scroll-nav { display: none !important; }
        """.trimIndent()

        ReaderMode.DOUBLE_PAGE -> """
            html, body {
              width: 100vw !important;
              height: 100vh !important;
              margin: 0 !important;
              padding: 0 !important;
              overflow: hidden !important;
              background: $bg !important;
            }
            #dr-content {
              box-sizing: border-box !important;
              width: 100vw !important;
              height: 100vh !important;
              padding: 20px ${margin}px 38px ${margin}px !important;
              column-gap: ${margin * 2}px !important;
              column-width: calc(100vw - ${margin * 2}px) !important;
              column-fill: auto !important;
              overflow: visible !important;
              transition: transform 180ms ease-out;
            }
            @media (min-width: 680px) {
              #dr-content {
                column-width: calc(50vw - ${margin * 2}px) !important;
                column-gap: ${margin * 2}px !important;
              }
            }
            .dr-scroll-nav { display: none !important; }
        """.trimIndent()

        ReaderMode.SCROLL -> """
            html, body {
              margin: 0 !important;
              padding: 0 !important;
              background: $bg !important;
            }
            #dr-content {
              box-sizing: border-box !important;
              padding: 24px ${margin}px 96px ${margin}px !important;
              max-width: 780px;
              margin: 0 auto !important;
            }
            .dr-scroll-nav {
              display: flex;
              gap: 12px;
              margin-top: 32px;
              padding-top: 16px;
              border-top: 1px solid $borderCol;
            }
            .dr-scroll-nav button {
              flex: 1;
              padding: 11px 12px;
              border-radius: 10px;
              border: 1px solid $borderCol;
              background: transparent;
              color: $fg;
              font-size: 14px;
              font-weight: 600;
              cursor: pointer;
            }
        """.trimIndent()
    }

    return """
        $layoutCss
        body, #dr-content, p, div, span, li, blockquote, td, th {
          background-color: transparent !important;
          color: $fg !important;
          font-family: $font !important;
          font-size: ${size}px !important;
          font-weight: $weight !important;
          line-height: $lh !important;
          letter-spacing: ${letterGap}px !important;
          text-align: $align !important;
          hyphens: $hyphen;
          -webkit-hyphens: $hyphen;
          overflow-wrap: break-word;
        }
        p {
          margin-top: 0 !important;
          margin-bottom: ${paraGap}px !important;
          text-indent: $indent !important;
        }
        h1, h2, h3, h4, h5, h6 {
          color: $fg !important;
          font-family: $font !important;
          line-height: 1.3 !important;
          text-align: left !important;
          break-after: avoid;
        }
        a { color: $link !important; }
        img, svg { max-width: 100% !important; height: auto !important; }
        mark.dr-hl {
          color: inherit !important;
          padding: 1px 0;
          border-radius: 3px;
          cursor: pointer;
        }
        mark.dr-hl-YELLOW.dr-hl-BACKGROUND { background-color: rgba(255, 229, 143, $hlAlpha) !important; }
        mark.dr-hl-GREEN.dr-hl-BACKGROUND { background-color: rgba(183, 235, 143, $hlAlpha) !important; }
        mark.dr-hl-BLUE.dr-hl-BACKGROUND { background-color: rgba(145, 213, 255, $hlAlpha) !important; }
        mark.dr-hl-PINK.dr-hl-BACKGROUND { background-color: rgba(255, 173, 210, $hlAlpha) !important; }
        mark.dr-hl-UNDERLINE { background-color: transparent !important; border-radius: 0 !important; }
        mark.dr-hl-YELLOW.dr-hl-UNDERLINE { border-bottom: 2.5px solid #D4A106 !important; }
        mark.dr-hl-GREEN.dr-hl-UNDERLINE { border-bottom: 2.5px solid #389E0D !important; }
        mark.dr-hl-BLUE.dr-hl-UNDERLINE { border-bottom: 2.5px solid #096DD9 !important; }
        mark.dr-hl-PINK.dr-hl-UNDERLINE { border-bottom: 2.5px solid #C41D7F !important; }
        mark.dr-tts-active {
          background-color: rgba(103, 80, 164, 0.25) !important;
          border-radius: 3px;
          color: inherit !important;
        }
    """.trimIndent()
}

private fun injectReaderAssets(
    rawHtml: String,
    settings: ReaderSettings,
    initialFraction: Float,
    openAtLastPage: Boolean,
    anchorFragment: String?,
    highlights: List<HighlightEntity>,
): String {
    val doc = Jsoup.parse(rawHtml)
    val head = doc.head()
    val body = doc.body()
    val navHtml = """
        <div class="dr-scroll-nav">
          <button type="button" onclick="if(window.DebridReadBridge){DebridReadBridge.hideChrome();DebridReadBridge.tapPrev();}">&#8592; Chapitre précédent</button>
          <button type="button" onclick="if(window.DebridReadBridge){DebridReadBridge.hideChrome();DebridReadBridge.tapNext();}">Chapitre suivant &#8594;</button>
        </div>
    """.trimIndent()
    body.html("<div id=\"dr-content\">${body.html()}$navHtml</div>")
    head.appendElement("meta")
        .attr("name", "viewport")
        .attr("content", "width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no")
    head.appendElement("style").attr("id", "dr-style").text(buildReaderCss(settings))

    val mode = settings.mode.name
    val tapZones = settings.tapZonesEnabled
    val rtl = settings.rtlPageTurn
    val initFrac = initialFraction.coerceIn(0f, 1f)
    val hlJson = Json.encodeToString(
        highlights.map {
            JsHighlightItem(
                id = it.id,
                quote = it.quote,
                prefix = it.prefix,
                suffix = it.suffix,
                color = HighlightColor.fromCode(it.color).name,
                style = HighlightStyle.fromCode(it.style).name,
            )
        },
    )
    val anchorJson = if (anchorFragment.isNullOrBlank()) "null" else Json.encodeToString(anchorFragment)

    body.appendElement("script").text(
        """
        (function() {
          var mode = '$mode';
          var tapZones = $tapZones;
          var rtl = $rtl;
          var currentPage = 0;
          var totalPages = 1;
          var touchStartX = 0;
          var touchStartY = 0;
          var touchMoved = false;
          var selTimer = null;

          function content() { return document.getElementById('dr-content'); }
          function isPaginated() { return mode === 'PAGINATED' || mode === 'DOUBLE_PAGE'; }
          function notifyHideChrome() {
            if (window.DebridReadBridge && DebridReadBridge.hideChrome) {
              DebridReadBridge.hideChrome();
            }
          }

          function recalcPages(goToLast) {
            var el = content();
            if (!el || !isPaginated()) return;
            var w = window.innerWidth || 1;
            var sw = el.scrollWidth || w;
            totalPages = Math.max(1, Math.ceil((sw - 2) / w));
            if (goToLast) currentPage = totalPages - 1;
            currentPage = Math.max(0, Math.min(currentPage, totalPages - 1));
            el.style.transform = 'translateX(' + (-currentPage * w) + 'px)';
            if (window.DebridReadBridge) {
              DebridReadBridge.reportPage(currentPage + 1, totalPages);
              var frac = totalPages <= 1 ? 0 : currentPage / (totalPages - 1);
              DebridReadBridge.reportScroll(frac);
            }
          }

          window.__drApplyConfig = function(newMode, newTapZones, newRtl) {
            var modeChanged = (mode !== newMode);
            mode = newMode;
            tapZones = !!newTapZones;
            rtl = !!newRtl;
            if (modeChanged) {
              currentPage = 0;
              var el = content();
              if (el) el.style.transform = '';
            }
            if (isPaginated()) setTimeout(function() { recalcPages(false); }, 70);
          };

          window.__drApplyMode = function(newMode) {
            window.__drApplyConfig(newMode, tapZones, rtl);
          };

          window.__drTurnNext = function() {
            notifyHideChrome();
            if (isPaginated()) {
              if (currentPage < totalPages - 1) {
                currentPage++;
                recalcPages(false);
              } else if (window.DebridReadBridge) {
                DebridReadBridge.tapNext();
              }
            } else {
              var step = Math.round((window.innerHeight || 600) * 0.85);
              var max = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
              if (window.scrollY + 8 < max) {
                window.scrollBy({ top: step, behavior: 'smooth' });
              } else if (window.DebridReadBridge) {
                DebridReadBridge.tapNext();
              }
            }
          };

          window.__drTurnPrev = function() {
            notifyHideChrome();
            if (isPaginated()) {
              if (currentPage > 0) {
                currentPage--;
                recalcPages(false);
              } else if (window.DebridReadBridge) {
                DebridReadBridge.tapPrev();
              }
            } else {
              var step = Math.round((window.innerHeight || 600) * 0.85);
              if (window.scrollY > 8) {
                window.scrollBy({ top: -step, behavior: 'smooth' });
              } else if (window.DebridReadBridge) {
                DebridReadBridge.tapPrev();
              }
            }
          };

          function unwrapMarks(className) {
            var root = content();
            if (!root) return;
            var marks = root.querySelectorAll('mark.' + className);
            marks.forEach(function(m) {
              var parent = m.parentNode;
              if (!parent) return;
              while (m.firstChild) parent.insertBefore(m.firstChild, m);
              parent.removeChild(m);
              parent.normalize();
            });
          }

          function findTextRange(quote, prefix, suffix) {
            var root = content();
            if (!root || !quote) return null;
            var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
            var nodes = [];
            var fullText = '';
            var n;
            while ((n = walker.nextNode())) {
              nodes.push({ node: n, start: fullText.length, end: fullText.length + n.nodeValue.length });
              fullText += n.nodeValue;
            }
            var idx = -1;
            if (prefix) {
              var probe = prefix + quote;
              var pIdx = fullText.indexOf(probe);
              if (pIdx >= 0) idx = pIdx + prefix.length;
            }
            if (idx < 0) idx = fullText.indexOf(quote);
            if (idx < 0) return null;
            var endIdx = idx + quote.length;
            var range = document.createRange();
            var started = false;
            for (var i = 0; i < nodes.length; i++) {
              var info = nodes[i];
              if (!started && idx >= info.start && idx <= info.end) {
                range.setStart(info.node, idx - info.start);
                started = true;
              }
              if (started && endIdx >= info.start && endIdx <= info.end) {
                range.setEnd(info.node, endIdx - info.start);
                return range;
              }
            }
            return null;
          }

          function wrapRangeSimple(range, cls, hlId) {
            try {
              var mark = document.createElement('mark');
              mark.className = cls;
              if (hlId) mark.setAttribute('data-hl-id', hlId);
              mark.appendChild(range.extractContents());
              range.insertNode(mark);
              return mark;
            } catch (e) {
              return null;
            }
          }

          window.__drRenderHighlights = function(list) {
            unwrapMarks('dr-hl');
            if (!Array.isArray(list)) return;
            list.forEach(function(item) {
              var range = findTextRange(item.quote, item.prefix || '', item.suffix || '');
              if (range) {
                wrapRangeSimple(range, 'dr-hl dr-hl-' + item.color + ' dr-hl-' + item.style, item.id);
              }
            });
          };

          function jumpToElement(el) {
            if (!el) return;
            if (isPaginated()) {
              var rect = el.getBoundingClientRect();
              var w = window.innerWidth || 1;
              var targetPage = Math.max(0, Math.min(totalPages - 1, currentPage + Math.floor(rect.left / w)));
              currentPage = targetPage;
              recalcPages(false);
            } else {
              el.scrollIntoView({ behavior: 'smooth', block: 'center' });
            }
          }

          window.__drScrollToQuote = function(quote) {
            var range = findTextRange(quote, '', '');
            if (range) {
              var node = range.startContainer.parentElement || content();
              jumpToElement(node);
            }
          };

          window.__drHighlightTts = function(sentence) {
            unwrapMarks('dr-tts-active');
            if (!sentence) return;
            var range = findTextRange(sentence, '', '');
            if (range) {
              var mark = wrapRangeSimple(range, 'dr-tts-active', null);
              if (mark) jumpToElement(mark);
            }
          };

          window.__drGoToAnchor = function(anchor) {
            if (!anchor) return;
            var el = document.getElementById(anchor) || document.querySelector('[name="' + anchor + '"]');
            if (el) jumpToElement(el);
          };

          document.addEventListener('selectionchange', function() {
            clearTimeout(selTimer);
            selTimer = setTimeout(function() {
              var sel = window.getSelection();
              var text = sel ? sel.toString().trim() : '';
              if (text.length >= 2 && window.DebridReadBridge) {
                var prefix = '';
                var suffix = '';
                try {
                  var r = sel.getRangeAt(0);
                  var containerText = (r.startContainer.nodeValue || '');
                  prefix = containerText.substring(Math.max(0, r.startOffset - 24), r.startOffset);
                  var endText = (r.endContainer.nodeValue || '');
                  suffix = endText.substring(r.endOffset, Math.min(endText.length, r.endOffset + 24));
                } catch (e) {}
                DebridReadBridge.onTextSelected(text.substring(0, 600), prefix, suffix);
              } else if (window.DebridReadBridge) {
                DebridReadBridge.onSelectionCleared();
              }
            }, 220);
          });

          document.addEventListener('touchstart', function(e) {
            if (e.touches.length === 1) {
              touchStartX = e.touches[0].clientX;
              touchStartY = e.touches[0].clientY;
              touchMoved = false;
            }
          }, { passive: true });

          document.addEventListener('touchmove', function(e) {
            if (e.touches.length === 1) {
              var dx = Math.abs(e.touches[0].clientX - touchStartX);
              var dy = Math.abs(e.touches[0].clientY - touchStartY);
              if (dx > 12 || dy > 12) touchMoved = true;
            }
          }, { passive: true });

          document.addEventListener('touchend', function(e) {
            if (e.changedTouches.length !== 1) return;
            var endX = e.changedTouches[0].clientX;
            var endY = e.changedTouches[0].clientY;
            var dx = endX - touchStartX;
            var dy = Math.abs(endY - touchStartY);
            var sel = window.getSelection();
            if (sel && sel.toString().trim().length >= 2) return;
            if (Math.abs(dx) > 36 && Math.abs(dx) > dy * 1.1) {
              var forward = rtl ? (dx > 0) : (dx < 0);
              if (isPaginated()) {
                if (forward) window.__drTurnNext(); else window.__drTurnPrev();
              } else if (window.DebridReadBridge) {
                notifyHideChrome();
                if (forward) DebridReadBridge.tapNext(); else DebridReadBridge.tapPrev();
              }
              return;
            }
            if (touchMoved) return;
            var target = e.target;
            if (target && target.closest) {
              if (target.closest('a') || target.closest('.dr-scroll-nav')) return;
              var hl = target.closest('mark.dr-hl');
              if (hl && window.DebridReadBridge) {
                DebridReadBridge.onHighlightTapped(hl.getAttribute('data-hl-id') || '');
                return;
              }
              if (target.tagName === 'IMG' && window.DebridReadBridge) {
                var src = target.getAttribute('src') || '';
                if (src) {
                  try {
                    var abs = new URL(src, window.location.href);
                    if (abs.hostname === '$EPUB_HOST') {
                      DebridReadBridge.onImageTapped(abs.pathname.replace(/^\/+/, ''));
                      return;
                    }
                  } catch (err) {}
                }
              }
            }
            var w = window.innerWidth || 1;
            var ratio = endX / w;
            if (tapZones) {
              if (ratio < 0.30) {
                if (rtl) window.__drTurnNext(); else window.__drTurnPrev();
              } else if (ratio > 0.70) {
                if (rtl) window.__drTurnPrev(); else window.__drTurnNext();
              } else if (window.DebridReadBridge) {
                DebridReadBridge.tapCenter();
              }
            } else {
              if (window.DebridReadBridge) DebridReadBridge.tapCenter();
            }
          }, { passive: true });

          var scrollTimer = null;
          window.addEventListener('scroll', function() {
            if (isPaginated()) return;
            clearTimeout(scrollTimer);
            scrollTimer = setTimeout(function() {
              var max = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
              var frac = Math.max(0, Math.min(1, window.scrollY / max));
              if (window.DebridReadBridge) DebridReadBridge.reportScroll(frac);
            }, 180);
          }, { passive: true });

          window.addEventListener('load', function() {
            window.__drRenderHighlights($hlJson);
            var anchor = $anchorJson;
            if (isPaginated()) {
              setTimeout(function() {
                recalcPages(${if (openAtLastPage) "true" else "false"});
                if (anchor) {
                  window.__drGoToAnchor(anchor);
                } else if (!${if (openAtLastPage) "true" else "false"} && $initFrac > 0.01 && totalPages > 1) {
                  currentPage = Math.round($initFrac * (totalPages - 1));
                  recalcPages(false);
                }
              }, 85);
            } else {
              setTimeout(function() {
                if (anchor) {
                  window.__drGoToAnchor(anchor);
                } else if ($initFrac > 0.01) {
                  var max = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
                  window.scrollTo(0, Math.round(max * $initFrac));
                }
              }, 70);
            }
          });
          window.addEventListener('resize', function() {
            if (isPaginated()) recalcPages(false);
          });
        })();
        """.trimIndent(),
    )
    return doc.outerHtml()
}
