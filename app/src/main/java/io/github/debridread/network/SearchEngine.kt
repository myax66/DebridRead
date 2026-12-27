package io.github.debridread.network

import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.ReleaseName
import io.github.debridread.domain.ResolverItem
import io.github.debridread.domain.SearchItem
import io.github.debridread.domain.SearchPage
import io.github.debridread.domain.SearchProgress
import io.github.debridread.domain.SearchSourceProgress
import io.github.debridread.domain.SearchSourceState
import io.github.debridread.domain.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runs configured ebook sources concurrently with progressive status and cover enrichment. */
class SearchEngine(
    private val config: StandaloneConfig,
    private val http: DirectTransport = DirectHttp,
    private val registry: MagnetRegistryStore = InMemoryMagnetRegistry,
    private val catalog: CatalogClient = CatalogClient(http),
    private val enrichMetadata: Boolean = true,
) {
    suspend fun search(
        query: String,
        languageOverride: String? = null,
        formatOverride: EbookFormat? = null,
        cachedOnly: Boolean = false,
        onProgress: suspend (SearchProgress) -> Unit = {},
    ): SearchPage = coroutineScope {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotBlank()) { "Saisissez un titre ou un auteur." }
        val activeLang = languageOverride ?: config.languageFilter
        val preferredFmt = formatOverride?.extension ?: config.preferredFormat

        val lock = Mutex()
        val sourceStates = linkedMapOf<String, SearchSourceProgress>()
        val collected = mutableListOf<SearchItem>()
        val warnings = mutableListOf<String>()
        val enrichedMap = mutableMapOf<String, SearchItem>()
        val enrichJobs = mutableListOf<kotlinx.coroutines.Job>()
        val scheduled = mutableSetOf<String>()
        var readyHashes: Set<String> = emptySet()

        val activeIndexers = config.effectiveIndexers()
        if (config.gutendexEnabled) sourceStates["Project Gutenberg"] = SearchSourceProgress("Project Gutenberg")
        activeIndexers.forEach { sourceStates[it.name] = SearchSourceProgress(it.name) }
        if (config.jackettEnabled && config.jackettUrl.isNotBlank() && config.jackettApiKey.isNotBlank()) {
            sourceStates["Jackett"] = SearchSourceProgress("Jackett")
        }
        if (config.prowlarrEnabled && config.prowlarrUrl.isNotBlank() && config.prowlarrApiKey.isNotBlank()) {
            sourceStates["Prowlarr"] = SearchSourceProgress("Prowlarr")
        }

        fun buildSnapshot(): SearchPage {
            val maxBytes = config.maxSizeMb.toLong() * 1024L * 1024L
            val tagged = collected.map { item ->
                val enriched = enrichedMap[item.id] ?: item
                val isCached = item.sourceType == SourceType.GUTENDEX ||
                    (item.infoHash != null && item.infoHash.lowercase() in readyHashes)
                enriched.copy(cached = isCached)
            }
            val filtered = tagged.filter { item ->
                if (cachedOnly && !item.cached) return@filter false
                if (item.sizeBytes != null && item.sizeBytes > maxBytes) return@filter false
                if (formatOverride != null && item.format != formatOverride) return@filter false
                if (activeLang.isNotBlank() && !item.language.isNullOrBlank() && item.language != activeLang) {
                    return@filter false
                }
                true
            }
            val deduped = deduplicate(filtered)
            val sorted = deduped.sortedWith(
                compareByDescending<SearchItem> { it.cached }
                    .thenByDescending { preferredFmt.isNotEmpty() && it.format.extension.equals(preferredFmt, true) }
                    .thenByDescending { it.format == EbookFormat.EPUB }
                    .thenByDescending { it.sourceType == SourceType.GUTENDEX }
                    .thenByDescending { it.seeders },
            )
            return SearchPage(
                results = sorted.take(250),
                partial = warnings.isNotEmpty(),
                warnings = warnings.toList(),
            )
        }

        suspend fun publish(finished: Boolean = false): SearchPage {
            val page = buildSnapshot()
            val list = sourceStates.values.toMutableList()
            if (enrichMetadata && page.results.isNotEmpty()) {
                val withCovers = page.results.count { !it.coverUrl.isNullOrBlank() }
                list += SearchSourceProgress(
                    name = "Couvertures",
                    state = if (finished) SearchSourceState.Complete else SearchSourceState.Pending,
                    count = withCovers,
                )
            }
            onProgress(SearchProgress(page, list, finished))
            return page
        }

        suspend fun ingest(sourceName: String, items: List<SearchItem>) {
            lock.withLock {
                collected += items
                sourceStates[sourceName] = SearchSourceProgress(sourceName, SearchSourceState.Complete, items.size)
                if (enrichMetadata) {
                    items.take(30).forEach { item ->
                        if (scheduled.add(item.id) && (item.coverUrl.isNullOrBlank() || item.author.isNullOrBlank())) {
                            enrichJobs += launch {
                                val enriched = try {
                                    catalog.enrich(item)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (fatal: VirtualMachineError) {
                                    throw fatal
                                } catch (_: Throwable) {
                                    item
                                }
                                lock.withLock {
                                    enrichedMap[item.id] = enriched
                                    publish(finished = false)
                                }
                            }
                        }
                    }
                }
                publish(finished = false)
            }
        }

        suspend fun markFailed(sourceName: String, error: Throwable) {
            lock.withLock {
                val message = error.message ?: "Source indisponible"
                warnings += "$sourceName : $message"
                sourceStates[sourceName] = SearchSourceProgress(sourceName, SearchSourceState.Failed, message = message)
                publish(finished = false)
            }
        }

        val tasks = mutableListOf(
            async {
                if (config.hasAllDebrid) {
                    try {
                        val hashes = AllDebridClient(config.allDebridApiKey, http, registry).readyHashes()
                        lock.withLock {
                            readyHashes = hashes
                            publish(finished = false)
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (fatal: VirtualMachineError) {
                        throw fatal
                    } catch (e: Throwable) {
                        lock.withLock {
                            warnings += "Cache AllDebrid indisponible : ${e.message ?: "erreur"}"
                        }
                    }
                }
            },
        )

        if (config.gutendexEnabled) {
            tasks += async {
                try {
                    val items = GutendexClient(http).search(cleanQuery, activeLang)
                    ingest("Project Gutenberg", items)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (fatal: VirtualMachineError) {
                    throw fatal
                } catch (e: Throwable) {
                    markFailed("Project Gutenberg", e)
                }
            }
        }

        activeIndexers.forEach { indexer ->
            tasks += async {
                try {
                    val gate = synchronized(indexerGates) {
                        indexerGates.getOrPut(indexer.id) { RequestGate(indexer.delayMs) }
                    }
                    val items = gate.run { queryTorznab(indexer, cleanQuery) }
                    ingest(indexer.name, items)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (fatal: VirtualMachineError) {
                    throw fatal
                } catch (e: Throwable) {
                    markFailed(indexer.name, e)
                }
            }
        }

        if (config.jackettEnabled && config.jackettUrl.isNotBlank() && config.jackettApiKey.isNotBlank()) {
            tasks += async {
                try {
                    val items = queryJackett(cleanQuery)
                    ingest("Jackett", items)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (fatal: VirtualMachineError) {
                    throw fatal
                } catch (e: Throwable) {
                    markFailed("Jackett", e)
                }
            }
        }

        if (config.prowlarrEnabled && config.prowlarrUrl.isNotBlank() && config.prowlarrApiKey.isNotBlank()) {
            tasks += async {
                try {
                    val items = queryProwlarr(cleanQuery)
                    ingest("Prowlarr", items)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (fatal: VirtualMachineError) {
                    throw fatal
                } catch (e: Throwable) {
                    markFailed("Prowlarr", e)
                }
            }
        }

        tasks.awaitAll()
        enrichJobs.joinAll()

        lock.withLock {
            publish(finished = true)
        }
    }

    suspend fun testIndexer(indexer: TorznabIndexerConfig): Int {
        StandaloneConfig.validateIndexer(indexer)
        val params = buildList {
            add("apikey" to indexer.apiKey)
            add("t" to "search")
            add("q" to "test")
            if (indexer.categories.isNotBlank()) add("cat" to indexer.categories)
            add("limit" to "5")
        }
        val base = indexer.url.trimEnd('?', '&')
        val sep = if (base.contains('?')) "&" else "?"
        val resp = http.execute(
            DirectRequest(
                "$base$sep${queryParams(params)}",
                mapOf("Accept" to "application/rss+xml, application/xml, application/json"),
            ),
        ).requireSuccess(indexer.name)
        return TorznabParser.parseTorznab(resp.text(), indexer.name).size
    }

    private suspend fun queryTorznab(indexer: TorznabIndexerConfig, query: String): List<SearchItem> {
        val params = buildList {
            add("apikey" to indexer.apiKey)
            add("t" to "search")
            add("q" to query)
            if (indexer.categories.isNotBlank()) add("cat" to indexer.categories)
            add("limit" to "40")
            add("offset" to "0")
        }
        val base = indexer.url.trimEnd('?', '&')
        val sep = if (base.contains('?')) "&" else "?"
        val resp = http.execute(
            DirectRequest(
                "$base$sep${queryParams(params)}",
                mapOf("Accept" to "application/rss+xml, application/xml, application/json"),
            ),
        ).requireSuccess(indexer.name)
        val parsed = TorznabParser.parseTorznab(resp.text(), indexer.name)
        return parsed.map { toSearchItem(it, defaultLanguage = indexer.language.takeIf { l -> l.isNotBlank() }) }
    }

    private suspend fun queryJackett(query: String): List<SearchItem> {
        val params = buildList {
            add("apikey" to config.jackettApiKey)
            add("Query" to query)
            config.jackettCategories.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach {
                add("Category[]" to it)
            }
        }
        val url = "${config.jackettUrl.trimEnd('/')}/api/v2.0/indexers/all/results?${queryParams(params)}"
        val resp = http.execute(DirectRequest(url)).requireSuccess("Jackett")
        return TorznabParser.parseJackett(resp.text()).map { toSearchItem(it) }
    }

    private suspend fun queryProwlarr(query: String): List<SearchItem> {
        val params = buildList {
            add("query" to query)
            add("type" to "search")
            config.prowlarrCategories.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach {
                add("categories" to it)
            }
        }
        val url = "${config.prowlarrUrl.trimEnd('/')}/api/v1/search?${queryParams(params)}"
        val resp = http.execute(
            DirectRequest(url, headers = mapOf("X-Api-Key" to config.prowlarrApiKey)),
        ).requireSuccess("Prowlarr")
        return TorznabParser.parseProwlarr(resp.text()).map { toSearchItem(it) }
    }

    private fun toSearchItem(raw: TorrentResult, defaultLanguage: String? = null): SearchItem {
        val parsed = ReleaseName.parse(raw.title, declaredLanguage = raw.language)
        val finalLanguage = parsed.language ?: defaultLanguage
        val resolver = ResolverItem(
            hash = raw.infoHash,
            magnet = raw.magnet,
            torrentUrl = raw.torrentUrl,
            name = raw.title,
            format = parsed.format.extension.takeIf { it.isNotBlank() },
            size = raw.sizeBytes.takeIf { it > 0L },
            sourceName = raw.tracker,
            author = parsed.author,
            language = finalLanguage,
        )
        return SearchItem(
            id = resolver.encode(),
            title = parsed.title,
            author = parsed.author,
            releaseName = raw.title,
            format = parsed.format,
            sizeBytes = raw.sizeBytes.takeIf { it > 0L },
            sizeText = raw.sizeBytes.takeIf { it > 0L }?.let(FormatUtils::fileSizeLabel),
            language = finalLanguage,
            sourceName = raw.tracker,
            sourceType = SourceType.ALLDEBRID,
            seeders = raw.seeders,
            infoHash = raw.infoHash,
            resolver = resolver,
        )
    }

    private fun deduplicate(items: List<SearchItem>): List<SearchItem> {
        val seenIds = mutableSetOf<String>()
        val seenHashes = mutableSetOf<String>()
        val seenDirect = mutableSetOf<String>()
        val result = mutableListOf<SearchItem>()
        for (item in items) {
            if (!seenIds.add(item.id)) continue
            val h = item.infoHash?.lowercase()
            if (h != null) {
                if (seenHashes.add(h)) result += item
            } else {
                val key = "${item.sourceName}:${ReleaseName.normalizeForMatch(item.title)}:${item.format.name}"
                if (seenDirect.add(key)) result += item
            }
        }
        return result
    }

    companion object {
        private val indexerGates = mutableMapOf<String, RequestGate>()
    }
}
