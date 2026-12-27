package io.github.debridread.domain

import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class EbookFormat(val label: String, val extension: String) {
    EPUB("EPUB", "epub"),
    PDF("PDF", "pdf"),
    TXT("TXT", "txt"),
    OTHER("AUTRE", "");

    companion object {
        fun fromCode(code: String?): EbookFormat = when (code?.lowercase()?.trim()) {
            "epub" -> EPUB
            "pdf" -> PDF
            "txt", "text" -> TXT
            else -> OTHER
        }
    }
}

enum class ShelfStatus(val label: String) {
    TO_READ("À lire"),
    READING("En cours"),
    FINISHED("Terminé");

    companion object {
        fun fromCode(code: String?): ShelfStatus = entries.firstOrNull { it.name == code } ?: TO_READ
    }
}

enum class SourceType(val label: String) {
    ALLDEBRID("AllDebrid"),
    GUTENDEX("Project Gutenberg"),
    LOCAL("Fichier local"),
    MAGNET("Magnet / Torrent");

    companion object {
        fun fromCode(code: String?): SourceType = entries.firstOrNull { it.name == code } ?: LOCAL
    }
}

enum class ReaderTheme(val label: String) {
    LIGHT("Clair"),
    PAPER("Papier"),
    SEPIA("Sépia"),
    SAGE("Sauge"),
    DARK("Sombre"),
    AMOLED("AMOLED")
}

enum class ReaderFont(val label: String, val cssFamily: String) {
    SERIF("Serif", "Georgia, 'Times New Roman', serif"),
    BOOK("Livre", "Palatino, 'Book Antiqua', Georgia, serif"),
    SANS("Sans", "'Roboto', 'Helvetica Neue', Arial, sans-serif"),
    MONO("Mono", "'Roboto Mono', monospace")
}

enum class ReaderMode(val label: String) {
    SCROLL("Défilement"),
    PAGINATED("Paginé"),
    DOUBLE_PAGE("Double page")
}

enum class TextAlignMode(val label: String) {
    JUSTIFY("Justifié"),
    LEFT("Gauche")
}

enum class HighlightColor(val label: String, val bgHex: String, val accentHex: String) {
    YELLOW("Jaune", "#FFE58F", "#B58900"),
    GREEN("Vert", "#B7EB8F", "#237804"),
    BLUE("Bleu", "#91D5FF", "#096DD9"),
    PINK("Rose", "#FFADD2", "#C41D7F");

    companion object {
        fun fromCode(code: String?): HighlightColor =
            entries.firstOrNull { it.name.equals(code, ignoreCase = true) } ?: YELLOW
    }
}

enum class HighlightStyle(val label: String) {
    BACKGROUND("Surligné"),
    UNDERLINE("Souligné");

    companion object {
        fun fromCode(code: String?): HighlightStyle =
            entries.firstOrNull { it.name.equals(code, ignoreCase = true) } ?: BACKGROUND
    }
}

enum class AppThemeMode(val label: String) {
    SYSTEM("Système"),
    LIGHT("Clair"),
    DARK("Sombre")
}

enum class AppAccent(val label: String) {
    PURPLE("Violet"),
    BLUE("Bleu"),
    TEAL("Sarcelle"),
    ORANGE("Cuivre"),
    PINK("Prune")
}

enum class LibraryLayout(val label: String) {
    GRID("Grille"),
    LIST("Liste")
}

enum class LibrarySort(val label: String) {
    RECENT("Récents"),
    TITLE("Titre"),
    AUTHOR("Auteur"),
    RATING("Note")
}

@Serializable
data class ReaderSettings(
    val theme: ReaderTheme = ReaderTheme.PAPER,
    val font: ReaderFont = ReaderFont.SERIF,
    val fontSizeSp: Int = 18,
    val fontWeight: Int = 400,
    val lineHeight: Float = 1.65f,
    val paragraphSpacingPx: Int = 10,
    val letterSpacingPx: Float = 0f,
    val horizontalMarginDp: Int = 22,
    val textAlign: TextAlignMode = TextAlignMode.JUSTIFY,
    val mode: ReaderMode = ReaderMode.PAGINATED,
    val brightness: Float = -1f,
    val showStatusFooter: Boolean = true,
    val showHeaderTitle: Boolean = false,
    val volumeKeysTurnPages: Boolean = true,
    val tapZonesEnabled: Boolean = true,
    val rtlPageTurn: Boolean = false,
    val textIndent: Boolean = false,
    val hyphenation: Boolean = true,
    val pdfInvertDark: Boolean = true,
    val keepScreenOn: Boolean = true,
)

