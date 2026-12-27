package io.github.debridread.network

import io.github.debridread.data.BookWithProgress
import io.github.debridread.domain.BookRecommendation
import io.github.debridread.domain.RecommendationFeed
import io.github.debridread.domain.ReleaseName
import io.github.debridread.domain.ShelfStatus
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local hybrid recommendation engine combining strict language filtering, canonical FR/EN genres,
 * Apple Books / Google Books / Gutendex multi-source retrieval, content-based scoring, implicit &
 * explicit reading signals, diversity re-ranking, and a curated fallback catalog so users always
 * get relevant recommendations in their reading language.
 */
class RecommendationEngine(private val catalog: CatalogClient) {

    data class TasteProfile(
        val authorWeights: Map<String, Double>,
        val authorDisplayNames: Map<String, String>,
        val genreWeights: Map<String, Double>,
        val genreDisplayNames: Map<String, String>,
        val keywordWeights: Map<String, Double>,
        val preferredLanguage: String,
        val ownedNormalizedTitles: Set<String>,
        val ownedBaseTitles: Set<String>,
        val seedBookTitles: List<String>,
        val isPersonalized: Boolean,
    )

    private val cacheLock = Mutex()
    private var cachedFingerprint: String? = null
    private var cachedFeed: RecommendationFeed? = null

    suspend fun recommend(
        books: List<BookWithProgress>,
        readingTimeMsByBook: Map<String, Long>,
        preferredLanguageOverride: String? = null,
        forceRefresh: Boolean = false,
        maxItems: Int = 12,
    ): RecommendationFeed {
        val langOverride = preferredLanguageOverride?.lowercase()?.takeIf { it == "fr" || it == "en" }
        val fingerprint = computeFingerprint(books, readingTimeMsByBook, langOverride)
        if (!forceRefresh) {
            cacheLock.withLock {
                if (cachedFingerprint == fingerprint && cachedFeed != null) {
                    return cachedFeed!!
                }
            }
        }

        // Cold start when library is empty
        if (books.isEmpty()) {
            val targetLang = langOverride ?: "fr"
            val coldQueries = if (targetLang == "en") {
                listOf("classic fiction novel", "inauthor:Arthur Conan Doyle", "inauthor:Jules Verne")
            } else {
                listOf("roman classique français", "inauthor:Jules Verne", "inauthor:Victor Hugo")
            }
            val apiCandidates = coroutineScope {
                coldQueries.map { q ->
                    async { catalog.searchCandidates(q, language = targetLang, maxResults = 8) }
                }.awaitAll().flatten()
            }
            val emptyProfile = buildTasteProfile(emptyList(), emptyMap(), preferredLanguageOverride = targetLang)
            val fallbackCatalog = curatedCatalogFor(targetLang)
            val ranked = scoreAndRank(
                profile = emptyProfile,
                candidates = apiCandidates + fallbackCatalog,
                maxItems = maxItems,
                maxPerAuthor = 2,
            )
            val feed = RecommendationFeed(
                items = ranked,
                topGenres = emptyList(),
                topAuthors = emptyList(),
                isPersonalized = false,
            )
            cacheLock.withLock {
                cachedFingerprint = fingerprint
                cachedFeed = feed
            }
            return feed
        }

        // Enrich missing genre/description on top 2 books in memory for richer profiles
        val initialProfile = buildTasteProfile(books, readingTimeMsByBook, preferredLanguageOverride = langOverride)
        val enrichedBooks = if (initialProfile.genreWeights.isEmpty()) {
            val now = System.currentTimeMillis()
            val topIds = books
                .sortedByDescending { bookAffinity(it, readingTimeMsByBook[it.book.id] ?: 0L, now) }
                .filter { it.book.genre.isNullOrBlank() || it.book.description.isNullOrBlank() }
                .take(2)
                .map { it.book.id }
                .toSet()
            books.map { item ->
                if (item.book.id in topIds) {
                    val details = runCatching {
                        catalog.details(item.book.title, item.book.author, initialProfile.preferredLanguage)
                    }.getOrNull()
                    if (details != null && (!details.genre.isNullOrBlank() || !details.description.isNullOrBlank())) {
                        item.copy(
                            book = item.book.copy(
                                genre = item.book.genre ?: details.genre,
                                description = item.book.description ?: details.description,
                            ),
                        )
                    } else item
                } else item
            }
        } else books

        val profile = buildTasteProfile(enrichedBooks, readingTimeMsByBook, preferredLanguageOverride = langOverride)
        val topAuthorKeys = profile.authorWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }
        val topGenreKeys = profile.genreWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val queries = buildList {
            topAuthorKeys.forEach { key ->
                val display = profile.authorDisplayNames[key] ?: key
                add("inauthor:$display")
            }
            topGenreKeys.forEach { key ->
                val display = profile.genreDisplayNames[key] ?: key
                add(genreSearchQuery(display, profile.preferredLanguage))
            }
            if (topGenreKeys.size < 2) {
                if (profile.preferredLanguage == "en") {
                    add("classic novel")
                    add("best fiction")
                } else {
                    add("roman classique français")
                    add("meilleur roman")
                }
            }
            if (isEmpty()) {
                profile.seedBookTitles.take(2).forEach { add(cleanBaseTitle(it)) }
            }
        }.distinct().take(5)

