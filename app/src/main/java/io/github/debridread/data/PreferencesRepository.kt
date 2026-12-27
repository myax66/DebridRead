package io.github.debridread.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.debridread.domain.AppAccent
import io.github.debridread.domain.AppThemeMode
import io.github.debridread.domain.LibraryLayout
import io.github.debridread.domain.LibrarySort
import io.github.debridread.domain.ReaderFont
import io.github.debridread.domain.ReaderMode
import io.github.debridread.domain.ReaderSettings
import io.github.debridread.domain.ReaderTheme
import io.github.debridread.domain.TextAlignMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "debridread_prefs")

@Serializable
data class AppPreferences(
    val reader: ReaderSettings = ReaderSettings(),
    val accent: AppAccent = AppAccent.PURPLE,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val libraryLayout: LibraryLayout = LibraryLayout.GRID,
    val librarySort: LibrarySort = LibrarySort.RECENT,
    val cachedOnlySearch: Boolean = false,
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val readerTheme = stringPreferencesKey("reader_theme")
        val readerFont = stringPreferencesKey("reader_font")
        val readerFontSize = intPreferencesKey("reader_font_size")
        val readerFontWeight = intPreferencesKey("reader_font_weight")
        val readerLineHeight = floatPreferencesKey("reader_line_height")
        val readerParagraphSpacing = intPreferencesKey("reader_paragraph_spacing")
        val readerLetterSpacing = floatPreferencesKey("reader_letter_spacing")
        val readerMargin = intPreferencesKey("reader_margin")
        val readerTextAlign = stringPreferencesKey("reader_text_align")
        val readerMode = stringPreferencesKey("reader_mode")
        val readerBrightness = floatPreferencesKey("reader_brightness")
        val readerShowFooter = booleanPreferencesKey("reader_show_footer")
        val readerShowHeader = booleanPreferencesKey("reader_show_header")
        val readerVolumeKeys = booleanPreferencesKey("reader_volume_keys")
        val readerTapZones = booleanPreferencesKey("reader_tap_zones")
        val readerRtlPageTurn = booleanPreferencesKey("reader_rtl_page_turn")
        val readerTextIndent = booleanPreferencesKey("reader_text_indent")
        val readerHyphenation = booleanPreferencesKey("reader_hyphenation")
        val pdfInvertDark = booleanPreferencesKey("pdf_invert_dark")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val accent = stringPreferencesKey("app_accent")
        val themeMode = stringPreferencesKey("app_theme_mode")
        val dynamicColor = booleanPreferencesKey("app_dynamic_color")
        val libraryLayout = stringPreferencesKey("library_layout")
        val librarySort = stringPreferencesKey("library_sort")
        val cachedOnlySearch = booleanPreferencesKey("cached_only_search")
    }

    private fun readReaderSettings(prefs: Preferences): ReaderSettings = ReaderSettings(
        theme = prefs[Keys.readerTheme]?.let { runCatching { ReaderTheme.valueOf(it) }.getOrNull() } ?: ReaderTheme.PAPER,
        font = prefs[Keys.readerFont]?.let { runCatching { ReaderFont.valueOf(it) }.getOrNull() } ?: ReaderFont.SERIF,
        fontSizeSp = (prefs[Keys.readerFontSize] ?: 18).coerceIn(12, 32),
        fontWeight = (prefs[Keys.readerFontWeight] ?: 400).coerceIn(400, 600),
        lineHeight = (prefs[Keys.readerLineHeight] ?: 1.65f).coerceIn(1.1f, 2.4f),
        paragraphSpacingPx = (prefs[Keys.readerParagraphSpacing] ?: 10).coerceIn(0, 28),
        letterSpacingPx = (prefs[Keys.readerLetterSpacing] ?: 0f).coerceIn(-0.5f, 2.5f),
        horizontalMarginDp = (prefs[Keys.readerMargin] ?: 22).coerceIn(8, 48),
        textAlign = prefs[Keys.readerTextAlign]?.let { runCatching { TextAlignMode.valueOf(it) }.getOrNull() } ?: TextAlignMode.JUSTIFY,
        mode = prefs[Keys.readerMode]?.let { runCatching { ReaderMode.valueOf(it) }.getOrNull() } ?: ReaderMode.PAGINATED,
        brightness = prefs[Keys.readerBrightness] ?: -1f,
        showStatusFooter = prefs[Keys.readerShowFooter] ?: true,
        showHeaderTitle = prefs[Keys.readerShowHeader] ?: false,
        volumeKeysTurnPages = prefs[Keys.readerVolumeKeys] ?: true,
        tapZonesEnabled = prefs[Keys.readerTapZones] ?: true,
        rtlPageTurn = prefs[Keys.readerRtlPageTurn] ?: false,
        textIndent = prefs[Keys.readerTextIndent] ?: false,
        hyphenation = prefs[Keys.readerHyphenation] ?: true,
        pdfInvertDark = prefs[Keys.pdfInvertDark] ?: true,
        keepScreenOn = prefs[Keys.keepScreenOn] ?: true,
    )

    val preferences: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        AppPreferences(
            reader = readReaderSettings(prefs),
            accent = prefs[Keys.accent]?.let { runCatching { AppAccent.valueOf(it) }.getOrNull() } ?: AppAccent.PURPLE,
            themeMode = prefs[Keys.themeMode]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() } ?: AppThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.dynamicColor] ?: true,
            libraryLayout = prefs[Keys.libraryLayout]?.let { runCatching { LibraryLayout.valueOf(it) }.getOrNull() } ?: LibraryLayout.GRID,
            librarySort = prefs[Keys.librarySort]?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() } ?: LibrarySort.RECENT,
            cachedOnlySearch = prefs[Keys.cachedOnlySearch] ?: false,
        )
    }

    suspend fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        context.dataStore.edit { prefs ->
            val next = transform(readReaderSettings(prefs))
            prefs[Keys.readerTheme] = next.theme.name
            prefs[Keys.readerFont] = next.font.name
            prefs[Keys.readerFontSize] = next.fontSizeSp.coerceIn(12, 32)
            prefs[Keys.readerFontWeight] = next.fontWeight.coerceIn(400, 600)
            prefs[Keys.readerLineHeight] = next.lineHeight.coerceIn(1.1f, 2.4f)
            prefs[Keys.readerParagraphSpacing] = next.paragraphSpacingPx.coerceIn(0, 28)
            prefs[Keys.readerLetterSpacing] = next.letterSpacingPx.coerceIn(-0.5f, 2.5f)
            prefs[Keys.readerMargin] = next.horizontalMarginDp.coerceIn(8, 48)
            prefs[Keys.readerTextAlign] = next.textAlign.name
            prefs[Keys.readerMode] = next.mode.name
            prefs[Keys.readerBrightness] = if (next.brightness < 0f) -1f else next.brightness.coerceIn(0.05f, 1.0f)
            prefs[Keys.readerShowFooter] = next.showStatusFooter
            prefs[Keys.readerShowHeader] = next.showHeaderTitle
            prefs[Keys.readerVolumeKeys] = next.volumeKeysTurnPages
            prefs[Keys.readerTapZones] = next.tapZonesEnabled
            prefs[Keys.readerRtlPageTurn] = next.rtlPageTurn
            prefs[Keys.readerTextIndent] = next.textIndent
            prefs[Keys.readerHyphenation] = next.hyphenation
            prefs[Keys.pdfInvertDark] = next.pdfInvertDark
            prefs[Keys.keepScreenOn] = next.keepScreenOn
        }
    }

    suspend fun setAccent(accent: AppAccent) {
        context.dataStore.edit { it[Keys.accent] = accent.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.dynamicColor] = enabled }
    }

    suspend fun setLibraryLayout(layout: LibraryLayout) {
        context.dataStore.edit { it[Keys.libraryLayout] = layout.name }
    }

    suspend fun setLibrarySort(sort: LibrarySort) {
        context.dataStore.edit { it[Keys.librarySort] = sort.name }
    }

    suspend fun setCachedOnlySearch(enabled: Boolean) {
        context.dataStore.edit { it[Keys.cachedOnlySearch] = enabled }
    }

    suspend fun replaceAll(next: AppPreferences) {
        val r = next.reader
        context.dataStore.edit { prefs ->
            prefs[Keys.readerTheme] = r.theme.name
            prefs[Keys.readerFont] = r.font.name
            prefs[Keys.readerFontSize] = r.fontSizeSp.coerceIn(12, 32)
            prefs[Keys.readerFontWeight] = r.fontWeight.coerceIn(400, 600)
            prefs[Keys.readerLineHeight] = r.lineHeight.coerceIn(1.1f, 2.4f)
            prefs[Keys.readerParagraphSpacing] = r.paragraphSpacingPx.coerceIn(0, 28)
            prefs[Keys.readerLetterSpacing] = r.letterSpacingPx.coerceIn(-0.5f, 2.5f)
            prefs[Keys.readerMargin] = r.horizontalMarginDp.coerceIn(8, 48)
            prefs[Keys.readerTextAlign] = r.textAlign.name
            prefs[Keys.readerMode] = r.mode.name
            prefs[Keys.readerBrightness] = if (r.brightness < 0f) -1f else r.brightness.coerceIn(0.05f, 1.0f)
            prefs[Keys.readerShowFooter] = r.showStatusFooter
            prefs[Keys.readerShowHeader] = r.showHeaderTitle
            prefs[Keys.readerVolumeKeys] = r.volumeKeysTurnPages
            prefs[Keys.readerTapZones] = r.tapZonesEnabled
            prefs[Keys.readerRtlPageTurn] = r.rtlPageTurn
            prefs[Keys.readerTextIndent] = r.textIndent
            prefs[Keys.readerHyphenation] = r.hyphenation
            prefs[Keys.pdfInvertDark] = r.pdfInvertDark
            prefs[Keys.keepScreenOn] = r.keepScreenOn
            prefs[Keys.accent] = next.accent.name
            prefs[Keys.themeMode] = next.themeMode.name
            prefs[Keys.dynamicColor] = next.dynamicColor
            prefs[Keys.libraryLayout] = next.libraryLayout.name
            prefs[Keys.librarySort] = next.librarySort.name
            prefs[Keys.cachedOnlySearch] = next.cachedOnlySearch
        }
    }
}