@Serializable
data class ResolverItem(
    val hash: String? = null,
    val magnet: String? = null,
    val torrentUrl: String? = null,
    val directUrl: String? = null,
    val name: String,
    val format: String? = null,
    val size: Long? = null,
    val sourceName: String = "",
    val coverUrl: String? = null,
    val author: String? = null,
    val language: String? = null,
) {
    fun encode(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(json.encodeToString(this).toByteArray(Charsets.UTF_8))

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun decode(encoded: String): ResolverItem =
            json.decodeFromString(Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8))
    }
}

data class SearchItem(
    val id: String,
    val title: String,
    val author: String? = null,
    val releaseName: String? = null,
    val format: EbookFormat = EbookFormat.OTHER,
    val sizeBytes: Long? = null,
    val sizeText: String? = null,
    val language: String? = null,
    val sourceName: String,
    val sourceType: SourceType = SourceType.ALLDEBRID,
    val coverUrl: String? = null,
    val seeders: Int = 0,
    val cached: Boolean = false,
    val infoHash: String? = null,
    val resolver: ResolverItem,
    val subjects: List<String> = emptyList(),
)

enum class SearchSourceState {
    Pending,
    Complete,
    Warning,
    Failed
}

data class SearchSourceProgress(
    val name: String,
    val state: SearchSourceState = SearchSourceState.Pending,
    val count: Int = 0,
    val message: String? = null,
)

data class SearchPage(
    val results: List<SearchItem>,
    val partial: Boolean = false,
    val warnings: List<String> = emptyList(),
)

data class SearchProgress(
    val page: SearchPage,
    val sources: List<SearchSourceProgress>,
    val finished: Boolean = false,
)

data class EbookFilePart(
    val id: String,
    val filename: String,
    val title: String,
    val downloadUrl: String,
    val sizeBytes: Long? = null,
    val format: EbookFormat = EbookFormat.OTHER,
    val isArchive: Boolean = false,
)

data class Resolution(
    val ready: Boolean,
    val files: List<EbookFilePart> = emptyList(),
    val message: String = "",
)

enum class OpeningStage(val label: String) {
    WaitingForProvider("Connexion au service…"),
    CheckingAccount("Vérification du compte AllDebrid…"),
    FetchingTorrent("Récupération du fichier .torrent…"),
    AddingTorrent("Ajout du torrent sur AllDebrid…"),
    CheckingTransfer("Vérification de la disponibilité…"),
    ReadingFiles("Analyse des fichiers du torrent…"),
    UnlockingLinks("Déverrouillage des liens…"),
    Downloading("Téléchargement du livre…"),
    Extracting("Extraction de l'archive…")
}

data class OpeningProgress(
    val stage: OpeningStage,
    val completed: Int = 0,
    val total: Int? = null,
    val bytesDownloaded: Long = 0L,
    val bytesTotal: Long? = null,
)

data class BookDetails(
    val title: String? = null,
    val author: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val publicationYear: Int? = null,
    val coverUrl: String? = null,
    val isbn: String? = null,
    val similarQueries: List<String> = emptyList(),
)

data class SimilarBook(
    val title: String,
    val author: String? = null,
    val coverUrl: String? = null,
    val year: Int? = null,
)

data class TocEntry(
    val title: String,
    val href: String,
    val chapterIndex: Int,
    val depth: Int = 0,
    val fragment: String? = null,
)

data class BookSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val snippet: String,
)

data class BookRecommendation(
    val title: String,
    val author: String? = null,
    val genre: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val year: Int? = null,
    val language: String? = null,
    val score: Double = 0.0,
    val reason: String,
    val searchQuery: String = listOfNotNull(title, author).joinToString(" ").trim(),
)

data class RecommendationFeed(
    val items: List<BookRecommendation> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val topAuthors: List<String> = emptyList(),
    val isPersonalized: Boolean = false,
)