        val apiCandidates = coroutineScope {
            queries.map { q ->
                async { catalog.searchCandidates(q, language = profile.preferredLanguage, maxResults = 10) }
            }.awaitAll().flatten()
        }

        val apiRanked = scoreAndRank(profile, apiCandidates, maxItems = maxItems, maxPerAuthor = 2)
        val finalItems = if (apiRanked.size < maxItems) {
            val combined = apiCandidates + curatedCatalogFor(profile.preferredLanguage)
            scoreAndRank(profile, combined, maxItems = maxItems, maxPerAuthor = 2)
        } else {
            apiRanked
        }

        val feed = RecommendationFeed(
            items = finalItems,
            topGenres = topGenreKeys.mapNotNull { profile.genreDisplayNames[it] }.take(4),
            topAuthors = topAuthorKeys.mapNotNull { profile.authorDisplayNames[it] }.take(4),
            isPersonalized = true,
        )
        cacheLock.withLock {
            cachedFingerprint = fingerprint
            cachedFeed = feed
        }
        return feed
    }

    private fun computeFingerprint(
        books: List<BookWithProgress>,
        readingTimeMsByBook: Map<String, Long>,
        langOverride: String?,
    ): String {
        val booksKey = books
            .sortedBy { it.book.id }
            .joinToString("|") { item ->
                val b = item.book
                val tBucket = (readingTimeMsByBook[b.id] ?: 0L) / 600_000L // 10 min buckets
                "${b.id}:${b.rating}:${b.isFavorite}:${b.shelfStatus}:${b.genre.orEmpty()}:${b.language.orEmpty()}:$tBucket"
            }
        return "lang=${langOverride.orEmpty()}::$booksKey"
    }

    companion object {
        private val TOKEN_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val GENRE_SPLIT_REGEX = Regex("[,/;>&]+")
        private val PAREN_SUFFIX_REGEX = Regex("\\s*\\([^)]*\\)|\\s*\\[[^\\]]*\\]|\\s*\\{[^\\}]*\\}")
        private val SUBTITLE_SPLIT_REGEX = Regex("\\s*(?::|—|–|\\||\\s-\\s)\\s*")
        private val FRENCH_ACCENT_REGEX = Regex("[éèêëàâùûîïôçœæÉÈÊËÀÂÙÛÎÏÔÇŒÆ]")
        private const val THIRTY_DAYS_MS = 30L * 86_400_000L

        private val FRENCH_WORDS = setOf(
            "le", "la", "les", "un", "une", "des", "du", "de", "d", "et", "est", "sont", "dans",
            "pour", "sur", "avec", "sans", "sous", "mon", "ton", "son", "nos", "vos", "leur",
            "aux", "ce", "cette", "ces", "qui", "que", "ou", "où", "ne", "pas", "plus", "par",
            "chez", "vers", "roman", "tome", "conte", "contes", "vie", "monde", "petit", "petite",
            "grand", "grande", "trois", "deux", "homme", "femme", "nuit", "jour", "maison", "amour",
            "voyage", "histoire", "ombre", "étoile", "soleil", "seigneur", "royaume", "secret",
        )

        private val ENGLISH_WORDS = setOf(
            "the", "and", "of", "to", "in", "a", "an", "is", "are", "was", "were", "for", "with",
            "from", "that", "this", "on", "at", "by", "as", "into", "about", "after", "before",
            "between", "guide", "summary", "analysis", "novel", "story", "stories", "book", "books",
            "world", "life", "love", "death", "dark", "night", "day", "house", "secret", "great",
            "complete", "edition", "collection", "history", "chronicles", "empire", "kingdom",
        )

        private val NOISE_TITLE_PHRASES = listOf(
            "fiche de lecture", "résumé de", "resume de", "analyse de", "commentaire composé",
            "commentaire compose", "étude de", "etude de", "profil d'une oeuvre", "profil d'une œuvre",
            "profil littéraire", "profil litteraire", "clé de lecture", "cle de lecture",
            "study guide", "summary of", "analysis of", "sparknotes", "cliffnotes", "workbook",
            "coffret", "intégrale", "integrale", "box set", "boxed set", "bundle", "trilogie complète",
            "complete series", "complete collection",
        )

        private val STOP_WORDS = setOf(
            // French
            "avec", "dans", "pour", "plus", "vous", "nous", "elle", "elles", "mais", "sont",
            "cette", "tout", "tous", "toute", "toutes", "comme", "sans", "sous", "leur", "leurs",
            "etre", "être", "avoir", "faire", "dire", "aller", "voir", "savoir", "aussi", "très",
            "tres", "bien", "encore", "aprés", "après", "avant", "entre", "dont", "vers", "chez",
            "livre", "roman", "tome", "histoire", "edition", "édition", "french", "chapitre",
            // English
            "with", "from", "that", "this", "have", "were", "what", "when", "where", "which",
            "their", "there", "about", "would", "could", "should", "into", "more", "some", "than",
            "then", "them", "these", "those", "very", "only", "over", "such", "also", "been",
            "book", "novel", "story", "edition", "author", "classic", "volume",
        )

        private val CURATED_FR_BOOKS: List<CatalogClient.CatalogCandidate> = listOf(
            // Science-Fiction
            cur("Dune", "Frank Herbert", "Science-Fiction", 1965, "fr", "Arrakis, planète désertique et épice convoitée."),
            cur("Fondation", "Isaac Asimov", "Science-Fiction", 1951, "fr", "Un empire galactique menacé de chute et la psychohistoire."),
            cur("Le Problème à trois corps", "Liu Cixin", "Science-Fiction", 2008, "fr", "Premier contact scientifique et menace interstellaire."),
            cur("Des fleurs pour Algernon", "Daniel Keyes", "Science-Fiction", 1966, "fr", "Un récit bouleversant sur l'intelligence et l'humanité."),
            cur("Fahrenheit 451", "Ray Bradbury", "Science-Fiction", 1953, "fr", "Une société dystopique où les livres sont brûlés."),
            cur("1984", "George Orwell", "Science-Fiction", 1949, "fr", "Contre-utopie totalitaire et surveillance de masse."),
            cur("Le Meilleur des mondes", "Aldous Huxley", "Science-Fiction", 1932, "fr", "Une société future conditionnée par la technologie."),
            cur("Ubik", "Philip K. Dick", "Science-Fiction", 1969, "fr", "Réalité instable et intrigue paranoïaque."),
            cur("La Nuit des temps", "René Barjavel", "Science-Fiction", 1968, "fr", "Découverte d'une civilisation engloutie sous la glace."),
            cur("La Planète des singes", "Pierre Boulle", "Science-Fiction", 1963, "fr", "Un monde où les singes dominent les humains."),
            // Fantasy
            cur("Le Seigneur des anneaux", "J. R. R. Tolkien", "Fantasy", 1954, "fr", "Grande quête épique en Terre du Milieu."),
            cur("Bilbo le Hobbit", "J. R. R. Tolkien", "Fantasy", 1937, "fr", "L'aventure d'un hobbit face au dragon Smaug."),
            cur("La Horde du Contrevent", "Alain Damasio", "Fantasy", 2004, "fr", "Un groupe remonte un vent perpétuel jusqu'à sa source."),
            cur("Le Nom du vent", "Patrick Rothfuss", "Fantasy", 2007, "fr", "L'apprentissage légendaire du musicien et magicien Kvothe."),
            cur("L'Assassin royal", "Robin Hobb", "Fantasy", 1995, "fr", "Intrigues de cour et magie au château de Castelcerf."),
            cur("Les Mensonges de Locke Lamora", "Scott Lynch", "Fantasy", 2006, "fr", "Un génie du vol dans une cité inspirée de Venise."),
            // Policier & Thriller
            cur("Dix petits nègres", "Agatha Christie", "Policier & Thriller", 1939, "fr", "Dix invités isolés sur une île mystérieuse."),
            cur("Le Crime de l'Orient-Express", "Agatha Christie", "Policier & Thriller", 1934, "fr", "Enquête d'Hercule Poirot dans un train bloqué par la neige."),
            cur("Arsène Lupin, gentleman-cambrioleur", "Maurice Leblanc", "Policier & Thriller", 1907, "fr", "Les aventures du célèbre cambrioleur français."),
            cur("Le Chien des Baskerville", "Arthur Conan Doyle", "Policier & Thriller", 1902, "fr", "Sherlock Holmes enquête dans la lande anglaise."),
            cur("Le Nom de la rose", "Umberto Eco", "Policier & Thriller", 1980, "fr", "Meurtres mystérieux dans une abbaye médiévale."),
            cur("Chanson douce", "Leïla Slimani", "Policier & Thriller", 2016, "fr", "Un thriller psychologique glaçant et maîtrisé."),
            cur("Au revoir là-haut", "Pierre Lemaitre", "Policier & Thriller", 2013, "fr", "Arnaque magistrale dans la France d'après-guerre."),
            cur("Le Mystère de la chambre jaune", "Gaston Leroux", "Policier & Thriller", 1907, "fr", "Un classique incontournable de l'énigme policière."),
            // Aventure
            cur("Le Comte de Monte-Cristo", "Alexandre Dumas", "Aventure", 1844, "fr", "Vengeance implacable d'Edmond Dantès."),
            cur("Les Trois Mousquetaires", "Alexandre Dumas", "Aventure", 1844, "fr", "D'Artagnan et ses amis au service du roi."),
            cur("Vingt mille lieues sous les mers", "Jules Verne", "Aventure", 1870, "fr", "Expédition sous-marine avec le capitaine Nemo."),
            cur("L'Île mystérieuse", "Jules Verne", "Aventure", 1875, "fr", "Cinq naufragés survivent et inventent sur une île déserte."),
            cur("Le Tour du monde en quatre-vingts jours", "Jules Verne", "Aventure", 1872, "fr", "Le pari fou de Phileas Fogg."),
            cur("L'Île au trésor", "Robert Louis Stevenson", "Aventure", 1883, "fr", "Pirates, carte au trésor et aventures en mer."),
            cur("L'Appel de la forêt", "Jack London", "Aventure", 1903, "fr", "Le destin sauvage du chien Buck au Klondike."),
            // Classiques
            cur("Les Misérables", "Victor Hugo", "Classiques", 1862, "fr", "Le destin de Jean Valjean dans la France du XIXe siècle."),
            cur("Notre-Dame de Paris", "Victor Hugo", "Classiques", 1831, "fr", "Quasimodo et Esmeralda au cœur du Paris médiéval."),
            cur("Le Père Goriot", "Honoré de Balzac", "Classiques", 1835, "fr", "Amour paternel et ambitions parisiennes."),
            cur("Madame Bovary", "Gustave Flaubert", "Classiques", 1857, "fr", "Rêves romanesques et désillusions d'Emma Bovary."),
            cur("Germinal", "Émile Zola", "Classiques", 1885, "fr", "Lutte sociale dans les mines du Nord de la France."),
            cur("Le Rouge et le Noir", "Stendhal", "Classiques", 1830, "fr", "L'ascension et les passions de Julien Sorel."),
            cur("Bel-Ami", "Guy de Maupassant", "Classiques", 1885, "fr", "Ambition et journalisme dans le Paris de la Belle Époque."),
            cur("Cyrano de Bergerac", "Edmond Rostand", "Classiques", 1897, "fr", "Panache, poésie et amour impossible."),
            // Littérature
            cur("L'Étranger", "Albert Camus", "Littérature", 1942, "fr", "Un roman fondateur sur l'absurde et la condition humaine."),
            cur("La Peste", "Albert Camus", "Littérature", 1947, "fr", "Chronique d'une épidémie et solidarité humaine à Oran."),
            cur("Le Petit Prince", "Antoine de Saint-Exupéry", "Littérature", 1943, "fr", "Conte poétique et philosophique universel."),
            cur("La Vie devant soi", "Romain Gary", "Littérature", 1975, "fr", "Tendresse et humour dans le quartier de Belleville."),
            cur("Le Grand Meaulnes", "Alain-Fournier", "Littérature", 1913, "fr", "Un roman d'amitié et de rêves d'adolescence."),
            cur("Le Baron perché", "Italo Calvino", "Littérature", 1957, "fr", "Un jeune noble décide de vivre toute sa vie dans les arbres."),
            // Fantastique & Horreur
            cur("Dracula", "Bram Stoker", "Fantastique & Horreur", 1897, "fr", "Le mythe gothique du comte vampire."),
            cur("Frankenstein", "Mary Shelley", "Fantastique & Horreur", 1818, "fr", "La création tragique de Victor Frankenstein."),
            cur("Le Horla", "Guy de Maupassant", "Fantastique & Horreur", 1887, "fr", "Journal d'une présence invisible et inquiétante."),
            // Philosophie & Histoire
            cur("Candide", "Voltaire", "Philosophie", 1759, "fr", "Conte philosophique satirique sur l'optimisme."),
            cur("Pensées", "Blaise Pascal", "Philosophie", 1670, "fr", "Réflexions profondes sur la condition humaine."),
            cur("Mémoires d'Hadrien", "Marguerite Yourcenar", "Histoire", 1951, "fr", "Portrait magistral d'un empereur romain."),
            cur("Les Rois maudits", "Maurice Druon", "Histoire", 1955, "fr", "Fresque historique des Capétiens au XIVe siècle."),
            // Romance & Jeunesse
            cur("Orgueil et Préjugés", "Jane Austen", "Romance", 1813, "fr", "Ironie et sentiments entre Elizabeth Bennet et M. Darcy."),
            cur("Jane Eyre", "Charlotte Brontë", "Romance", 1847, "fr", "Indépendance et passion dans l'Angleterre victorienne."),
            cur("Voyage au centre de la Terre", "Jules Verne", "Jeunesse", 1864, "fr", "Descente extraordinaire vers les profondeurs du globe."),
        )

        private val CURATED_EN_BOOKS: List<CatalogClient.CatalogCandidate> = listOf(
            cur("Dune", "Frank Herbert", "Science-Fiction", 1965, "en", "Desert planet politics, ecology, and spice."),
            cur("Foundation", "Isaac Asimov", "Science-Fiction", 1951, "en", "Psychohistory and the fall of a galactic empire."),
            cur("1984", "George Orwell", "Science-Fiction", 1949, "en", "Dystopian surveillance and totalitarian control."),
            cur("Brave New World", "Aldous Huxley", "Science-Fiction", 1932, "en", "Conditioned society driven by pleasure and technology."),
            cur("The Hobbit", "J. R. R. Tolkien", "Fantasy", 1937, "en", "An unexpected journey to reclaim a dragon's hoard."),
            cur("Pride and Prejudice", "Jane Austen", "Romance", 1813, "en", "Wit, manners, and romance in Regency England."),
            cur("The Count of Monte Cristo", "Alexandre Dumas", "Aventure", 1844, "en", "A classic tale of betrayal and elaborate revenge."),
            cur("Treasure Island", "Robert Louis Stevenson", "Aventure", 1883, "en", "Pirates, maps, and sea adventure."),
            cur("The Hound of the Baskervilles", "Arthur Conan Doyle", "Policier & Thriller", 1902, "en", "Sherlock Holmes investigates a curse on the moor."),
            cur("Murder on the Orient Express", "Agatha Christie", "Policier & Thriller", 1934, "en", "Hercule Poirot solves a locked-train mystery."),
            cur("Frankenstein", "Mary Shelley", "Fantastique & Horreur", 1818, "en", "Gothic tale of scientific hubris and creation."),
            cur("Dracula", "Bram Stoker", "Fantastique & Horreur", 1897, "en", "Epistolary gothic vampire classic."),
            cur("The Great Gatsby", "F. Scott Fitzgerald", "Classiques", 1925, "en", "Wealth, ambition, and illusion in the Jazz Age."),
            cur("Jane Eyre", "Charlotte Brontë", "Romance", 1847, "en", "Resilience and romance in Victorian England."),
            cur("The Name of the Rose", "Umberto Eco", "Histoire", 1980, "en", "Mystery inside a medieval Italian abbey."),
        )

        private fun cur(
            title: String,
            author: String,
            genre: String,
            year: Int,
            language: String,
            description: String,
        ) = CatalogClient.CatalogCandidate(
            title = title,
            author = author,
            genres = listOf(genre),
            description = description,
            coverUrl = null,
            year = year,
            language = language,
        )

        private fun curatedCatalogFor(language: String): List<CatalogClient.CatalogCandidate> =
            if (language == "en") CURATED_EN_BOOKS else CURATED_FR_BOOKS

        internal fun detectBookLanguage(
            explicitLang: String?,
            title: String,
            description: String?,
        ): String {
            val clean = explicitLang?.take(2)?.lowercase()?.trim()
            if (clean == "fr" || clean == "en") return clean
            val sample = "$title ${description.orEmpty()}"
            if (FRENCH_ACCENT_REGEX.containsMatchIn(sample)) return "fr"
            val tokens = sample.lowercase().split(TOKEN_SPLIT_REGEX).filter { it.isNotBlank() }
            val frHits = tokens.count { it in FRENCH_WORDS }
            val enHits = tokens.count { it in ENGLISH_WORDS }
            return if (enHits > frHits + 1 && frHits == 0) "en" else "fr"
        }

        internal fun canonicalGenre(raw: String): String {
            val norm = normalizeKey(raw)
            return when {
                norm.contains("science fiction") || norm == "sf" || norm.contains("sci fi") ||
                    norm.contains("anticipation") || norm.contains("dystop") || norm.contains("cyberpunk") ||
                    norm.contains("space opera") -> "Science-Fiction"
                norm.contains("fantasy") || norm.contains("heroic") || norm.contains("merveilleux") ||
                    norm.contains("sword") -> "Fantasy"
                norm.contains("policier") || norm.contains("polar") || norm.contains("thriller") ||
                    norm.contains("crime") || norm.contains("mystery") || norm.contains("detective") ||
                    norm.contains("suspense") || norm.contains("noir") || norm.contains("espionnage") ||
                    norm.contains("enquete") -> "Policier & Thriller"
                norm.contains("horreur") || norm.contains("horror") || norm.contains("fantastique") ||
                    norm.contains("epouvante") || norm.contains("gothic") || norm.contains("gothique") -> "Fantastique & Horreur"
                norm.contains("aventure") || norm.contains("adventure") || norm.contains("action") -> "Aventure"
                norm.contains("classique") || norm.contains("classic") -> "Classiques"
                norm.contains("philosoph") || norm.contains("essai") || norm.contains("essay") -> "Philosophie"
                norm.contains("biograph") || norm.contains("memoir") || norm.contains("autobiograph") -> "Biographie"
                norm.contains("histoire") || norm.contains("history") || norm.contains("historique") ||
                    norm.contains("historical") -> "Histoire"
                norm.contains("romance") || norm.contains("amour") || norm.contains("sentimental") -> "Romance"
                norm.contains("jeunesse") || norm.contains("young adult") || norm.contains("juvenile") ||
                    norm.contains("children") || norm.contains("enfant") || norm.contains("ados") -> "Jeunesse"
                norm.contains("litterature") || norm.contains("literature") || norm.contains("fiction") ||
                    norm.contains("roman") || norm.contains("contemporary") -> "Littérature"
                else -> raw.trim()
            }
        }

        private fun genreSearchQuery(canonical: String, language: String): String {
            return if (language == "en") {
                when (canonical) {
                    "Science-Fiction" -> "science fiction novel"
                    "Fantasy" -> "fantasy novel"
                    "Policier & Thriller" -> "mystery thriller novel"
                    "Classiques" -> "classic novel"
                    "Aventure" -> "adventure novel"
                    "Fantastique & Horreur" -> "horror gothic novel"
                    "Histoire" -> "historical fiction novel"
                    "Philosophie" -> "philosophy classic"
                    "Romance" -> "romance novel"
                    "Biographie" -> "biography"
                    "Jeunesse" -> "young adult novel"
                    else -> "fiction novel"
                }
            } else {
                when (canonical) {
                    "Science-Fiction" -> "roman science fiction"
                    "Fantasy" -> "roman fantasy"
                    "Policier & Thriller" -> "roman policier thriller"
                    "Classiques" -> "roman classique français"
                    "Aventure" -> "roman aventure"
                    "Fantastique & Horreur" -> "roman fantastique horreur"
                    "Histoire" -> "roman historique"
                    "Philosophie" -> "philosophie classique"
                    "Romance" -> "roman romance"
                    "Biographie" -> "biographie"
                    "Jeunesse" -> "roman jeunesse"
                    else -> "roman littérature française"
                }
            }
        }

        fun cleanBaseTitle(rawTitle: String): String {
            var s = rawTitle.trim()
            if (s.isBlank()) return s
            s = s.replace(PAREN_SUFFIX_REGEX, " ")
            s = s.split(SUBTITLE_SPLIT_REGEX, limit = 2).first()
            return s.replace(Regex("\\s+"), " ").trim(' ', '-', ':', ',', ';', '.')
        }

        fun buildSearchQuery(title: String, author: String?): String {
            val base = cleanBaseTitle(title).ifBlank { title.trim() }
            val words = base.split(' ').filter { it.isNotBlank() }
            if (words.size >= 2 && base.length >= 10) {
                return base
            }
            val surname = author
                ?.split(',')
                ?.firstOrNull()
                ?.trim()
                ?.split(' ')
                ?.lastOrNull { it.length >= 2 }
                ?.trim(' ', '.')
            return listOfNotNull(base.takeIf { it.isNotBlank() }, surname).joinToString(" ").trim()
        }

        private fun isNoiseTitle(title: String): Boolean {
            val lower = title.lowercase()
            return NOISE_TITLE_PHRASES.any { lower.contains(it) }
        }

        internal fun looksEnglishTitle(title: String): Boolean {
            if (FRENCH_ACCENT_REGEX.containsMatchIn(title)) return false
            val tokens = title.lowercase().split(TOKEN_SPLIT_REGEX).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return false
            val frHits = tokens.count { it in FRENCH_WORDS }
            val enHits = tokens.count { it in ENGLISH_WORDS }
            return enHits >= 1 && frHits == 0
        }

        internal fun looksFrenchTitle(title: String): Boolean {
            if (FRENCH_ACCENT_REGEX.containsMatchIn(title)) return true
            val tokens = title.lowercase().split(TOKEN_SPLIT_REGEX).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return false
            val frHits = tokens.count { it in FRENCH_WORDS }
            val enHits = tokens.count { it in ENGLISH_WORDS }
            return frHits >= 1 && enHits == 0
        }

        internal fun bookAffinity(
            item: BookWithProgress,
            readingTimeMs: Long,
            nowMs: Long,
        ): Double {
            val book = item.book
            val progress = item.progress
            var weight = 1.0
            weight += when (book.rating) {
                5 -> 3.0
                4 -> 1.8
                3 -> 0.5
                1, 2 -> -1.8
                else -> 0.0
            }
            if (book.isFavorite) weight += 2.5
            if (progress?.completed == true || book.shelfStatus == ShelfStatus.FINISHED.name) {
                weight += 1.5
            } else if ((progress?.overallProgress ?: 0f) >= 0.2f || book.shelfStatus == ShelfStatus.READING.name) {
                weight += 0.8
            }
            val minutes = readingTimeMs / 60_000.0
            weight += min(1.5, minutes / 60.0)
            val lastTouch = book.lastOpenedAt ?: book.addedAt
            if (nowMs - lastTouch in 0..THIRTY_DAYS_MS && weight > 0.0) {
                weight *= 1.25
            }
            return weight
        }

        fun buildTasteProfile(
            books: List<BookWithProgress>,
            readingTimeMsByBook: Map<String, Long>,
            nowMs: Long = System.currentTimeMillis(),
            preferredLanguageOverride: String? = null,
        ): TasteProfile {
            val langOverride = preferredLanguageOverride?.lowercase()?.takeIf { it == "fr" || it == "en" }
            if (books.isEmpty()) {
                return TasteProfile(
                    authorWeights = emptyMap(),
                    authorDisplayNames = emptyMap(),
                    genreWeights = emptyMap(),
                    genreDisplayNames = emptyMap(),
                    keywordWeights = emptyMap(),
                    preferredLanguage = langOverride ?: "fr",
                    ownedNormalizedTitles = emptySet(),
                    ownedBaseTitles = emptySet(),
                    seedBookTitles = emptyList(),
                    isPersonalized = false,
                )
            }

            val authorWeights = mutableMapOf<String, Double>()
            val authorDisplay = mutableMapOf<String, String>()
            val genreWeights = mutableMapOf<String, Double>()
            val genreDisplay = mutableMapOf<String, String>()
            val keywordWeights = mutableMapOf<String, Double>()
            val langCounts = mutableMapOf<String, Double>()
            val ownedTitles = mutableSetOf<String>()
            val ownedBaseTitles = mutableSetOf<String>()
            val scoredBooks = mutableListOf<Pair<String, Double>>()

            for (item in books) {
                val book = item.book
                val affinity = bookAffinity(item, readingTimeMsByBook[book.id] ?: 0L, nowMs)
                val normTitle = ReleaseName.normalizeForMatch(book.title)
                if (normTitle.isNotBlank()) ownedTitles += normTitle
                val baseNorm = ReleaseName.normalizeForMatch(cleanBaseTitle(book.title))
                if (baseNorm.isNotBlank()) ownedBaseTitles += baseNorm
                scoredBooks += book.title to affinity

                val detectedLang = detectBookLanguage(book.language, book.title, book.description)
                langCounts[detectedLang] = (langCounts[detectedLang] ?: 0.0) + if (affinity > 0) affinity else 0.2

                book.author?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { author ->
                    val key = normalizeKey(author)
                    if (key.isNotBlank()) {
                        authorWeights[key] = (authorWeights[key] ?: 0.0) + affinity
                        authorDisplay.putIfAbsent(key, author)
                    }
                }

                extractGenres(book.genre).forEach { rawGenre ->
                    val canonical = canonicalGenre(rawGenre)
                    val key = normalizeKey(canonical)
                    if (key.isNotBlank()) {
                        genreWeights[key] = (genreWeights[key] ?: 0.0) + affinity
                        genreDisplay.putIfAbsent(key, canonical)
                    }
                }

                if (affinity > 0.0) {
                    val kwSource = listOfNotNull(book.title, book.description).joinToString(" ")
                    extractKeywords(kwSource).take(24).forEach { kw ->
                        keywordWeights[kw] = (keywordWeights[kw] ?: 0.0) + affinity
                    }
                }
            }

            val preferredLang = langOverride ?: langCounts.maxByOrNull { it.value }?.key ?: "fr"
            val seeds = scoredBooks
                .filter { it.second > 0.0 }
                .sortedByDescending { it.second }
                .take(2)
                .map { it.first }

            return TasteProfile(
                authorWeights = authorWeights,
                authorDisplayNames = authorDisplay,
                genreWeights = genreWeights,
                genreDisplayNames = genreDisplay,
                keywordWeights = keywordWeights,
                preferredLanguage = preferredLang,
                ownedNormalizedTitles = ownedTitles,
                ownedBaseTitles = ownedBaseTitles,
                seedBookTitles = seeds,
                isPersonalized = true,
            )
        }

        fun scoreAndRank(
            profile: TasteProfile,
            candidates: List<CatalogClient.CatalogCandidate>,
            maxItems: Int = 12,
            maxPerAuthor: Int = 2,
        ): List<BookRecommendation> {
            val maxAuthorAbs = profile.authorWeights.values.maxOfOrNull { abs(it) }?.takeIf { it > 0.0 } ?: 1.0
            val maxGenreAbs = profile.genreWeights.values.maxOfOrNull { abs(it) }?.takeIf { it > 0.0 } ?: 1.0
            val totalKwWeight = profile.keywordWeights.values.sum().takeIf { it > 0.0 } ?: 1.0

            val seenTitles = mutableSetOf<String>()
            val seenBaseTitles = mutableSetOf<String>()
            val scored = mutableListOf<BookRecommendation>()

            for (c in candidates) {
                val rawTitle = c.title.trim()
                if (rawTitle.isBlank() || isNoiseTitle(rawTitle)) continue

                // Strict language filtering
                val candLang = c.language?.take(2)?.lowercase()?.trim()
                if (!candLang.isNullOrBlank() && candLang != profile.preferredLanguage) continue
                if (candLang.isNullOrBlank()) {
                    if (profile.preferredLanguage == "fr" && looksEnglishTitle(rawTitle)) continue
                    if (profile.preferredLanguage == "en" && looksFrenchTitle(rawTitle)) continue
                }

                val normTitle = ReleaseName.normalizeForMatch(rawTitle)
                val baseTitle = cleanBaseTitle(rawTitle)
                val normBase = ReleaseName.normalizeForMatch(baseTitle)
                if (normTitle.isBlank() ||
                    normTitle in profile.ownedNormalizedTitles ||
                    (normBase.isNotBlank() && normBase in profile.ownedBaseTitles) ||
                    normTitle in seenTitles ||
                    (normBase.isNotBlank() && normBase in seenBaseTitles)
                ) {
                    continue
                }
                seenTitles += normTitle
                if (normBase.isNotBlank()) seenBaseTitles += normBase

                var authorScore = 0.0
                var bestAuthorMatch: Pair<String, Double>? = null
                c.author?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { author ->
                    val key = normalizeKey(author)
                    val w = profile.authorWeights[key] ?: 0.0
                    if (w != 0.0) {
                        val normW = (w / maxAuthorAbs).coerceIn(-1.0, 1.0)
                        if (abs(normW) > abs(authorScore)) {
                            authorScore = normW
                        }
                        if (normW > 0.0 && (bestAuthorMatch == null || normW > bestAuthorMatch!!.second)) {
                            bestAuthorMatch = (profile.authorDisplayNames[key] ?: author) to normW
                        }
                    }
                }

                var genreScore = 0.0
                var bestGenreMatch: Pair<String, Double>? = null
                val canonicalGenres = c.genres.flatMap { extractGenres(it) }.map { canonicalGenre(it) }.distinct()
                canonicalGenres.forEach { canonical ->
                    val key = normalizeKey(canonical)
                    val w = profile.genreWeights[key] ?: 0.0
                    if (w != 0.0) {
                        val normW = (w / maxGenreAbs).coerceIn(-1.0, 1.0)
                        if (normW > genreScore) genreScore = normW
                        if (normW > 0.0 && (bestGenreMatch == null || normW > bestGenreMatch!!.second)) {
                            bestGenreMatch = (profile.genreDisplayNames[key] ?: canonical) to normW
                        }
                    }
                }

                val kwOverlap = if (profile.keywordWeights.isNotEmpty()) {
                    val kw = extractKeywords(listOfNotNull(rawTitle, c.description).joinToString(" "))
                    val matched = kw.sumOf { profile.keywordWeights[it] ?: 0.0 }
                    (matched / totalKwWeight * 4.0).coerceIn(0.0, 1.0)
                } else 0.0

                val langBonus = if (candLang == profile.preferredLanguage) 1.0 else 0.0
                val coverBonus = if (!c.coverUrl.isNullOrBlank()) 0.6 else 0.0
                val descBonus = if (!c.description.isNullOrBlank()) 0.4 else 0.0

                val totalScore = (4.0 * authorScore) + (3.0 * genreScore) + (2.2 * kwOverlap) + langBonus + coverBonus + descBonus

                val reason = when {
                    !profile.isPersonalized -> "Classique incontournable"
                    bestAuthorMatch != null && (4.0 * bestAuthorMatch!!.second) >= (3.0 * (bestGenreMatch?.second ?: 0.0)) ->
                        "Parce que vous aimez ${bestAuthorMatch!!.first}"
                    bestGenreMatch != null -> "Genre apprécié : ${bestGenreMatch!!.first}"
                    kwOverlap >= 0.15 -> "Proche de vos lectures"
                    else -> "Découverte recommandée"
                }

                scored += BookRecommendation(
                    title = rawTitle,
                    author = c.author,
                    genre = canonicalGenres.firstOrNull(),
                    description = c.description,
                    coverUrl = c.coverUrl,
                    year = c.year,
                    language = candLang ?: profile.preferredLanguage,
                    score = totalScore,
                    reason = reason,
                    searchQuery = buildSearchQuery(rawTitle, c.author),
                )
            }

            // Diversity re-ranking: limit books per author
            val authorCounts = mutableMapOf<String, Int>()
            val result = mutableListOf<BookRecommendation>()
            for (rec in scored.sortedByDescending { it.score }) {
                val authorKey = rec.author?.split(',')?.firstOrNull()?.let { normalizeKey(it) }.orEmpty()
                if (authorKey.isNotBlank()) {
                    val count = authorCounts[authorKey] ?: 0
                    if (count >= maxPerAuthor) continue
                    authorCounts[authorKey] = count + 1
                }
                result += rec
                if (result.size >= maxItems) break
            }
            return result
        }

        private fun normalizeKey(raw: String): String =
            ReleaseName.normalizeForMatch(raw)

        private fun extractGenres(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(GENRE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
        }

        private fun extractKeywords(text: String): Set<String> {
            if (text.isBlank()) return emptySet()
            return text.lowercase()
                .split(TOKEN_SPLIT_REGEX)
                .filter { it.length >= 4 && it !in STOP_WORDS && !it.all { ch -> ch.isDigit() } }
                .toSet()
        }
    }
}
