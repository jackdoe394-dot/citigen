package com.citigen.reader.data.scientific

import android.content.Context
import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.data.research.ResearchResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class SearchStatusSummary(
    val answered: Int,
    val timedOut: Int,
    val failed: Int,
) {
    fun format(): String = buildList {
        add("$answered source${if (answered == 1) "" else "s"} answered")
        if (timedOut > 0) add("$timedOut timed out")
        if (failed > 0) add("$failed failed")
    }.joinToString(" · ")
}

/**
 * Searches free scientific, scholarly and archival catalogs and downloads
 * direct PDFs. No Retrofit is needed: the app's cancellable OkHttp bridge is
 * shared with the public-book, dictionary and TinyModel downloaders.
 */
class ScientificArticlesRepository(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val papersDir = ScientificStorage.papersDir(context)

    fun getDownloadedPaperFile(articleId: String): File {
        val safeName = articleId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        return File(papersDir, "$safeName.pdf")
    }

    fun isDownloaded(articleId: String): Boolean {
        val file = getDownloadedPaperFile(articleId)
        return file.isFile && file.length() > 1_024L
    }

    fun deleteDownloadedPaper(articleId: String): Boolean {
        val file = getDownloadedPaperFile(articleId)
        return !file.exists() || file.delete()
    }

    fun listDownloadedPapers(): List<File> =
        papersDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("pdf", ignoreCase = true) && it.length() > 1_024L }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    suspend fun search(
        query: String,
        source: ScientificSource = ScientificSource.ALL,
        searchType: ScientificSearchType = ScientificSearchType.ALL,
        perSourceLimit: Int = 8,
        openAlexApiKey: String? = null,
        europeanaApiKey: String? = null,
        semanticScholarApiKey: String? = null,
        coreApiKey: String? = null,
        dplaApiKey: String? = null,
        nasaAdsToken: String? = null,
        smithsonianApiKey: String? = null,
        troveApiKey: String? = null,
        scopusApiKey: String? = null,
        lensApiToken: String? = null,
        curatedOnly: Boolean = false,
    ): Result<List<ScientificArticle>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val limit = perSourceLimit.coerceIn(1, 20)
            val keys = ScientificSearchKeys(
                openAlexApiKey = openAlexApiKey,
                europeanaApiKey = europeanaApiKey,
                semanticScholarApiKey = semanticScholarApiKey,
                coreApiKey = coreApiKey,
                dplaApiKey = dplaApiKey,
                nasaAdsToken = nasaAdsToken,
                smithsonianApiKey = smithsonianApiKey,
                troveApiKey = troveApiKey,
                scopusApiKey = scopusApiKey,
                lensApiToken = lensApiToken,
            )
            val found = if (source == ScientificSource.ALL) {
                searchSourcesInternal(
                    query = trimmed,
                    sources = defaultSources(),
                    searchType = searchType,
                    limit = limit,
                    keys = keys,
                    curatedOnly = curatedOnly,
                    onPartial = null,
                    onStatusSummary = null,
                )
            } else {
                searchOne(
                    source = source,
                    query = trimmed,
                    searchType = searchType,
                    limit = limit,
                    keys = keys,
                    curatedOnly = curatedOnly,
                )
            }
            val deduped = ScientificArticleDeduper.dedupe(articles = found, query = trimmed)
            val enriched = runCatching {
                UnpaywallEnricher.enrich(articles = deduped, mailto = MAILTO)
            }.getOrDefault(deduped)
            ScientificArticleDeduper.dedupe(articles = enriched, query = trimmed)
        }
    }

    /**
     * Searches exactly the databases the research filters selected. Results are
     * returned one source at a time through [onPartial] so the list fills in
     * while slower catalogs are still answering, then deduplicated together.
     */
    suspend fun searchSelected(
        query: String,
        sources: Collection<ScientificSource>,
        searchType: ScientificSearchType = ScientificSearchType.ALL,
        perSourceLimit: Int = 8,
        keys: ScientificSearchKeys = ScientificSearchKeys(),
        curatedOnly: Boolean = false,
        webResources: Collection<ResearchResource> = emptyList(),
        fallbackResources: Collection<ResearchResource> = emptyList(),
        deepGitHub: Boolean = false,
        onPartial: ((ScientificSource, List<ScientificArticle>) -> Unit)? = null,
        onWebPartial: ((ResearchResource, List<ScientificArticle>) -> Unit)? = null,
        onStatusSummary: ((SearchStatusSummary) -> Unit)? = null,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        pdfOnly: Boolean = false,
        preset: SubjectPreset = SubjectPreset.GENERAL,
        page: Int = 1,
        subFilter: PresetSubFilter? = null,
        taxonomyNode: ScienceTaxonomyNode? = null,
    ): Result<List<ScientificArticle>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val limit = perSourceLimit.coerceIn(1, 20)
            WebSearchBridge.configure(keys.webSearchEndpoint, keys.webSearchApiKey)
            val apiSearch = async {
                searchSourcesInternal(
                    query = trimmed,
                    sources = sources,
                    searchType = searchType,
                    limit = limit,
                    keys = keys,
                    curatedOnly = curatedOnly,
                    onPartial = onPartial,
                    onStatusSummary = onStatusSummary,
                    window = window,
                    feedMode = feedMode,
                    pdfOnly = pdfOnly,
                    preset = preset, page = page, subFilter = subFilter, taxonomyNode = taxonomyNode,
                )
            }
            val webSearch = async {
                runCatching {
                    WebSearchBridge.search(
                        query = trimmed,
                        resources = webResources,
                        limit = limit.coerceAtMost(6),
                        siteScoped = false,
                        onPartial = onWebPartial,
                    )
                }.getOrDefault(emptyList())
            }
            val apiResults = apiSearch.await()
            val missingSources = sources.filter { source ->
                source != ScientificSource.ALL &&
                    (
                        source in BEST_EFFORT_SOURCES ||
                            sourceNeedsWebFallback(source, keys)
                        ) &&
                    apiResults.none { article ->
                        article.source == source || source in article.additionalSources
                    }
            }.toSet()
            val fallback = fallbackResources.filter { it.apiSource in missingSources }
            val fallbackResults = if (fallback.isEmpty()) {
                emptyList()
            } else {
                runCatching {
                    WebSearchBridge.search(
                        query = trimmed,
                        resources = fallback,
                        limit = limit.coerceAtMost(4),
                        siteScoped = false,
                        onPartial = onWebPartial,
                    )
                }.getOrDefault(emptyList())
            }
            val deduped = ScientificArticleDeduper.dedupe(
                articles = apiResults + webSearch.await() + fallbackResults,
                query = trimmed,
            )
            val enriched = runCatching {
                UnpaywallEnricher.enrich(articles = deduped, mailto = MAILTO)
            }.getOrDefault(deduped)
            ScientificArticleDeduper.dedupe(
                articles = enriched,
                query = trimmed,
                window = window,
                pdfOnly = pdfOnly,
                feedMode = feedMode,
            )
        }
    }

    /**
     * Subject-routed smart search across APIs + web directory resources with
     * DirectIdentifier fast-path, PublicationWindow filtering, PDF-only toggle,
     * FeedMode sorting, and bounded in-memory caching.
     */
    suspend fun searchSmart(
        query: String,
        preset: SubjectPreset = SubjectPreset.GENERAL,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        pdfOnly: Boolean = false,
        expandAll: Boolean = false,
        searchType: ScientificSearchType = ScientificSearchType.ALL,
        perSourceLimit: Int = 8,
        keys: ScientificSearchKeys = ScientificSearchKeys(),
        curatedOnly: Boolean = false,
        allDirectoryResources: List<ResearchResource> = emptyList(),
        onPartial: ((ScientificSource, List<ScientificArticle>) -> Unit)? = null,
        onWebPartial: ((ResearchResource, List<ScientificArticle>) -> Unit)? = null,
        onStatusSummary: ((SearchStatusSummary) -> Unit)? = null,
        page: Int = 1,
        subFilter: PresetSubFilter? = null,
        taxonomyNode: ScienceTaxonomyNode? = null,
    ): Result<List<ScientificArticle>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val cacheKey = ScientificSearchCache.buildKey("$trimmedert{}s=${subFilter?.id}|t=${taxonomyNode?.id}ert{}p=$page", preset, window, expandAll, searchType)
            ScientificSearchCache.get(cacheKey)?.let { cached ->
                return@runCatching ScientificArticleDeduper.dedupe(
                    articles = cached,
                    query = trimmed,
                    window = window,
                    pdfOnly = pdfOnly,
                    feedMode = feedMode,
                )
            }
            val plan = ScientificSubjectRouter.resolvePlan(trimmed, preset, window, expandAll, null, subFilter, taxonomyNode)
            val webSubs = taxonomyNode?.citigenWebSubjects?.takeIf { it.isNotEmpty() } ?: subFilter?.webSubjects.orEmpty()
            val webHits = if (page == 1 && plan.directIdentifier == null && allDirectoryResources.isNotEmpty()) {
                val matched = ScientificSubjectRouter.matchingWebResources(taxonomyNode?.preset ?: subFilter?.preset ?: preset, allDirectoryResources, window, expandAll)
                val scoped = if (webSubs.isEmpty()) matched else matched.filter { r -> r.subjects.any { it in webSubs } }.ifEmpty { matched }
                val civDirect = ScientificSubjectRouter.matchingArchivesForQuery(trimmed, allDirectoryResources, limit = 20)
                (civDirect + scoped).distinctBy { it.id }
            } else emptyList()
            val raw = searchSelected(
                query = trimmed,
                sources = plan.apiSources,
                searchType = searchType,
                perSourceLimit = perSourceLimit,
                keys = keys,
                curatedOnly = curatedOnly,
                webResources = webHits,
                fallbackResources = allDirectoryResources,
                onPartial = onPartial,
                onWebPartial = onWebPartial,
                onStatusSummary = onStatusSummary,
                window = window,
                feedMode = feedMode,
                pdfOnly = pdfOnly,
                preset = preset, page = page, subFilter = subFilter, taxonomyNode = taxonomyNode,
            ).getOrThrow()
            ScientificSearchCache.put(cacheKey, raw)
            ScientificArticleDeduper.dedupe(
                articles = raw,
                query = trimmed,
                window = window,
                pdfOnly = pdfOnly,
                feedMode = feedMode,
            )
        }
    }

    /** Didakt-style Hot (weekly) / Popular (monthly) trending arXiv feed via Hugging Face Daily Papers. */
    suspend fun fetchTrendingPapers(
        feedMode: FeedMode = FeedMode.HOT,
        maxResults: Int = 20,
    ): Result<List<ScientificArticle>> = withContext(Dispatchers.IO) {
        runCatching {
            val hfJson = httpGetJson(DidaktProviders.buildDailyPapersUrl(feedMode), "HF Daily Papers")
            val ids = DidaktProviders.parseDailyPaperArxivIds(hfJson, maxResults)
            if (ids.isEmpty()) return@runCatching emptyList()
            val atomUrl = "https://export.arxiv.org/api/query?id_list=${encode(ids.joinToString(","))}"
            val xml = httpGet(atomUrl, "arXiv")
            val doc = Jsoup.parse(xml, "https://arxiv.org", Parser.xmlParser())
            val byId = HashMap<String, ScientificArticle>()
            for (entry in doc.select("entry")) {
                val rawId = entry.selectFirst("id")?.text().orEmpty()
                val arxivId = rawId.substringAfterLast("/abs/").substringAfterLast("/").substringBefore('v')
                val title = entry.selectFirst("title")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (arxivId.isBlank() || title.isBlank()) continue
                val authors = entry.select("author name").map { it.text().trim() }.filter { it.isNotEmpty() }
                val summary = entry.selectFirst("summary")?.text()?.replace(Regex("\\s+"), " ")?.trim()
                val published = entry.selectFirst("published")?.text()?.take(4)
                val pdf = entry.select("link[title=pdf]").attr("href").ifBlank { null }
                    ?.replace("http://", "https://")
                    ?: "https://arxiv.org/pdf/$arxivId.pdf"
                byId[arxivId] = ScientificArticle(
                    id = "arxiv_$arxivId",
                    title = title,
                    authors = authors,
                    abstractText = summary,
                    year = published,
                    source = ScientificSource.ARXIV,
                    pdfUrl = pdf,
                    landingUrl = rawId.replace("http://", "https://").ifBlank { "https://arxiv.org/abs/$arxivId" },
                    journal = "arXiv (HF Trending)",
                )
            }
            ids.mapNotNull { byId[it] }
        }
    }

    fun defaultSources(): List<ScientificSource> =
        ScientificSource.entries.filter {
            it != ScientificSource.ALL && it != ScientificSource.WEB_SEARCH
        }

    private suspend fun searchSourcesInternal(
        query: String,
        sources: Collection<ScientificSource>,
        searchType: ScientificSearchType,
        limit: Int,
        keys: ScientificSearchKeys,
        curatedOnly: Boolean,
        onPartial: ((ScientificSource, List<ScientificArticle>) -> Unit)?,
        onStatusSummary: ((SearchStatusSummary) -> Unit)?,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        pdfOnly: Boolean = false,
        preset: SubjectPreset = SubjectPreset.GENERAL,
        page: Int = 1,
        subFilter: PresetSubFilter? = null,
        taxonomyNode: ScienceTaxonomyNode? = null,
    ): List<ScientificArticle> = coroutineScope {
        val semaphore = Semaphore(10)
        val unique = sources.filter { it != ScientificSource.ALL }.distinct()
        val answered = AtomicInteger(0)
        val timedOut = AtomicInteger(0)
        val failed = AtomicInteger(0)

        val results = unique.map { source ->
            async {
                semaphore.withPermit {
                    val found = try {
                        val response = withTimeoutOrNull(sourceTimeoutMillis(source)) {
                            searchOne(
                                source, query, searchType, limit, keys, curatedOnly, window, feedMode, pdfOnly, preset, page, subFilter, taxonomyNode,
                            )
                        }
                        if (response == null) {
                            timedOut.incrementAndGet()
                            emptyList()
                        } else {
                            answered.incrementAndGet()
                            response
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        failed.incrementAndGet()
                        emptyList()
                    }
                    onPartial?.invoke(source, found)
                    found
                }
            }
        }.awaitAll().flatten()

        onStatusSummary?.invoke(
            SearchStatusSummary(
                answered = answered.get(),
                timedOut = timedOut.get(),
                failed = failed.get(),
            ),
        )
        results
    }

    private suspend fun searchOne(
        source: ScientificSource,
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        keys: ScientificSearchKeys,
        curatedOnly: Boolean,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        pdfOnly: Boolean = false,
        preset: SubjectPreset = SubjectPreset.GENERAL,
        page: Int = 1,
        subFilter: PresetSubFilter? = null,
        taxonomyNode: ScienceTaxonomyNode? = null,
    ): List<ScientificArticle> = when (source) {
        ScientificSource.ARXIV -> searchArxiv(query, searchType, limit, page, taxonomyNode?.arxivCategories?.takeIf { it.isNotEmpty() } ?: subFilter?.arxivCategories.orEmpty())
        ScientificSource.EUROPE_PMC -> searchEuropePmc(query, searchType, limit, window, feedMode, page, taxonomyNode?.epmcPhrases.orEmpty())
        ScientificSource.DOAJ -> searchDoaj(query, searchType, limit, page, taxonomyNode?.doajTerms.orEmpty())
        ScientificSource.PUBMED -> searchPubMed(query, searchType, limit, page)
        ScientificSource.OPENALEX ->
            searchOpenAlex(query, searchType, limit, keys.openAlexApiKey, curatedOnly, window, pdfOnly, page, taxonomyNode?.openAlexFilter)
        ScientificSource.CROSSREF -> searchCrossref(query, searchType, limit, window, feedMode, page)
        ScientificSource.OPENAIRE -> searchOpenAire(query, searchType, limit, page)
        ScientificSource.OPENEDITION -> searchOpenEdition(query, searchType, limit)
        ScientificSource.EUROPEANA ->
            searchEuropeana(query, searchType, limit, keys.europeanaApiKey)
        ScientificSource.SEMANTIC_SCHOLAR ->
            searchSemanticScholar(query, searchType, limit, keys.semanticScholarApiKey, page)
        ScientificSource.CORE -> searchCore(query, searchType, limit, keys.coreApiKey)
        ScientificSource.ERIC -> searchEric(query, searchType, limit)
        ScientificSource.DPLA -> searchDpla(query, searchType, limit, keys.dplaApiKey)
        ScientificSource.ZENODO -> searchZenodo(query, searchType, limit, page)
        ScientificSource.PUBCHEM -> searchPubChem(query, searchType, limit)
        ScientificSource.NASA_ADS ->
            searchNasaAds(query, searchType, limit, keys.nasaAdsToken)
        ScientificSource.FEDERAL_REGISTER ->
            searchFederalRegister(query, searchType, limit)
        ScientificSource.PRIMARY_SOURCES ->
            PrimarySourceCatalog.search(query, searchType, limit)
        ScientificSource.SEFARIA -> searchSefaria(query, searchType, limit)
        ScientificSource.GUTENBERG -> searchGutenberg(query, searchType, limit)
        ScientificSource.MET_MUSEUM -> searchMetMuseum(query, searchType, limit)
        ScientificSource.LIBRARY_OF_CONGRESS ->
            searchLibraryOfCongress(query, searchType, limit)
        ScientificSource.PLEIADES -> searchPleiades(query, searchType, limit)
        ScientificSource.CHINESE_TEXT -> searchChineseText(query, searchType, limit)
        ScientificSource.SMITHSONIAN ->
            searchSmithsonian(query, searchType, limit, keys.smithsonianApiKey)
        ScientificSource.TROVE -> searchTrove(query, searchType, limit, keys.troveApiKey)
        ScientificSource.OPEN_CONTEXT -> searchOpenContext(query, searchType, limit)
        ScientificSource.TDAR -> searchTdar(query, searchType, limit)
        ScientificSource.PAPYRI -> searchPapyri(query, searchType, limit)
        ScientificSource.ORACC -> searchOracc(query, searchType, limit)
        ScientificSource.CDLI -> searchCdli(query, searchType, limit)
        ScientificSource.CLINICAL_TRIALS -> searchClinicalTrials(query, searchType, limit)
        ScientificSource.BIORXIV_MEDRXIV ->
            searchBioRxivMedRxiv(query, searchType, limit)
        ScientificSource.GBIF -> searchGbif(query, limit)
        ScientificSource.CATALOGUE_OF_LIFE -> searchCatalogueOfLife(query, limit)
        ScientificSource.SCHOLARPEDIA -> searchScholarpedia(query, limit)
        ScientificSource.CHRONICLING_AMERICA -> searchChroniclingAmerica(query, limit)
        ScientificSource.GWOSC -> searchGwosc(query, limit)
        ScientificSource.SCOPUS ->
            searchScopus(query, searchType, limit, keys.scopusApiKey)
        ScientificSource.LENS -> searchLens(query, limit, keys.lensApiToken)
        ScientificSource.HAL -> DidaktProviders.parseHal(httpGetJson(DidaktProviders.buildHalUrl(query, searchType, limit, window, pdfOnly, feedMode, preset, page = page, halDomainsOverride = taxonomyNode?.halDomains?.takeIf { it.isNotEmpty() } ?: subFilter?.halDomains.orEmpty()), "HAL"))
        ScientificSource.OSTI -> DidaktProviders.parseOsti(httpGetJson(DidaktProviders.buildOstiUrl(query, limit, window, page = page), "OSTI.gov"))
        ScientificSource.USGS -> DidaktProviders.parseUsgs(httpGetJson(DidaktProviders.buildUsgsUrl(query, limit, window, page = page), "USGS"))
        ScientificSource.PSYARXIV -> DidaktProviders.parsePsyArxiv(httpGetJson(DidaktProviders.buildPsyArxivUrl(query, limit, window, feedMode, page = page, subjectIds = taxonomyNode?.psyarxivSubjects.orEmpty()), "PsyArXiv"))
        ScientificSource.ELIFE -> DidaktProviders.parseElife(httpGetJson(DidaktProviders.buildElifeUrl(query, limit, window, feedMode, page = page, subjects = taxonomyNode?.elifeSubjects.orEmpty()), "eLife"))
        ScientificSource.WORLD_BANK -> DidaktProviders.parseWorldBank(httpGetJson(DidaktProviders.buildWorldBankUrl(query, limit, window, page = page), "World Bank"))
        ScientificSource.WEB_SEARCH -> emptyList()
        ScientificSource.ALL -> emptyList()
    }

    private fun sourceNeedsWebFallback(
        source: ScientificSource,
        keys: ScientificSearchKeys,
    ): Boolean = when (source) {
        ScientificSource.EUROPEANA -> keys.europeanaApiKey.isNullOrBlank()
        ScientificSource.SEMANTIC_SCHOLAR -> keys.semanticScholarApiKey.isNullOrBlank()
        ScientificSource.NASA_ADS -> keys.nasaAdsToken.isNullOrBlank()
        ScientificSource.SMITHSONIAN -> keys.smithsonianApiKey.isNullOrBlank()
        ScientificSource.TROVE -> keys.troveApiKey.isNullOrBlank()
        ScientificSource.SCOPUS -> keys.scopusApiKey.isNullOrBlank()
        ScientificSource.LENS -> keys.lensApiToken.isNullOrBlank()
        else -> false
    }

    private fun sourceTimeoutMillis(source: ScientificSource): Long = when (source) {
        ScientificSource.MET_MUSEUM, ScientificSource.SMITHSONIAN -> 30_000L
        ScientificSource.WEB_SEARCH -> 15_000L
        ScientificSource.CLINICAL_TRIALS,
        ScientificSource.SCHOLARPEDIA,
        ScientificSource.CHRONICLING_AMERICA,
        ScientificSource.SCOPUS,
        ScientificSource.LENS,
        -> 30_000L
        else -> 20_000L
    }

    suspend fun downloadPdf(
        article: ScientificArticle,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val url = article.pdfUrl?.takeIf { it.isNotBlank() }
                ?: error("This source only provides a web page. Use the Web button to read it.")
            val contentType = runCatching { PublicBookHttp.headContentType(url) }.getOrNull()
            if (!contentType.isNullOrBlank() &&
                !contentType.contains("pdf", ignoreCase = true) &&
                contentType.contains("html", ignoreCase = true)
            ) {
                error("This link opens an HTML article page. Use the Web button to read it.")
            }

            val target = getDownloadedPaperFile(article.id)
            if (isDownloaded(article.id)) return@runCatching target
            if (target.exists() && !target.delete()) error("Could not replace an older download")

            val downloaded = PublicBookHttp.download(url, target, onProgress = onProgress)
            if (!looksLikePdf(downloaded)) {
                downloaded.delete()
                error("The source returned a web page instead of a PDF. Use the Web button to read it.")
            }
            downloaded
        }
    }

    /**
     * Expands one paper into its OpenAlex references and citing works.
     * Used by the "Citation Graph" action on a result card.
     */
    suspend fun snowball(
        article: ScientificArticle,
        limitPerDirection: Int = 15,
        openAlexApiKey: String? = null,
    ): Result<SnowballResult> = withContext(Dispatchers.IO) {
        runCatching {
            val headers = openAlexApiKey?.trim()?.takeIf { it.isNotBlank() }
                ?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()

            val seedUrl = when {
                article.id.startsWith("oa_") ->
                    "https://api.openalex.org/works/${article.id.removePrefix("oa_")}" +
                        "?mailto=${encode(MAILTO)}"
                else -> normaliseDoi(article.doi)?.let {
                    "https://api.openalex.org/works/https://doi.org/$it" +
                        "?mailto=${encode(MAILTO)}"
                }
            } ?: error("Citation snowballing requires a DOI or an OpenAlex record.")

            val seedWork = json.parseToJsonElement(httpGet(seedUrl, "OpenAlex", headers)).jsonObject
            val referencedIds = seedWork["referenced_works"]?.jsonArray.orEmpty()
                .mapNotNull {
                    runCatching { it.jsonPrimitive.content.substringAfterLast("/") }.getOrNull()
                }
                .filter { it.startsWith("W") }
                .take(limitPerDirection)
            val citedByBaseUrl = seedWork.text("cited_by_api_url")

            coroutineScope {
                val refs = async {
                    if (referencedIds.isEmpty()) return@async emptyList()
                    val url = "https://api.openalex.org/works?filter=" +
                        encode("openalex_id:${referencedIds.joinToString("|")}") +
                        "&per-page=$limitPerDirection&sort=cited_by_count:desc" +
                        "&mailto=${encode(MAILTO)}"
                    fetchOpenAlexWorks(url, headers)
                }
                val citedBy = async {
                    if (citedByBaseUrl.isNullOrBlank()) return@async emptyList()
                    val sep = if (citedByBaseUrl.contains("?")) "&" else "?"
                    val url = "$citedByBaseUrl${sep}per-page=$limitPerDirection" +
                        "&sort=cited_by_count:desc&mailto=${encode(MAILTO)}"
                    fetchOpenAlexWorks(url, headers)
                }
                SnowballResult(
                    sourceArticle = article,
                    references = ScientificArticleDeduper.dedupe(refs.await()),
                    citedBy = ScientificArticleDeduper.dedupe(citedBy.await()),
                )
            }
        }
    }

    private suspend fun fetchOpenAlexWorks(
        url: String,
        headers: Map<String, String>,
    ): List<ScientificArticle> {
        val root = runCatching {
            json.parseToJsonElement(httpGet(url, "OpenAlex", headers)).jsonObject
        }.getOrNull() ?: return emptyList()

        return root["results"]?.jsonArray.orEmpty().mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id")?.substringAfterLast("/") ?: return@mapNotNull null
            val title = obj.text("title")?.trim() ?: return@mapNotNull null
            val location = listOfNotNull(
                runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull(),
                runCatching { obj["primary_location"]?.jsonObject }.getOrNull(),
            ).firstOrNull { it.text("pdf_url")?.isNotBlank() == true }
                ?: runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull()

            ScientificArticle(
                id = "oa_$id",
                title = title,
                authors = obj["authorships"]?.jsonArray.orEmpty().mapNotNull {
                    runCatching {
                        it.jsonObject["author"]?.jsonObject?.text("display_name")
                    }.getOrNull()
                }.filter { it.isNotBlank() },
                year = obj.text("publication_year"),
                source = ScientificSource.OPENALEX,
                pdfUrl = location?.text("pdf_url"),
                landingUrl = location?.text("landing_page_url")
                    ?: runCatching {
                        obj["open_access"]?.jsonObject?.text("oa_url")
                    }.getOrNull(),
                doi = normaliseDoi(obj.text("doi")),
                journal = location?.get("source")
                    ?.runCatching { jsonObject }?.getOrNull()?.text("display_name"),
            )
        }
    }


    private suspend fun searchCrossref(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        page: Int = 1,
    ): List<ScientificArticle> {
        val paramName = when (searchType) {
            ScientificSearchType.TITLE -> "query.title"
            ScientificSearchType.AUTHOR -> "query.author"
            ScientificSearchType.SUBJECT -> "query.container-title"
            ScientificSearchType.ALL -> "query"
        }
        val crFilters = buildList { window.fromIsoDate()?.let { add("from-pub-date:$it") }; window.toIsoDate()?.let { add("until-pub-date:$it") } }
        val crFilterQ = if (crFilters.isNotEmpty()) "&filter=${encode(crFilters.joinToString(","))}" else ""
        val crSort = if (feedMode == FeedMode.RECENT) "published" else "relevance"
        val url = "https://api.crossref.org/works?$paramName=${encode(query)}$crFilterQ&rows=$limit&offset=${(page.coerceAtLeast(1) - 1) * limit}&sort=$crSort&order=desc&mailto=${encode(MAILTO)}"
        val headers = mapOf("User-Agent" to "CITIGEN/1.0 (mailto:$MAILTO)")
        val root = runCatching { json.parseToJsonElement(httpGet(url, "Crossref", headers)).jsonObject }.getOrNull() ?: return emptyList()
        val items = root["message"]?.jsonObject?.get("items")?.jsonArray.orEmpty()
        return items.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj["title"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val doi = normaliseDoi(obj.text("DOI"))
            val authors = obj["author"]?.jsonArray.orEmpty().mapNotNull { a ->
                val ao = runCatching { a.jsonObject }.getOrNull() ?: return@mapNotNull null
                listOfNotNull(ao.text("given"), ao.text("family")).joinToString(" ").trim().takeIf { it.isNotBlank() }
            }
            val year = obj["published"]?.jsonObject?.get("date-parts")?.jsonArray?.firstOrNull()?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
                ?: obj["created"]?.jsonObject?.get("date-parts")?.jsonArray?.firstOrNull()?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
            val abstractClean = obj.text("abstract")?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
            val pdfUrl = obj["link"]?.jsonArray.orEmpty().firstNotNullOfOrNull { linkEl ->
                val lo = runCatching { linkEl.jsonObject }.getOrNull() ?: return@firstNotNullOfOrNull null
                val linkUrl = lo.text("URL")
                if (linkUrl != null && (lo.text("content-type").orEmpty().contains("pdf", true) || linkUrl.endsWith(".pdf", true))) linkUrl else null
            }
            ScientificArticle(
                id = "cr_${(doi ?: title).hashCode()}", title = title, authors = authors, abstractText = abstractClean,
                year = year, source = ScientificSource.CROSSREF, pdfUrl = pdfUrl,
                landingUrl = obj.text("URL") ?: doi?.let { "https://doi.org/$it" }, doi = doi,
                journal = obj["container-title"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private suspend fun searchOpenAire(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        page: Int = 1,
    ): List<ScientificArticle> {
        val paramName = when (searchType) {
            ScientificSearchType.TITLE -> "title"
            ScientificSearchType.AUTHOR -> "author"
            else -> "keywords"
        }
        val url = "https://api.openaire.eu/search/publications?format=json&$paramName=${encode(query)}&size=$limit&page=${page.coerceAtLeast(1)}"
        val headers = mapOf("Accept" to "application/json", "User-Agent" to "CITIGEN/1.0")
        val root = runCatching { json.parseToJsonElement(httpGet(url, "OpenAIRE", headers)).jsonObject }.getOrNull() ?: return emptyList()
        val results = root["response"]?.jsonObject?.get("results")?.jsonObject?.get("result")?.jsonArray.orEmpty()
        return results.mapNotNull { item ->
            val entity = runCatching { item.jsonObject["metadata"]?.jsonObject?.get("oaf:entity")?.jsonObject?.get("oaf:result")?.jsonObject }.getOrNull() ?: return@mapNotNull null
            fun ext(el: JsonElement?): String? = when (el) {
                is JsonPrimitive -> el.contentOrNull
                is JsonObject -> el["$"]?.jsonPrimitive?.contentOrNull ?: el["content"]?.jsonPrimitive?.contentOrNull
                is JsonArray -> el.firstNotNullOfOrNull { ext(it) }
                else -> null
            }
            val title = ext(entity["title"])?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = when (val c = entity["creator"]) {
                is JsonArray -> c.mapNotNull { ext(it)?.trim() }.filter { it.isNotBlank() }
                else -> listOfNotNull(ext(c)?.trim()).filter { it.isNotBlank() }
            }
            val abs = ext(entity["description"])?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
            val year = ext(entity["dateofacceptance"])?.take(4)?.takeIf { it.all(Char::isDigit) }
            val doi = when (val p = entity["pid"]) {
                is JsonArray -> p.firstNotNullOfOrNull { x -> runCatching { x.jsonObject }.getOrNull()?.takeIf { it["@classid"]?.jsonPrimitive?.contentOrNull == "doi" }?.let { normaliseDoi(ext(it)) } }
                is JsonObject -> if (p["@classid"]?.jsonPrimitive?.contentOrNull == "doi") normaliseDoi(ext(p)) else null
                else -> null
            }
            val inst = when (val i = entity["children"]?.jsonObject?.get("instance")) {
                is JsonArray -> i.firstOrNull()?.jsonObject
                is JsonObject -> i.jsonObject
                else -> null
            }
            val landing = when (val w = inst?.get("webresource")) {
                is JsonArray -> w.firstNotNullOfOrNull { ext(it.jsonObject["url"]) }
                is JsonObject -> ext(w["url"])
                else -> null
            } ?: doi?.let { "https://doi.org/$it" }
            ScientificArticle(
                id = "openaire_${(doi ?: title).hashCode()}", title = title, authors = authors, abstractText = abs,
                year = year, source = ScientificSource.OPENAIRE, pdfUrl = landing?.takeIf { it.endsWith(".pdf", true) },
                landingUrl = landing, doi = doi, journal = ext(entity["publisher"]),
            )
        }
    }

    private suspend fun searchArxiv(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        page: Int = 1, arxivCategories: List<String> = emptyList(),
    ): List<ScientificArticle> {
        val baseArxiv = BooleanQueryParser.toArxiv(query, searchType)
        val arxivQuery = if (arxivCategories.isEmpty()) baseArxiv else "($baseArxiv) AND (${arxivCategories.joinToString(" OR ") { "cat:$it" }})"
        val url = "https://export.arxiv.org/api/query" +
            "?search_query=${encode(arxivQuery)}&start=${(page.coerceAtLeast(1) - 1) * limit}&max_results=$limit"
        val headers = mapOf(
            "User-Agent" to PublicBookHttp.USER_AGENT,
            "Accept" to "application/atom+xml,application/xml;q=0.9,*/*;q=0.8",
        )

        val direct = withTimeoutOrNull(10_000L) {
            runCatching {
                val doc = Jsoup.parse(httpGet(url, "arXiv", headers), "", Parser.xmlParser())
                doc.select("entry").mapNotNull { entry ->
                    val rawId = entry.selectFirst("id")?.text().orEmpty().trim()
                    val arxivId = rawId.substringAfterLast("/abs/", rawId)
                        .ifBlank { return@mapNotNull null }
                    val title = entry.selectFirst("title")?.text().orEmpty()
                        .replace(Regex("\\s+"), " ").trim()
                        .ifBlank { return@mapNotNull null }
                    val pdfUrl = entry.selectFirst("link[title=pdf]")?.attr("href")
                        ?.takeIf { it.isNotBlank() }
                        ?.replace("http://", "https://")
                        ?: "https://arxiv.org/pdf/$arxivId.pdf"
                    ScientificArticle(
                        id = "arxiv_$arxivId",
                        title = title,
                        authors = entry.select("author > name").eachText()
                            .map { it.trim() }.filter { it.isNotEmpty() },
                        abstractText = entry.selectFirst("summary")?.text()
                            ?.replace(Regex("\\s+"), " ")?.trim(),
                        year = entry.selectFirst("published")?.text()?.trim()?.take(4),
                        source = ScientificSource.ARXIV,
                        pdfUrl = pdfUrl,
                        landingUrl = rawId.replace("http://", "https://").ifBlank { null },
                    )
                }
            }.getOrNull()
        }
        if (!direct.isNullOrEmpty()) return direct

        // Fallback to OpenAlex's arXiv repository index when export.arxiv.org stalls
        val oaUrl = "https://api.openalex.org/works" +
            "?search=${encode(query)}" +
            "&filter=${encode("primary_location.source.id:S4306400194")}" +
            "&per-page=$limit&page=${page.coerceAtLeast(1)}&mailto=${encode(MAILTO)}"
        return fetchOpenAlexWorks(
            url = oaUrl,
            headers = mapOf("User-Agent" to PublicBookHttp.USER_AGENT, "Accept" to "application/json"),
        ).map { it.copy(source = ScientificSource.ARXIV, journal = "arXiv") }
    }

    private suspend fun searchEuropePmc(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        page: Int = 1, epmcPhrases: List<String> = emptyList(),
    ): List<ScientificArticle> {
        val epmcQuery = BooleanQueryParser.toEuropePmc(query, searchType)
        // Always use resultType=lite to avoid heavy full-XML/MeSH serialization timeouts
        val epmcSub = if (epmcPhrases.isEmpty()) "" else " AND (${epmcPhrases.take(4).joinToString(" OR ") { "\"$it\"" }})"
        val url = "https://www.ebi.ac.uk/europepmc/webservices/rest/search" +
            "?query=${encode("($epmcQuery)$epmcSub AND OPEN_ACCESS:Y" + (if (window.isActive) " AND FIRST_PDATE:[${window.fromIsoDate() ?: "*"} TO ${window.toIsoDate() ?: "*"}]" else ""))}" +
            (if (feedMode == FeedMode.RECENT) "&sort=P_PDATE_D%20desc" else "") +
            "&resultType=lite&format=json&pageSize=$limit&page=${page.coerceAtLeast(1)}"
        val root = json.parseToJsonElement(httpGetJson(url, "Europe PMC")).jsonObject
        val results = root["resultList"]?.jsonObject?.get("result")?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val pmcid = obj.text("pmcid")
            val id = pmcid ?: obj.text("id") ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.removeSuffix(".")
                ?: return@mapNotNull null
            ScientificArticle(
                id = "epmc_$id",
                title = title,
                authors = obj.text("authorString")?.split(",")
                    ?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                abstractText = obj.text("abstractText")?.replace(Regex("<[^>]+>"), ""),
                year = obj.text("pubYear"),
                source = ScientificSource.EUROPE_PMC,
                pdfUrl = pmcid?.let {
                    "https://europepmc.org/backend/ptpmcrender.fcgi?accid=$it&blobtype=pdf"
                },
                landingUrl = pmcid?.let { "https://europepmc.org/article/PMC/$it" },
                doi = normaliseDoi(obj.text("doi")),
                journal = obj.text("journalTitle"),
            )
        }
    }

    private suspend fun searchDoaj(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        page: Int = 1, doajTerms: List<String> = emptyList(),
    ): List<ScientificArticle> {
        val safe = query.replace("\"", "")
        val fieldQuery = when (searchType) {
            ScientificSearchType.TITLE -> "bibjson.title:\"$safe\""
            ScientificSearchType.AUTHOR -> "bibjson.author.name:\"$safe\""
            ScientificSearchType.SUBJECT -> "bibjson.subjects.subject:\"$safe\""
            ScientificSearchType.ALL -> safe
        }
        val doajQ = if (doajTerms.isEmpty()) fieldQuery else "($fieldQuery) AND (${doajTerms.take(3).joinToString(" OR ") { "\"$it\"" }})"
        val url = "https://doaj.org/api/search/articles/${encode(doajQ)}" +
            "?page=${page.coerceAtLeast(1)}&pageSize=$limit"
        val root = json.parseToJsonElement(httpGet(url, "DOAJ")).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj.text("id") ?: return@mapNotNull null
            val bib = runCatching { obj["bibjson"]?.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = bib.text("title")?.trim() ?: return@mapNotNull null
            val authors = bib["author"]?.jsonArray.orEmpty().mapNotNull { author ->
                runCatching { author.jsonObject.text("name") }.getOrNull()
            }.filter { it.isNotBlank() }
            val links = bib["link"]?.jsonArray.orEmpty().mapNotNull { link ->
                runCatching { link.jsonObject }.getOrNull()
            }
            val pdfUrl = links.firstNotNullOfOrNull { link ->
                val linkUrl = link.text("url") ?: return@firstNotNullOfOrNull null
                val isPdf = linkUrl.endsWith(".pdf", ignoreCase = true) ||
                    link.text("content_type")?.contains("pdf", ignoreCase = true) == true
                linkUrl.takeIf { isPdf }
            }
            val landingUrl = links.firstNotNullOfOrNull { link ->
                val linkUrl = link.text("url") ?: return@firstNotNullOfOrNull null
                val isFulltext = link.text("type")?.equals("fulltext", ignoreCase = true) == true ||
                    link.text("content_type")?.contains("pdf", ignoreCase = true) == true
                linkUrl.takeIf { isFulltext }
            } ?: pdfUrl
            val doi = bib["identifier"]?.jsonArray.orEmpty().firstNotNullOfOrNull { identifier ->
                val holder = runCatching { identifier.jsonObject }.getOrNull() ?: return@firstNotNullOfOrNull null
                holder.text("value")?.takeIf {
                    holder.text("type")?.equals("doi", ignoreCase = true) == true
                } ?: holder.text("id")?.takeIf {
                    holder.text("type")?.equals("doi", ignoreCase = true) == true
                }
            }
            ScientificArticle(
                id = "doaj_$id",
                title = title,
                authors = authors,
                abstractText = bib.text("abstract"),
                year = bib.text("year"),
                source = ScientificSource.DOAJ,
                pdfUrl = pdfUrl,
                landingUrl = landingUrl,
                doi = normaliseDoi(doi),
                journal = runCatching { bib["journal"]?.jsonObject?.text("title") }.getOrNull(),
            )
        }
    }

    private suspend fun searchPubMed(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        page: Int = 1,
    ): List<ScientificArticle> {
        val safe = query.replace("\"", "")
        val fieldQuery = when (searchType) {
            ScientificSearchType.TITLE -> "$safe[Title]"
            ScientificSearchType.AUTHOR -> "$safe[Author]"
            ScientificSearchType.SUBJECT -> "$safe[Subject]"
            ScientificSearchType.ALL -> safe
        }
        val encoded = encode("$fieldQuery AND free full text[filter]")
        val searchUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi" +
            "?db=pubmed&term=$encoded&retmax=$limit&retstart=${(page.coerceAtLeast(1) - 1) * limit}&retmode=json"
        val searchRoot = json.parseToJsonElement(httpGet(searchUrl, "PubMed")).jsonObject
        val ids = searchRoot["esearchresult"]?.jsonObject?.get("idlist")?.jsonArray
            ?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            .orEmpty()
        if (ids.isEmpty()) return emptyList()

        val summaryUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi" +
            "?db=pubmed&id=${ids.joinToString(",")}&retmode=json"
        val summaryRoot = json.parseToJsonElement(httpGet(summaryUrl, "PubMed"))
            .jsonObject["result"]?.jsonObject ?: return emptyList()

        return ids.mapNotNull { pmid ->
            val rec = summaryRoot[pmid]?.runCatching { jsonObject }?.getOrNull() ?: return@mapNotNull null
            val title = rec.text("title")?.trim()?.removeSuffix(".") ?: return@mapNotNull null
            val idTypes = rec["articleids"]?.jsonArray.orEmpty().mapNotNull { idItem ->
                runCatching { idItem.jsonObject }.getOrNull()
            }
            val pmcId = idTypes.firstNotNullOfOrNull { item ->
                item.text("value")?.takeIf {
                    item.text("idtype")?.equals("pmc", ignoreCase = true) == true
                }
            }
            val doi = idTypes.firstNotNullOfOrNull { item ->
                item.text("value")?.takeIf {
                    item.text("idtype")?.equals("doi", ignoreCase = true) == true
                }
            }
            ScientificArticle(
                id = "pubmed_$pmid",
                title = title,
                authors = rec["authors"]?.jsonArray.orEmpty().mapNotNull { author ->
                    runCatching { author.jsonObject.text("name") }.getOrNull()
                }.filter { it.isNotBlank() },
                year = rec.text("pubdate")?.take(4),
                source = ScientificSource.PUBMED,
                pdfUrl = pmcId?.let {
                    "https://europepmc.org/backend/ptpmcrender.fcgi?accid=$it&blobtype=pdf"
                },
                landingUrl = "https://pubmed.ncbi.nlm.nih.gov/$pmid/",
                doi = normaliseDoi(doi),
                journal = rec.text("fulljournalname") ?: rec.text("source"),
            )
        }
    }

    private suspend fun searchOpenAlex(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
        curatedOnly: Boolean,
        window: PublicationWindow = PublicationWindow.AnyTime,
        pdfOnly: Boolean = false,
        page: Int = 1, topicFilter: String? = null,
    ): List<ScientificArticle> {
        val filters = mutableListOf("is_oa:true")
        if (pdfOnly) filters += "has_fulltext:true"
        topicFilter?.let { filters += it }
        window.fromIsoDate()?.let { filters += "from_publication_date:$it" }
        window.toIsoDate()?.let { filters += "to_publication_date:$it" }
        if (curatedOnly) {
            filters += "primary_location.source.issn:${CURATED_ISSNS.joinToString("|")}"
        }
        var searchParam = ""
        val oaQuery = BooleanQueryParser.toOpenAlex(query)
        when (searchType) {
            ScientificSearchType.ALL -> searchParam = "&search=${encode(oaQuery)}"
            ScientificSearchType.TITLE -> filters += "title.search:$oaQuery"
            ScientificSearchType.AUTHOR -> filters += "raw_author_name.search:$oaQuery"
            ScientificSearchType.SUBJECT -> filters += "default.search:$oaQuery"
        }
        val headers = apiKey?.trim()?.takeIf { it.isNotBlank() }
            ?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
        val url = "https://api.openalex.org/works" +
            "?filter=${encode(filters.joinToString(","))}" +
            "&per-page=$limit&mailto=${encode(MAILTO)}$searchParam"
        val root = json.parseToJsonElement(httpGet(url, "OpenAlex", headers)).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id")?.substringAfterLast("/") ?: return@mapNotNull null
            val title = obj.text("title")?.trim() ?: return@mapNotNull null
            val location = listOfNotNull(
                runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull(),
                runCatching { obj["primary_location"]?.jsonObject }.getOrNull(),
            ).firstOrNull { it.text("pdf_url")?.isNotBlank() == true }
                ?: runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull()
            val pdfUrl = location?.text("pdf_url")
            val landingUrl = location?.text("landing_page_url")
                ?: runCatching { obj["open_access"]?.jsonObject?.text("oa_url") }.getOrNull()
            val authors = obj["authorships"]?.jsonArray.orEmpty().mapNotNull { authorship ->
                runCatching {
                    authorship.jsonObject["author"]?.jsonObject?.text("display_name")
                }.getOrNull()
            }.filter { it.isNotBlank() }
            val journal = location?.get("source")?.runCatching { jsonObject }?.getOrNull()
                ?.text("display_name")
            ScientificArticle(
                id = "oa_$id",
                title = title,
                authors = authors,
                year = obj.text("publication_year"),
                source = ScientificSource.OPENALEX,
                pdfUrl = pdfUrl,
                landingUrl = landingUrl,
                doi = normaliseDoi(obj.text("doi")),
                journal = journal,
            )
        }
    }

    private suspend fun searchOpenEdition(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val url = "https://oai.openedition.org/" +
            "?verb=ListRecords&metadataPrefix=oai_dc&set=journals"
        val doc = Jsoup.parse(httpGet(url, "OpenEdition OAI-PMH"), "", Parser.xmlParser())
        val needle = query.lowercase(Locale.ROOT)
        return doc.getElementsByTag("record").mapNotNull { record ->
            val title = record.getElementsByTag("dc:title").first()?.text()?.trim()
                ?: return@mapNotNull null
            val identifiers = record.getElementsByTag("dc:identifier").eachText()
                .map { it.trim() }.filter { it.isNotBlank() }
            val landingUrl = identifiers.firstOrNull { it.startsWith("http", ignoreCase = true) }
            val doi = identifiers.firstNotNullOfOrNull { normaliseDoi(it) }
            val authors = record.getElementsByTag("dc:creator").eachText()
                .map { it.trim() }.filter { it.isNotBlank() }
            val description = record.getElementsByTag("dc:description").first()?.text()?.trim()
            val subjects = record.getElementsByTag("dc:subject").eachText()
            val date = record.getElementsByTag("dc:date").first()?.text()?.trim()
            val searchable = listOfNotNull(title, description, authors.joinToString(" "), subjects.joinToString(" "))
                .joinToString(" ").lowercase(Locale.ROOT)
            val matches = when (searchType) {
                ScientificSearchType.TITLE -> title.lowercase(Locale.ROOT).contains(needle)
                ScientificSearchType.AUTHOR -> authors.joinToString(" ").lowercase(Locale.ROOT).contains(needle)
                ScientificSearchType.SUBJECT -> subjects.joinToString(" ").lowercase(Locale.ROOT)
                    .ifBlank { description.orEmpty() }.lowercase(Locale.ROOT).contains(needle)
                ScientificSearchType.ALL -> needle.split(Regex("\\s+")).all { searchable.contains(it) }
            }
            if (!matches) return@mapNotNull null
            ScientificArticle(
                id = "oe_" + record.getElementsByTag("header").first()
                    ?.getElementsByTag("identifier")?.first()?.text().orEmpty().hashCode(),
                title = title,
                authors = authors,
                abstractText = description,
                year = date?.take(4),
                source = ScientificSource.OPENEDITION,
                pdfUrl = identifiers.firstOrNull { it.endsWith(".pdf", ignoreCase = true) },
                landingUrl = landingUrl,
                doi = doi,
                journal = record.getElementsByTag("dc:publisher").first()?.text()?.trim(),
            )
        }.take(limit)
    }

    private suspend fun searchSemanticScholar(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
        page: Int = 1,
    ): List<ScientificArticle> {
        val headers = apiKey?.trim()?.takeIf { it.isNotBlank() }
            ?.let { mapOf("x-api-key" to it) }.orEmpty()
        val url = "https://api.semanticscholar.org/graph/v1/paper/search" +
            "?query=${encode(query)}" +
            "&limit=${limit.coerceIn(1, 100)}&offset=${(page.coerceAtLeast(1) - 1) * limit}" +
            "&fields=paperId,title,abstract,year,authors,citationCount,url,isOpenAccess,openAccessPdf,externalIds" +
            "&openAccessPdf="
        val root = json.parseToJsonElement(httpGet(url, "Semantic Scholar", headers)).jsonObject
        val data = root["data"]?.jsonArray ?: return emptyList()
        return data.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("paperId")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = obj["authors"]?.jsonArray.orEmpty().mapNotNull { author ->
                runCatching { author.jsonObject.text("name") }.getOrNull()
            }.filter { it.isNotBlank() }
            val pdfUrl = obj["openAccessPdf"]?.runCatching { jsonObject }?.getOrNull()?.text("url")
            val landingUrl = obj.text("url")
            val externalIds = runCatching { obj["externalIds"]?.jsonObject }.getOrNull()
            val doi = normaliseDoi(externalIds?.text("DOI"))
            ScientificArticle(
                id = "ss_$id",
                title = title,
                authors = authors,
                year = obj["year"]?.jsonPrimitive?.contentOrNull,
                source = ScientificSource.SEMANTIC_SCHOLAR,
                pdfUrl = pdfUrl,
                landingUrl = landingUrl,
                doi = doi,
                journal = null,
                abstractText = obj.text("abstract"),
            )
        }
    }

    private suspend fun searchCore(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "https://api.core.ac.uk/v3/search/works" +
            "?q=${encode(query)}&limit=${limit.coerceIn(1, 50)}"
        val root = json.parseToJsonElement(
            httpGet(url, "CORE", mapOf("Authorization" to "Bearer $key")),
        ).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = obj["authors"]?.jsonArray.orEmpty().mapNotNull { author ->
                runCatching { author.jsonObject.text("name") }.getOrNull()
            }.filter { it.isNotBlank() }
            val fullTextUrls = obj["sourceFulltextUrls"]?.jsonArray.orEmpty().mapNotNull { urlElement ->
                runCatching { urlElement.jsonPrimitive.contentOrNull }.getOrNull()
            }
            val downloadUrl = obj.text("downloadUrl")?.takeIf { it.isNotBlank() }
            val pdfUrl = downloadUrl
                ?: fullTextUrls.firstOrNull { it.endsWith(".pdf", ignoreCase = true) }
            ScientificArticle(
                id = "core_$id",
                title = title,
                authors = authors,
                year = obj["yearPublished"]?.jsonPrimitive?.contentOrNull,
                source = ScientificSource.CORE,
                pdfUrl = pdfUrl,
                landingUrl = fullTextUrls.firstOrNull() ?: downloadUrl,
                doi = normaliseDoi(obj.text("doi")),
                journal = null,
                abstractText = obj.text("abstract"),
            )
        }
    }

    private suspend fun searchEric(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val url = "https://api.ies.ed.gov/eric/" +
            "?search=${encode(query)}&format=json&rows=${limit.coerceIn(1, 50)}"
        val root = json.parseToJsonElement(httpGet(url, "ERIC")).jsonObject
        val docs = root["response"]?.jsonObject?.get("docs")?.jsonArray ?: return emptyList()
        return docs.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = when (val authorElement = obj["author"]) {
                is JsonArray -> authorElement.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                else -> listOfNotNull(obj.text("author"))
            }.filter { it.isNotBlank() }
            val fullTextAuth = obj["e_fulltextauth"]?.jsonPrimitive?.contentOrNull
            val pdfUrl = if (fullTextAuth == "1") {
                "https://files.eric.ed.gov/fulltext/$id.pdf"
            } else {
                null
            }
            ScientificArticle(
                id = "eric_$id",
                title = title,
                authors = authors,
                year = obj["publicationdateyear"]?.jsonPrimitive?.contentOrNull,
                source = ScientificSource.ERIC,
                pdfUrl = pdfUrl,
                landingUrl = obj.text("url") ?: "https://eric.ed.gov/?id=$id",
                doi = null,
                journal = null,
                abstractText = obj.text("description"),
            )
        }
    }

    private suspend fun searchDpla(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "https://api.dp.la/v2/items" +
            "?q=${encode(query)}&page_size=${limit.coerceIn(1, 50)}&api_key=${encode(key)}"
        val root = json.parseToJsonElement(httpGet(url, "DPLA")).jsonObject
        val docs = root["docs"]?.jsonArray ?: return emptyList()
        return docs.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sourceResource = obj["sourceResource"]?.jsonObject
            val title = sourceResource?.let { textValue(it["title"]) }?.takeIf { it.isNotBlank() }
                ?: "Untitled"
            val authors = when (val creator = sourceResource?.get("creator")) {
                is JsonArray -> creator.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                else -> listOfNotNull(textValue(creator))
            }.filter { it.isNotBlank() }
            val year = sourceResource?.get("date")?.let { dateElement ->
                when (dateElement) {
                    is JsonArray -> dateElement.firstNotNullOfOrNull { runCatching { it.jsonObject.text("displayDate") }.getOrNull() }
                    else -> runCatching { dateElement.jsonObject.text("displayDate") }.getOrNull()
                }
            }
            val abstractText = sourceResource?.get("description")?.let { textValue(it) }
            val shownAt = obj.text("isShownAt")
            val pdfUrl = shownAt?.takeIf { it.endsWith(".pdf", ignoreCase = true) }
            ScientificArticle(
                id = "dpla_$id",
                title = title,
                authors = authors,
                year = year,
                source = ScientificSource.DPLA,
                pdfUrl = pdfUrl,
                landingUrl = shownAt ?: obj.text("object"),
                doi = null,
                journal = null,
                abstractText = abstractText,
            )
        }
    }

    private suspend fun searchEuropeana(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val safe = query.replace("\"", "")
        val fieldQuery = when (searchType) {
            ScientificSearchType.TITLE -> "title:\"$safe\""
            ScientificSearchType.AUTHOR -> "creator:\"$safe\""
            ScientificSearchType.SUBJECT -> "subject:\"$safe\""
            ScientificSearchType.ALL -> safe
        }
        val url = "https://api.europeana.eu/record/v2/search.json" +
            "?query=${encode(fieldQuery)}&rows=$limit&profile=rich"
        val root = json.parseToJsonElement(
            httpGet(url, "Europeana", mapOf("X-Api-Key" to key)),
        ).jsonObject
        val items = root["items"]?.jsonArray ?: return emptyList()
        return items.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = textValue(obj["title"])?.trim() ?: return@mapNotNull null
            val recordId = textValue(obj["id"])?.takeIf { it.startsWith("/") }
            val europeanaUrl = recordId?.let { "https://www.europeana.eu/en/item$it" }
            val providerUrl = textValue(obj["edmIsShownAt"])
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val landingUrl = europeanaUrl
                ?: providerUrl
                ?: textValue(obj["guid"])
                    ?.replaceFirst("http://", "https://", ignoreCase = true)
            val doi = obj["doi"]?.let(::textValue)?.let(::normaliseDoi)
            ScientificArticle(
                id = "europeana_" + (textValue(obj["id"]) ?: title).hashCode(),
                title = title,
                authors = textValue(obj["dcCreator"])?.split(";", ",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    .orEmpty(),
                abstractText = textValue(obj["dcDescription"]),
                year = textValue(obj["year"])?.take(4),
                source = ScientificSource.EUROPEANA,
                pdfUrl = null,
                landingUrl = landingUrl,
                doi = doi,
                journal = textValue(obj["dataProvider"]) ?: textValue(obj["provider"]),
            )
        }
    }

    private suspend fun searchZenodo(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        page: Int = 1,
    ): List<ScientificArticle> {
        val safe = query.replace("\"", "")
        val q = when (searchType) {
            ScientificSearchType.TITLE -> "title:($safe)"
            ScientificSearchType.AUTHOR -> "creators.name:($safe)"
            ScientificSearchType.SUBJECT -> "subject:($safe)"
            ScientificSearchType.ALL -> safe
        }
        val url = "https://zenodo.org/api/records?q=${encode(q)}" +
            "&size=${limit.coerceIn(1, 20)}&page=${page.coerceAtLeast(1)}&sort=bestmatch"
        val root = json.parseToJsonElement(httpGet(url, "Zenodo")).jsonObject
        val hits = root["hits"]?.jsonObject?.get("hits")?.jsonArray ?: return emptyList()
        return hits.mapNotNull { item ->
            val obj = item.jsonObject
            val id = textValue(obj["id"]) ?: return@mapNotNull null
            val metadata = runCatching { obj["metadata"]?.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val title = metadata.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val authors = metadata["creators"]?.jsonArray.orEmpty().mapNotNull { creator ->
                runCatching { creator.jsonObject.text("name") }.getOrNull()
            }
            val links = runCatching { obj["links"]?.jsonObject }.getOrNull()
            val files = obj["files"]?.jsonArray.orEmpty()
            val pdfUrl = files.firstNotNullOfOrNull { file ->
                runCatching { file.jsonObject["links"]?.jsonObject?.text("self") }
                    .getOrNull()
                    ?.takeIf { it.contains(".pdf", ignoreCase = true) }
            }
            ScientificArticle(
                id = "zenodo_$id",
                title = title,
                authors = authors.filter { it.isNotBlank() },
                abstractText = metadata.text("description")?.let(::stripHtml),
                year = metadata.text("publication_date")?.take(4),
                source = ScientificSource.ZENODO,
                pdfUrl = pdfUrl,
                landingUrl = links?.text("self_html") ?: "https://zenodo.org/records/$id",
                doi = normaliseDoi(metadata.text("doi")),
                journal = "Zenodo",
            )
        }
    }

    private suspend fun searchPubChem(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val url = "https://pubchem.ncbi.nlm.nih.gov/rest/autocomplete/compound/" +
            "${encodePath(query)}/json?limit=${limit.coerceIn(1, 10)}"
        val root = json.parseToJsonElement(httpGet(url, "PubChem")).jsonObject
        val names = root["dictionary_terms"]?.jsonObject
            ?.get("compound")?.jsonArray.orEmpty()
            .mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            .filter { it.isNotBlank() }
        if (names.isEmpty()) return emptyList()

        val cids = coroutineScope {
            names.take(6).map { name ->
                async { runCatching { pubChemCid(name) }.getOrNull() }
            }.awaitAll()
        }
        val properties = runCatching {
            pubChemProperties(cids.filterNotNull().distinct().take(4))
        }.getOrDefault(emptyMap())

        return names.mapIndexed { index, name ->
            val cid = cids.getOrNull(index)
            val props = cid?.let { properties[it] }
            ScientificArticle(
                id = "pubchem_${cid ?: name.lowercase(Locale.ROOT).hashCode()}",
                title = name,
                abstractText = props?.let {
                    "Formula: ${it.formula} · Molecular weight: ${it.weight} · " +
                        "IUPAC name: ${it.iupac}"
                },
                source = ScientificSource.PUBCHEM,
                landingUrl = if (cid != null) {
                    "https://pubchem.ncbi.nlm.nih.gov/compound/$cid"
                } else {
                    "https://pubchem.ncbi.nlm.nih.gov/#query=${encode(name)}"
                },
                journal = "PubChem compound",
            )
        }.distinctBy { it.id }
    }

    private suspend fun pubChemCid(name: String): Int? {
        val url = "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/name/" +
            "${encodePath(name)}/cids/JSON"
        val root = json.parseToJsonElement(httpGet(url, "PubChem")).jsonObject
        return root["IdentifierList"]?.jsonObject
            ?.get("CID")?.jsonArray
            ?.firstOrNull()?.jsonPrimitive?.contentOrNull
            ?.toIntOrNull()
    }

    private data class PubChemProperties(
        val formula: String,
        val weight: String,
        val iupac: String,
    )

    private suspend fun pubChemProperties(cids: List<Int>): Map<Int, PubChemProperties> {
        if (cids.isEmpty()) return emptyMap()
        val url = "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/cid/" +
            "${cids.joinToString(",")}/property/MolecularFormula,MolecularWeight,IUPACName/JSON"
        val root = json.parseToJsonElement(httpGet(url, "PubChem")).jsonObject
        val rows = root["PropertyTable"]?.jsonObject?.get("Properties")?.jsonArray
            ?: return emptyMap()
        return rows.mapNotNull { row ->
            val obj = row.jsonObject
            val cid = textValue(obj["CID"])?.toIntOrNull() ?: return@mapNotNull null
            cid to PubChemProperties(
                formula = obj.text("MolecularFormula").orEmpty(),
                weight = obj.text("MolecularWeight").orEmpty(),
                iupac = obj.text("IUPACName").orEmpty(),
            )
        }.toMap()
    }

    private suspend fun searchNasaAds(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        token: String?,
    ): List<ScientificArticle> {
        val key = token?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val safe = query.replace("\"", "")
        val q = when (searchType) {
            ScientificSearchType.TITLE -> "title:\"$safe\""
            ScientificSearchType.AUTHOR -> "author:\"$safe\""
            ScientificSearchType.SUBJECT -> "abstract:\"$safe\""
            ScientificSearchType.ALL -> safe
        }
        val url = "https://api.adsabs.harvard.edu/v1/search/query" +
            "?q=${encode(q)}&rows=${limit.coerceIn(1, 20)}" +
            "&fl=${encode("bibcode,title,author,year,abstract,doi")}"
        val root = json.parseToJsonElement(
            httpGet(url, "NASA ADS", mapOf("Authorization" to "Bearer $key")),
        ).jsonObject
        val docs = root["response"]?.jsonObject?.get("docs")?.jsonArray
            ?: return emptyList()
        return docs.mapNotNull { item ->
            val obj = item.jsonObject
            val bibcode = obj.text("bibcode") ?: return@mapNotNull null
            val title = textValue(obj["title"])?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            ScientificArticle(
                id = "ads_$bibcode",
                title = title,
                authors = obj["author"]?.jsonArray.orEmpty().mapNotNull { author ->
                    runCatching { author.jsonPrimitive.contentOrNull }.getOrNull()
                },
                abstractText = obj.text("abstract"),
                year = textValue(obj["year"]),
                source = ScientificSource.NASA_ADS,
                landingUrl = "https://ui.adsabs.harvard.edu/abs/$bibcode/abstract",
                doi = normaliseDoi(textValue(obj["doi"])),
                journal = "NASA ADS",
            )
        }
    }

    private suspend fun searchFederalRegister(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val safe = query.replace("\"", "")
        val condition = when (searchType) {
            ScientificSearchType.TITLE -> "conditions%5Btitle%5D=${encode(safe)}"
            else -> "conditions%5Bterm%5D=${encode(safe)}"
        }
        val fields = listOf(
            "title", "abstract", "publication_date", "html_url", "pdf_url",
            "document_number", "type", "agencies",
        ).joinToString("") { "&fields%5B%5D=$it" }
        val url = "https://www.federalregister.gov/api/v1/documents.json" +
            "?$condition&per_page=${limit.coerceIn(1, 20)}&order=relevance$fields"
        val root = json.parseToJsonElement(httpGet(url, "Federal Register")).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val number = obj.text("document_number") ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val agencies = obj["agencies"]?.jsonArray.orEmpty().mapNotNull { agency ->
                runCatching { agency.jsonObject.text("name") }.getOrNull()
            }
            ScientificArticle(
                id = "fr_$number",
                title = title,
                authors = agencies,
                abstractText = obj.text("abstract"),
                year = obj.text("publication_date")?.take(4),
                source = ScientificSource.FEDERAL_REGISTER,
                pdfUrl = obj.text("pdf_url"),
                landingUrl = obj.text("html_url"),
                journal = "Federal Register · ${obj.text("type").orEmpty()}",
            )
        }
    }

    private suspend fun searchSefaria(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val escaped = query.replace("\\", "\\\\").replace("\"", "\\\"")
        val body = "{\"query\":\"$escaped\",\"type\":\"text\",\"size\":" +
            "${limit.coerceIn(1, 20)},\"field\":\"naive_lemmatizer\",\"slop\":10," +
            "\"filters\":[],\"source_proj\":true}"
        val root = json.parseToJsonElement(
            PublicBookHttp.postJson(
                "https://www.sefaria.org/api/search-wrapper",
                body,
                mapOf("Accept" to "application/json"),
            ),
        ).jsonObject
        val hits = root["hits"]?.jsonObject?.get("hits")?.jsonArray ?: return emptyList()
        return hits.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val source = runCatching { obj["_source"]?.jsonObject }.getOrNull()
            val ref = source?.text("ref")
                ?: source?.text("title")
                ?: obj.text("_id")
                ?: return@mapNotNull null
            val snippet = source?.text("exact")
                ?: obj["highlight"]?.jsonObject?.get("exact")?.let(::textValue)
            ScientificArticle(
                id = "sefaria_" + ref.hashCode(),
                title = ref,
                abstractText = snippet?.let(::stripHtml),
                source = ScientificSource.SEFARIA,
                landingUrl = source?.text("url")?.let { path ->
                    if (path.startsWith("http")) path else "https://www.sefaria.org/$path"
                } ?: ("https://www.sefaria.org/" +
                    ref.replace(" ", ".").replace(":", ".").replace("#", "")),
                journal = source?.text("heTitle") ?: "Sefaria",
            )
        }
    }

    private suspend fun searchGutenberg(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val gutendexUrl = "https://gutendex.com/books?search=${encode(query)}"
        val direct = withTimeoutOrNull(6_000L) {
            runCatching {
                val root = json.parseToJsonElement(httpGetJson(gutendexUrl, "Project Gutenberg")).jsonObject
                val results = root["results"]?.jsonArray ?: return@runCatching emptyList()
                results.take(limit).mapNotNull { item ->
                    val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val id = obj.text("id") ?: return@mapNotNull null
                    val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val authors = obj["authors"]?.jsonArray.orEmpty().mapNotNull { author ->
                        runCatching { author.jsonObject.text("name") }.getOrNull()
                    }
                    val formats = runCatching { obj["formats"]?.jsonObject }.getOrNull()
                    val pdf = formats?.text("application/pdf")
                    val html = formats?.text("text/html; charset=utf-8")
                        ?: formats?.text("text/html")
                    ScientificArticle(
                        id = "gutenberg_$id",
                        title = title,
                        authors = authors.filter { it.isNotBlank() },
                        abstractText = obj["subjects"]?.jsonArray.orEmpty()
                            .mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                            .take(4)
                            .joinToString(" · ")
                            .takeIf { it.isNotBlank() },
                        source = ScientificSource.GUTENBERG,
                        pdfUrl = pdf,
                        landingUrl = "https://www.gutenberg.org/ebooks/$id",
                        journal = html?.let { "Project Gutenberg · HTML" } ?: "Project Gutenberg",
                    )
                }
            }.getOrNull()
        }
        if (!direct.isNullOrEmpty()) return direct

        // Fallback to Gutenberg's official OPDS feed when gutendex.com is slow
        val opdsUrl = "https://www.gutenberg.org/ebooks/search.opds/?query=${encode(query)}"
        val xml = httpGet(
            url = opdsUrl,
            source = "Project Gutenberg",
            headers = mapOf(
                "User-Agent" to PublicBookHttp.USER_AGENT,
                "Accept" to "application/atom+xml,application/xml;q=0.9,*/*;q=0.8",
            ),
        )
        val doc = Jsoup.parse(xml, "https://www.gutenberg.org", Parser.xmlParser())
        return doc.select("entry").take(limit).mapNotNull { entry ->
            val title = entry.selectFirst("title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val rawId = entry.selectFirst("id")?.text().orEmpty()
            val numId = Regex("""(\d+)""").find(rawId)?.groupValues?.get(1) ?: title.hashCode().toString()
            val authors = entry.select("author > name").eachText().map { it.trim() }.filter { it.isNotBlank() }
            val pdfHref = entry.selectFirst("link[type*=pdf]")?.absUrl("href")?.takeIf { it.isNotBlank() }
            val detailHref = entry.selectFirst("link[rel=alternate]")?.absUrl("href")
                ?.takeIf { it.isNotBlank() }
                ?: "https://www.gutenberg.org/ebooks/$numId"

            ScientificArticle(
                id = "gutenberg_$numId",
                title = title,
                authors = authors,
                abstractText = entry.selectFirst("summary, content")?.text()?.trim(),
                source = ScientificSource.GUTENBERG,
                pdfUrl = pdfHref,
                landingUrl = detailHref,
                journal = "Project Gutenberg",
            )
        }
    }

    private suspend fun searchMetMuseum(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.MET_MUSEUM,
        siteHost = "metmuseum.org/art/collection",
        query = query,
        limit = limit,
    ) {
        val safeQ = query.trim().ifBlank { "history" }
        val safeLimit = limit.coerceIn(1, 4)
        val filterFlag = when (searchType) {
            ScientificSearchType.TITLE -> "title=true&"
            ScientificSearchType.AUTHOR -> "artistOrCulture=true&"
            ScientificSearchType.SUBJECT, ScientificSearchType.ALL -> ""
        }

        val searchUrl = "https://collectionapi.metmuseum.org/public/collection/v1/search?" +
            "${filterFlag}hasImages=true&q=${encode(safeQ)}"
        val rawSearch = withTimeoutOrNull(8_000L) {
            httpGetJson(searchUrl, "Met Museum")
        } ?: return@searchJsonOrWebFallback emptyList()
        val root = json.parseToJsonElement(rawSearch).jsonObject

        val objectIds = root["objectIDs"]?.jsonArray.orEmpty()
            .take(safeLimit)
            .mapNotNull { it.toString().toIntOrNull() }

        if (objectIds.isEmpty()) return@searchJsonOrWebFallback emptyList()

        coroutineScope {
            val semaphore = Semaphore(permits = 4)
            objectIds.map { objectId ->
                async {
                    semaphore.withPermit {
                        withTimeoutOrNull(4_000L) {
                            runCatching {
                                val rawObj = httpGetJson(
                                    url = "https://collectionapi.metmuseum.org/public/collection/v1/objects/$objectId",
                                    sourceLabel = "Met Museum",
                                )
                                val obj = json.parseToJsonElement(rawObj).jsonObject
                                val title = obj.text("title")?.takeIf { it.isNotBlank() }
                                    ?: return@runCatching null

                                val artist = obj.text("artistDisplayName")?.takeIf { it.isNotBlank() }
                                val details = listOfNotNull(
                                    obj.text("department")?.takeIf { it.isNotBlank() },
                                    obj.text("culture")?.takeIf { it.isNotBlank() },
                                    obj.text("medium")?.takeIf { it.isNotBlank() },
                                ).joinToString(" • ").ifBlank {
                                    "Metropolitan Museum of Art collection record"
                                }

                                val rawDate = obj.text("objectDate")
                                val year = rawDate?.let {
                                    Regex("""\b(\d{4})\b""").find(it)?.groupValues?.get(1)
                                } ?: rawDate

                                ScientificArticle(
                                    id = "met_$objectId",
                                    title = title,
                                    authors = listOfNotNull(artist),
                                    abstractText = details,
                                    year = year,
                                    source = ScientificSource.MET_MUSEUM,
                                    landingUrl = obj.text("objectURL")
                                        ?: "https://www.metmuseum.org/art/collection/search/$objectId",
                                    journal = "The Metropolitan Museum of Art",
                                )
                            }.getOrNull()
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun searchLibraryOfCongress(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.LIBRARY_OF_CONGRESS,
        siteHost = "loc.gov",
        query = query,
        limit = limit,
    ) {
        val term = when (searchType) {
            ScientificSearchType.TITLE -> "title:${query.trim()}"
            ScientificSearchType.AUTHOR -> "contributor:${query.trim()}"
            ScientificSearchType.SUBJECT -> "subject:${query.trim()}"
            ScientificSearchType.ALL -> query.trim()
        }
        val url = "https://www.loc.gov/search/?q=${encode(term)}" +
            "&fo=json&c=${limit.coerceIn(1, 20)}"
        val root = json.parseToJsonElement(
            httpGetJson(url, "Library of Congress"),
        ).jsonObject
        val results = root["results"]?.jsonArray ?: return@searchJsonOrWebFallback emptyList()
        results.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = textValue(obj["title"])?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = obj.text("id").orEmpty()
            val landing = obj.text("url")?.takeIf { it.startsWith("http") }
                ?: obj.text("id")?.takeIf { it.startsWith("http") }
                ?: ("https://www.loc.gov" + id)
            ScientificArticle(
                id = "loc_" + (id.ifBlank { title }.hashCode()),
                title = title,
                authors = textValue(obj["contributor"])?.let { listOf(it) }.orEmpty(),
                abstractText = textValue(obj["description"])?.let(::stripHtml),
                year = textValue(obj["date"])?.take(4),
                source = ScientificSource.LIBRARY_OF_CONGRESS,
                landingUrl = landing,
                journal = textValue(obj["partof"]) ?: "Library of Congress",
            )
        }
    }

    private suspend fun searchPleiades(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.PLEIADES,
        siteHost = "pleiades.stoa.org",
        query = query,
        limit = limit,
    ) {
        val url = "https://pleiades.stoa.org/search?q=${encode(query)}&format=json"
        val element = parseJsonAnswer(httpGetJson(url, "Pleiades"), "Pleiades")
        val results = when (element) {
            is JsonArray -> element
            else -> element.jsonObject["results"]?.jsonArray
                ?: element.jsonObject["places"]?.jsonArray
                ?: return@searchJsonOrWebFallback emptyList()
        }
        results.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = obj.text("id") ?: obj.text("place_id")
            ScientificArticle(
                id = "pleiades_" + (id ?: title.hashCode().toString()),
                title = title,
                abstractText = obj.text("description")?.let(::stripHtml),
                source = ScientificSource.PLEIADES,
                landingUrl = id?.let { "https://pleiades.stoa.org/places/$it" }
                    ?: obj.text("uri"),
                journal = "Pleiades gazetteer",
            )
        }
    }

    private suspend fun searchChineseText(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val url = "https://api.ctext.org/searchtexts?title=${encode(query)}"
        val root = json.parseToJsonElement(httpGet(url, "Chinese Text Project")).jsonObject
        val books = root["books"]?.jsonArray ?: return emptyList()
        return books.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val urn = obj.text("urn").orEmpty()
            val path = urn.removePrefix("ctp:").replace(":", "/")
            ScientificArticle(
                id = "ctext_" + (urn.ifBlank { title }.hashCode()),
                title = title,
                source = ScientificSource.CHINESE_TEXT,
                landingUrl = if (path.isNotBlank()) "https://ctext.org/$path"
                else "https://ctext.org/searchbooks.pl?if=en&searchu=${encode(query)}",
                journal = "Chinese Text Project",
            )
        }
    }

    private suspend fun searchTrove(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "https://api.trove.nla.gov.au/v2/result" +
            "?q=${encode(query)}&zone=book&n=${limit.coerceIn(1, 20)}" +
            "&encoding=json&key=${encode(key)}"
        val root = json.parseToJsonElement(httpGet(url, "Trove")).jsonObject
        val zone = root["response"]?.jsonObject?.get("zone")?.jsonArray
            ?.firstOrNull()?.jsonObject ?: return emptyList()
        val records = zone["records"]?.jsonObject
        val works = records?.get("work")?.jsonArray.orEmpty() +
            records?.get("article")?.jsonArray.orEmpty()
        return works.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = obj.text("id")
            ScientificArticle(
                id = "trove_" + (id ?: title.hashCode().toString()),
                title = title,
                authors = obj.text("contributor")?.split(",")
                    ?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
                year = textValue(obj["issued"])?.take(4),
                source = ScientificSource.TROVE,
                landingUrl = obj.text("troveUrl")
                    ?: id?.let { "https://trove.nla.gov.au/work/$it" },
                journal = "Trove",
            )
        }
    }

    private suspend fun searchSmithsonian(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "https://api.si.edu/openaccess/api/v1.0/search" +
            "?q=${encode(query)}&start=0&rows=${limit.coerceIn(1, 10)}" +
            "&api_key=${encode(key)}"
        val root = parseJsonAnswer(httpGet(url, "Smithsonian"), "Smithsonian").jsonObject
        val rows = root["response"]?.jsonObject?.get("rows")?.jsonArray
            ?: return emptyList()

        fun contentOf(element: JsonElement?): String? = when (element) {
            is JsonObject -> element.text("content") ?: element.text("value")
            else -> textValue(element)
        }

        return rows.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id") ?: return@mapNotNull null
            val content = runCatching { obj["content"]?.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val details = runCatching {
                content["descriptiveNonRecessedText"]?.jsonObject
            }.getOrNull()
            val title = contentOf(details?.get("title"))
                ?: contentOf(content["title"])
                ?: obj.text("title")
                ?: return@mapNotNull null
            val description = contentOf(details?.get("description"))
                ?: contentOf(content["freetext"]?.jsonObject?.get("notes"))

            ScientificArticle(
                id = "si_$id",
                title = title,
                abstractText = description?.let(::stripHtml),
                source = ScientificSource.SMITHSONIAN,
                landingUrl = "https://www.si.edu/object/${id.removePrefix("edanmdm:")}",
                journal = "Smithsonian Open Access",
            )
        }
    }

    private suspend fun searchOpenContext(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.OPEN_CONTEXT,
        siteHost = "opencontext.org",
        query = query,
        limit = limit,
    ) {
        val url = "https://opencontext.org/query/.json?q=${encode(query.trim())}&rows=$limit"
        val element = parseJsonAnswer(httpGetJson(url, "Open Context"), "Open Context")
        val results = when (element) {
            is JsonArray -> element
            else -> element.jsonObject["oc-api:has-results"]?.jsonArray
                ?: element.jsonObject["features"]?.jsonArray
                ?: element.jsonObject["results"]?.jsonArray
                ?: return@searchJsonOrWebFallback emptyList()
        }
        results.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val props = runCatching { obj["properties"]?.jsonObject }.getOrNull() ?: obj
            val title = props.text("label") ?: props.text("title")
                ?: props.text("dc-terms:title")
                ?: return@mapNotNull null
            val href = props.text("href") ?: props.text("uri") ?: props.text("id")
            val contributors = props["dc-terms:contributor"]?.jsonArray.orEmpty()
                .mapNotNull { textValue(it) }
                .filter { it.isNotBlank() }
            val summary = listOfNotNull(
                props.text("category"),
                props.text("context label"),
                props.text("snippet")?.replace(Regex("<[^>]+>"), ""),
                props.text("description"),
            ).firstOrNull { it.isNotBlank() }
            ScientificArticle(
                id = "opencontext_" +
                    (props.text("id") ?: props.text("uri") ?: title.hashCode().toString()),
                title = title,
                authors = contributors,
                abstractText = summary,
                year = (props.text("dc-terms:issued") ?: props.text("published"))
                    ?.let { Regex("""\b(\d{4})\b""").find(it)?.groupValues?.get(1) },
                source = ScientificSource.OPEN_CONTEXT,
                landingUrl = href?.let {
                    if (it.startsWith("http")) it else "https://opencontext.org$it"
                },
                journal = "Open Context",
            )
        }
    }

    private suspend fun searchTdar(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.TDAR,
        siteHost = "core.tdar.org",
        query = query,
        limit = limit,
    ) {
        val url = "https://core.tdar.org/search?q=${encode(query)}&format=json"
        val element = parseJsonAnswer(httpGetJson(url, "tDAR"), "tDAR")
        val results = when (element) {
            is JsonArray -> element
            else -> element.jsonObject["results"]?.jsonArray
                ?: element.jsonObject["documents"]?.jsonArray
                ?: return@searchJsonOrWebFallback emptyList()
        }
        results.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = obj.text("id")
            ScientificArticle(
                id = "tdar_" + (id ?: title.hashCode().toString()),
                title = title,
                abstractText = obj.text("description")?.let(::stripHtml),
                source = ScientificSource.TDAR,
                landingUrl = obj.text("url")
                    ?: id?.let { "https://core.tdar.org/document/$it" },
                journal = "tDAR",
            )
        }
    }

    private suspend fun searchPapyri(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.PAPYRI,
        siteHost = "papyri.info",
        query = query,
        limit = limit,
    ) {
        val url = "https://papyri.info/search?format=json&q=${encode(query)}"
        val element = parseJsonAnswer(httpGetJson(url, "Papyri.info"), "Papyri.info")
        val results = when (element) {
            is JsonArray -> element
            else -> element.jsonObject["results"]?.jsonArray
                ?: element.jsonObject["items"]?.jsonArray
                ?: return@searchJsonOrWebFallback emptyList()
        }
        results.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = obj.text("id") ?: obj.text("uri").orEmpty().substringAfterLast("/")
            ScientificArticle(
                id = "papyri_" + (id.ifBlank { title.hashCode().toString() }),
                title = title,
                abstractText = obj.text("description"),
                source = ScientificSource.PAPYRI,
                landingUrl = obj.text("uri")
                    ?: id.takeIf { it.isNotBlank() }?.let { "https://papyri.info/ddbdp/$it" },
                journal = "Papyri.info",
            )
        }
    }

    private suspend fun searchOracc(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.ORACC,
        siteHost = "oracc.museum.upenn.edu",
        query = query,
        limit = limit,
    )

    private suspend fun searchCdli(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.CDLI,
        siteHost = "cdli.earth",
        query = query,
        limit = limit,
    ) {
        val url = "https://cdli.earth/search?simple-value%5B%5D=${encode(query.trim())}" +
            "&simple-field%5B%5D=keyword"
        val element = parseJsonAnswer(httpGetJson(url, "CDLI"), "CDLI")
        val results = when (element) {
            is JsonArray -> element
            else -> element.jsonObject["data"]?.jsonArray
                ?: element.jsonObject["artifacts"]?.jsonArray
                ?: element.jsonObject["results"]?.jsonArray
                ?: return@searchJsonOrWebFallback emptyList()
        }
        results.take(limit).mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.text("id") ?: obj.text("artifact_id") ?: return@mapNotNull null
            val title = obj.text("designation") ?: obj.text("title") ?: obj.text("museum_no")
                ?: "CDLI Artifact P$id"
            val summary = listOfNotNull(
                obj.text("period")?.let { "Period: $it" },
                obj.text("provenience")?.let { "Provenience: $it" },
                obj.text("genre")?.let { "Genre: $it" },
            ).joinToString(" • ").ifBlank {
                obj.text("description") ?: "Cuneiform artifact record"
            }
            ScientificArticle(
                id = "cdli_$id",
                title = title,
                abstractText = summary,
                source = ScientificSource.CDLI,
                landingUrl = "https://cdli.earth/artifacts/$id",
                journal = "CDLI",
            )
        }
    }

    private fun stripHtml(value: String): String = runCatching {
        Jsoup.parse(value).text()
    }.getOrDefault(value).trim()

    private suspend fun searchClinicalTrials(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val param = when (searchType) {
            ScientificSearchType.TITLE -> "query.titles"
            ScientificSearchType.SUBJECT -> "query.cond"
            else -> "query.term"
        }
        val url = "https://clinicaltrials.gov/api/v2/studies" +
            "?$param=${encode(query)}&pageSize=$limit"
        val root = json.parseToJsonElement(httpGet(url, "ClinicalTrials.gov")).jsonObject
        val studies = root["studies"]?.jsonArray ?: return emptyList()

        return studies.mapNotNull { item ->
            val proto = runCatching { item.jsonObject["protocolSection"]?.jsonObject }
                .getOrNull() ?: return@mapNotNull null
            val idMod = runCatching { proto["identificationModule"]?.jsonObject }
                .getOrNull() ?: return@mapNotNull null
            val nctId = idMod.text("nctId") ?: return@mapNotNull null
            val title = idMod.text("briefTitle")
                ?: idMod.text("officialTitle")
                ?: return@mapNotNull null
            val status = runCatching { proto["statusModule"]?.jsonObject }.getOrNull()
            val year = runCatching {
                status?.get("startDateStruct")?.jsonObject?.text("date")
            }.getOrNull()?.take(4)
            val sponsor = runCatching {
                proto["sponsorCollaboratorsModule"]?.jsonObject
                    ?.get("leadSponsor")?.jsonObject?.text("name")
            }.getOrNull()
            val summary = runCatching {
                proto["descriptionModule"]?.jsonObject?.text("briefSummary")
            }.getOrNull()

            ScientificArticle(
                id = "ct_$nctId",
                title = title,
                authors = listOfNotNull(sponsor),
                abstractText = summary,
                year = year,
                source = ScientificSource.CLINICAL_TRIALS,
                landingUrl = "https://clinicaltrials.gov/study/$nctId",
                journal = "ClinicalTrials.gov ($nctId)",
            )
        }
    }

    private suspend fun searchBioRxivMedRxiv(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
    ): List<ScientificArticle> {
        val safe = query.replace("\"", "")
        val field = when (searchType) {
            ScientificSearchType.TITLE -> "TITLE:\"$safe\""
            ScientificSearchType.AUTHOR -> "AUTH:\"$safe\""
            else -> safe
        }
        val filter = "($field) AND SRC:PPR AND " +
            "(PUBLISHER:\"bioRxiv\" OR PUBLISHER:\"medRxiv\")"
        val url = "https://www.ebi.ac.uk/europepmc/webservices/rest/search" +
            "?query=${encode(filter)}&resultType=core&format=json&pageSize=$limit"
        val root = json.parseToJsonElement(httpGet(url, "bioRxiv / medRxiv")).jsonObject
        val results = root["resultList"]?.jsonObject?.get("result")?.jsonArray
            ?: return emptyList()

        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj.text("id") ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.removeSuffix(".")
                ?: return@mapNotNull null
            val doi = normaliseDoi(obj.text("doi"))
            val details = runCatching { obj["bookOrReportDetails"]?.jsonObject }.getOrNull()
            val publisher = details?.text("publisher")
                ?: details?.text("title")
                ?: obj.text("publisher")
                ?: "bioRxiv / medRxiv"
            val host = if (publisher.contains("medrxiv", ignoreCase = true)) {
                "medrxiv.org"
            } else {
                "biorxiv.org"
            }

            ScientificArticle(
                id = "rxiv_$id",
                title = title,
                authors = obj.text("authorString")?.split(",")
                    ?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                abstractText = obj.text("abstractText")?.let(::stripHtml),
                year = obj.text("pubYear"),
                source = ScientificSource.BIORXIV_MEDRXIV,
                pdfUrl = doi?.let { "https://www.$host/content/${it}v1.full.pdf" },
                landingUrl = doi?.let { "https://doi.org/$it" }
                    ?: "https://europepmc.org/article/PPR/$id",
                doi = doi,
                journal = publisher,
            )
        }
    }

    private suspend fun searchGbif(query: String, limit: Int): List<ScientificArticle> {
        val url = "https://api.gbif.org/v1/species/search?q=${encode(query)}&limit=$limit"
        val root = json.parseToJsonElement(httpGet(url, "GBIF")).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()

        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val key = obj.text("key") ?: return@mapNotNull null
            val name = obj.text("scientificName") ?: obj.text("canonicalName")
                ?: return@mapNotNull null
            val taxonomy = listOfNotNull(
                obj.text("kingdom"),
                obj.text("phylum"),
                obj.text("family"),
                obj.text("rank"),
            ).joinToString(" › ")

            ScientificArticle(
                id = "gbif_$key",
                title = name,
                authors = listOfNotNull(obj.text("authorship")),
                abstractText = taxonomy.ifBlank { "GBIF taxonomic record" },
                source = ScientificSource.GBIF,
                landingUrl = "https://www.gbif.org/species/$key",
                journal = "GBIF Backbone Taxonomy",
            )
        }
    }

    private suspend fun searchCatalogueOfLife(
        query: String,
        limit: Int,
    ): List<ScientificArticle> {
        val url = "https://api.checklistbank.org/dataset/3LR/nameusage/search" +
            "?q=${encode(query)}&limit=$limit"
        val root = json.parseToJsonElement(httpGet(url, "Catalogue of Life")).jsonObject
        val results = root["result"]?.jsonArray ?: return emptyList()

        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj.text("id") ?: return@mapNotNull null
            val usage = runCatching { obj["usage"]?.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val label = usage.text("label") ?: return@mapNotNull null
            val status = usage.text("status") ?: "accepted"

            ScientificArticle(
                id = "col_$id",
                title = label,
                abstractText = "Taxonomic status: $status",
                source = ScientificSource.CATALOGUE_OF_LIFE,
                landingUrl = "https://www.catalogueoflife.org/data/taxon/$id",
                journal = "Catalogue of Life",
            )
        }
    }

    private suspend fun searchScholarpedia(
        query: String,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.SCHOLARPEDIA,
        siteHost = "scholarpedia.org",
        query = query,
        limit = limit,
    ) {
        val url = "http://www.scholarpedia.org/w/api.php" +
            "?action=query&list=search&srsearch=${encode(query)}" +
            "&srlimit=$limit&format=json"
        val root = parseJsonAnswer(
            httpGetJson(url, "Scholarpedia"),
            "Scholarpedia",
        ).jsonObject
        val results = root["query"]?.jsonObject?.get("search")?.jsonArray
            ?: return@searchJsonOrWebFallback emptyList()

        results.mapNotNull { item ->
            val obj = item.jsonObject
            val pageId = obj.text("pageid") ?: return@mapNotNull null
            val title = obj.text("title") ?: return@mapNotNull null
            val snippet = obj.text("snippet")?.let(::stripHtml)

            ScientificArticle(
                id = "sp_$pageId",
                title = title,
                abstractText = snippet,
                year = obj.text("timestamp")?.take(4),
                source = ScientificSource.SCHOLARPEDIA,
                landingUrl = "https://www.scholarpedia.org/article/" +
                    encodePath(title.replace(' ', '_')),
                journal = "Scholarpedia (Peer-Reviewed)",
            )
        }
    }

    private suspend fun searchChroniclingAmerica(
        query: String,
        limit: Int,
    ): List<ScientificArticle> = searchJsonOrWebFallback(
        source = ScientificSource.CHRONICLING_AMERICA,
        siteHost = "loc.gov/collections/chronicling-america",
        query = query,
        limit = limit,
    ) {
        val url = "https://www.loc.gov/collections/chronicling-america/" +
            "?q=${encode(query)}&fo=json&c=$limit"
        val root = json.parseToJsonElement(
            httpGetJson(url, "Chronicling America"),
        ).jsonObject
        val results = root["results"]?.jsonArray
            ?: return@searchJsonOrWebFallback emptyList()

        results.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj.text("id") ?: return@mapNotNull null
            val title = obj.text("title")?.trim() ?: return@mapNotNull null
            val desc = textValue(obj["description"])?.let(::stripHtml)

            ScientificArticle(
                id = "chronam_${id.hashCode()}",
                title = title,
                abstractText = desc ?: "Historic American newspaper record",
                year = obj.text("date")?.take(4),
                source = ScientificSource.CHRONICLING_AMERICA,
                landingUrl = id,
                journal = "Chronicling America (LOC)",
            )
        }
    }

    private suspend fun searchGwosc(query: String, limit: Int): List<ScientificArticle> {
        val safeLimit = limit.coerceIn(1, 20)
        val q = query.trim()
        val looksLikeEvent = Regex("""^GW\d""", RegexOption.IGNORE_CASE).containsMatchIn(q)
        val url = buildString {
            append("https://gwosc.org/api/v2/event-versions?pagesize=$safeLimit")
            append("&lastver=true&include-default-parameters=true")
            if (looksLikeEvent) append("&name-contains=${encode(q)}")
        }
        val raw = httpGet(url, "GWOSC")
        val results = runCatching {
            json.parseToJsonElement(raw).jsonObject["results"]?.jsonArray
        }.getOrNull() ?: return emptyList()

        val generic = q.isBlank() ||
            q.contains("gravitational", ignoreCase = true) ||
            q.contains("black hole", ignoreCase = true) ||
            q.contains("ligo", ignoreCase = true)
        val needle = q.lowercase(Locale.ROOT)

        return results.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val name = obj.text("name") ?: return@mapNotNull null
            val shortName = obj.text("shortName") ?: name
            if (!generic && needle.isNotBlank() &&
                !name.lowercase(Locale.ROOT).contains(needle) &&
                !shortName.lowercase(Locale.ROOT).contains(needle)
            ) {
                return@mapNotNull null
            }

            val params = runCatching {
                obj["default_parameters"]?.jsonArray.orEmpty()
            }.getOrDefault(emptyList())
            fun parameter(key: String): String? = params.firstNotNullOfOrNull { item ->
                val param = runCatching { item.jsonObject }.getOrNull()
                    ?: return@firstNotNullOfOrNull null
                param.text("best")?.takeIf { param.text("name") == key }
            }

            val detectors = runCatching {
                obj["detectors"]?.jsonArray?.mapNotNull {
                    (it as? JsonPrimitive)?.contentOrNull
                }
            }.getOrNull().orEmpty()
            val details = buildList {
                obj.text("catalog")?.takeIf { it.isNotBlank() }?.let { add("Catalog: $it") }
                if (detectors.isNotEmpty()) add("Detectors: ${detectors.joinToString(", ")}")
                parameter("mass_1_source")?.let { add("Primary mass: $it M☉") }
                parameter("mass_2_source")?.let { add("Secondary mass: $it M☉") }
                parameter("luminosity_distance")?.let { add("Distance: $it Mpc") }
            }.joinToString(" • ").ifBlank { "GWOSC event $name" }

            ScientificArticle(
                id = "gwosc_$shortName",
                title = "Gravitational Wave Event $name",
                abstractText = details,
                source = ScientificSource.GWOSC,
                landingUrl = "https://gwosc.org/eventapi/html/GWTC/$name/",
                doi = normaliseDoi(obj.text("doi")),
                journal = "GWOSC (LIGO / Virgo / KAGRA)",
            )
        }.take(safeLimit)
    }

    private suspend fun searchScopus(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        apiKey: String?,
    ): List<ScientificArticle> {
        val key = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val scopusQuery = when (searchType) {
            ScientificSearchType.TITLE -> "TITLE($query)"
            ScientificSearchType.AUTHOR -> "AUTHOR-NAME($query)"
            ScientificSearchType.SUBJECT -> "KEY($query)"
            ScientificSearchType.ALL -> "TITLE-ABS-KEY($query)"
        }
        val url = "https://api.elsevier.com/content/search/scopus" +
            "?query=${encode(scopusQuery)}&count=$limit&httpAccept=application/json"
        val raw = httpGet(
            url,
            "Scopus",
            mapOf("X-ELS-APIKey" to key, "Accept" to "application/json"),
        )
        val entries = runCatching {
            json.parseToJsonElement(raw).jsonObject["search-results"]?.jsonObject
                ?.get("entry")?.jsonArray
        }.getOrNull() ?: return emptyList()

        return entries.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val title = obj.text("dc:title") ?: return@mapNotNull null
            val eid = obj.text("eid") ?: title.hashCode().toString()
            val doi = normaliseDoi(obj.text("prism:doi"))
            val scopusUrl = "https://www.scopus.com/record/display.uri" +
                "?eid=${encode(eid)}&origin=resultslist"

            ScientificArticle(
                id = "scopus_$eid",
                title = title,
                authors = listOfNotNull(obj.text("dc:creator")),
                year = obj.text("prism:coverDate")?.take(4),
                source = ScientificSource.SCOPUS,
                landingUrl = doi?.let { "https://doi.org/$it" } ?: scopusUrl,
                doi = doi,
                journal = obj.text("prism:publicationName"),
            )
        }
    }

    private suspend fun searchLens(
        query: String,
        limit: Int,
        apiToken: String?,
    ): List<ScientificArticle> {
        val token = apiToken?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val body = JSONObject().apply {
            put(
                "query",
                JSONObject().apply {
                    put(
                        "bool",
                        JSONObject().apply {
                            put(
                                "must",
                                JSONArray().put(
                                    JSONObject().apply {
                                        put(
                                            "query_string",
                                            JSONObject().put("query", query),
                                        )
                                    },
                                ),
                            )
                        },
                    )
                },
            )
            put("size", limit)
            put(
                "include",
                JSONArray(
                    listOf(
                        "lens_id",
                        "title",
                        "abstract",
                        "year_published",
                        "external_ids",
                        "source",
                    ),
                ),
            )
        }.toString()
        val raw = PublicBookHttp.postJson(
            url = "https://api.lens.org/scholarly/search",
            body = body,
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Accept" to "application/json",
            ),
        )
        val data = runCatching {
            json.parseToJsonElement(raw).jsonObject["data"]?.jsonArray
        }.getOrNull() ?: return emptyList()

        return data.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val lensId = obj.text("lens_id") ?: return@mapNotNull null
            val title = obj.text("title") ?: return@mapNotNull null
            var doi: String? = null
            for (element in runCatching { obj["external_ids"]?.jsonArray }
                .getOrNull().orEmpty()) {
                val holder = runCatching { element.jsonObject }.getOrNull() ?: continue
                if (holder.text("type")?.equals("doi", ignoreCase = true) == true) {
                    doi = normaliseDoi(holder.text("value"))
                    break
                }
            }
            val journal = runCatching {
                obj["source"]?.jsonObject?.text("title")
            }.getOrNull()

            ScientificArticle(
                id = "lens_$lensId",
                title = title,
                abstractText = obj.text("abstract")?.let(::stripHtml),
                year = obj.text("year_published"),
                source = ScientificSource.LENS,
                landingUrl = "https://www.lens.org/lens/scholar/article/$lensId/main",
                doi = doi,
                journal = journal,
            )
        }
    }

    private fun parseJsonAnswer(raw: String, source: String): JsonElement {
        val trimmed = raw.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            val hint = when {
                trimmed.contains("anubis", ignoreCase = true) ||
                    trimmed.contains("not a bot", ignoreCase = true) ||
                    trimmed.contains("just a moment", ignoreCase = true) ->
                    "answered with a bot-check page instead of JSON"
                trimmed.startsWith("<!doctype html", ignoreCase = true) ||
                    trimmed.startsWith("<html", ignoreCase = true) ->
                    "answered with an HTML page instead of JSON"
                else -> "answered with unexpected content"
            }
            throw IllegalStateException("$source $hint. Open the site or try again later.")
        }
        return json.parseToJsonElement(trimmed)
    }

    private suspend fun httpGetJson(
        url: String,
        sourceLabel: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String {
        val headers = buildMap {
            put("User-Agent", PublicBookHttp.USER_AGENT)
            put("Accept", "application/json")
            putAll(extraHeaders)
        }
        val body = httpGet(url, sourceLabel, headers)
        val trimmed = body.trimStart()
        if (trimmed.startsWith("<")) {
            throw IllegalStateException(
                "$sourceLabel answered with an HTML page instead of JSON.",
            )
        }
        return body
    }

    private suspend fun searchJsonOrWebFallback(
        source: ScientificSource,
        siteHost: String,
        query: String,
        limit: Int,
        jsonFetcher: (suspend () -> List<ScientificArticle>)? = null,
    ): List<ScientificArticle> {
        if (jsonFetcher != null) {
            val direct = runCatching { jsonFetcher() }.getOrNull()
            if (!direct.isNullOrEmpty()) return direct
        }
        return runCatching {
            WebSearchBridge.searchSite(siteHost, query, limit)
        }.getOrDefault(emptyList()).map { article ->
            article.copy(source = source, journal = article.journal ?: siteHost)
        }
    }

    private suspend fun httpGet(
        url: String,
        source: String,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val gateKey = source.trim().lowercase(Locale.ROOT)
        if (!PerSourceGate.acquire(gateKey)) {
            val waitSec = (PerSourceGate.remainingCooldownMs(gateKey) / 1_000L).coerceAtLeast(1L)
            throw IllegalStateException("$source is temporarily paused (${waitSec}s cooldown).")
        }
        return try {
            val body = PublicBookHttp.get(url, headers)
            PerSourceGate.recordSuccess(gateKey)
            body
        } catch (error: Exception) {
            val msg = error.message.orEmpty()
            when {
                "429" in msg -> PerSourceGate.recordHttpStatus(gateKey, 429)
                "503" in msg -> PerSourceGate.recordHttpStatus(gateKey, 503)
                else -> PerSourceGate.recordFailure(gateKey)
            }
            throw IllegalStateException("$source search failed: ${error.message ?: "network error"}", error)
        }
    }

    private fun JsonObject.text(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun textValue(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
        is JsonArray -> element.firstNotNullOfOrNull(::textValue)
        else -> null
    }

    private fun normaliseDoi(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return trimmed
            .removePrefix("https://doi.org/")
            .removePrefix("http://doi.org/")
            .removePrefix("doi:")
            .removePrefix("urn:doi:")
            .trim('/')
            .lowercase(Locale.ROOT)
            .takeIf { it.contains('/') }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun encodePath(value: String): String = encode(value).replace("+", "%20")

    private fun looksLikePdf(file: File): Boolean = file.inputStream().use { input ->
        val header = ByteArray(4)
        input.read(header) == header.size &&
            String(header, StandardCharsets.US_ASCII) == "%PDF"
    }

    private companion object {
        const val MAILTO = "citigen@citigen.app"

        val BEST_EFFORT_SOURCES = setOf(
            ScientificSource.PLEIADES,
            ScientificSource.OPEN_CONTEXT,
            ScientificSource.TDAR,
            ScientificSource.PAPYRI,
            ScientificSource.ORACC,
            ScientificSource.CDLI,
            ScientificSource.CLINICAL_TRIALS,
            ScientificSource.BIORXIV_MEDRXIV,
            ScientificSource.GBIF,
            ScientificSource.CATALOGUE_OF_LIFE,
            ScientificSource.SCHOLARPEDIA,
            ScientificSource.CHRONICLING_AMERICA,
            ScientificSource.GWOSC,
            ScientificSource.MET_MUSEUM,
            ScientificSource.SCOPUS,
            ScientificSource.LENS,
        )

        val CURATED_ISSNS = listOf(
            "2041-1723",
            "2375-2548",
            "1549-1676",
            "1545-7885",
            "2050-084X",
            "2160-3308",
            "1533-7928",
            "2835-8856",
            "1076-9757",
            "2169-3536",
            "2589-7500",
            "2214-109X",
            "1741-7015",
            "2044-6055",
            "2515-2459",
            "2731-9121",
            "1664-1078",
            "2474-7394",
            "2095-8099",
            "2731-3395",
            "2241-2921",
            "1612-6041",
            "1825-411X",
            "1931-8642",
            "1076-156X",
            "1938-4122",
        )
    }
}
