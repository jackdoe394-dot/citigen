package com.citigen.reader.data.scientific

import android.content.Context
import java.io.File

/** Field the user wants to search, shared by every source adapter. */
enum class ScientificSearchType(val displayName: String) {
    ALL("All fields"),
    TITLE("Title"),
    AUTHOR("Author"),
    SUBJECT("Subject"),
}

/** Free scientific, scholarly and archival sources available from Home. */
enum class ScientificSource(
    val displayName: String,
    val requiresApiKey: Boolean = false,
) {
    ALL("All free sources"),
    OPENALEX("OpenAlex"),
    CROSSREF("Crossref"),
    OPENAIRE("OpenAIRE"),
    DOAJ("DOAJ"),
    CORE("CORE"),
    ERIC("ERIC"),
    DPLA("DPLA"),
    ARXIV("arXiv"),
    EUROPE_PMC("Europe PMC"),
    PUBMED("PubMed"),
    OPENEDITION("OpenEdition"),
    EUROPEANA("Europeana", requiresApiKey = true),
    SEMANTIC_SCHOLAR("Semantic Scholar", requiresApiKey = true),
    ZENODO("Zenodo"),
    PUBCHEM("PubChem"),
    NASA_ADS("NASA ADS", requiresApiKey = true),
    FEDERAL_REGISTER("Federal Register"),
    PRIMARY_SOURCES("Primary sources"),

    // Databases from the 83-resource research directory that expose a search API.
    SEFARIA("Sefaria"),
    GUTENBERG("Project Gutenberg"),
    MET_MUSEUM("Met Museum"),
    LIBRARY_OF_CONGRESS("Library of Congress"),
    PLEIADES("Pleiades"),
    CHINESE_TEXT("Chinese Text Project"),
    SMITHSONIAN("Smithsonian", requiresApiKey = true),
    TROVE("Trove", requiresApiKey = true),
    OPEN_CONTEXT("Open Context"),
    TDAR("tDAR"),
    PAPYRI("Papyri.info"),
    ORACC("ORACC"),
    CDLI("CDLI"),

    // Additional scientific, biodiversity and scholarly sources.
    CLINICAL_TRIALS("ClinicalTrials.gov"),
    BIORXIV_MEDRXIV("bioRxiv / medRxiv"),
    GBIF("GBIF"),
    CATALOGUE_OF_LIFE("Catalogue of Life"),
    SCHOLARPEDIA("Scholarpedia"),
    CHRONICLING_AMERICA("Chronicling America"),
    GWOSC("GWOSC"),
    SCOPUS("Scopus", requiresApiKey = true),
    LENS("The Lens", requiresApiKey = true),

    // Free open-access repositories and journals (Didakt parity).
    HAL("HAL"),
    OSTI("OSTI.gov"),
    USGS("USGS"),
    PSYARXIV("PsyArXiv"),
    ELIFE("eLife"),
    WORLD_BANK("World Bank"),

    /** Result produced by the web-search bridge for a database without an API. */
    WEB_SEARCH("Web"),
}

/** Optional credentials for every source, passed together through the search. */
data class ScientificSearchKeys(
    val openAlexApiKey: String? = null,
    val europeanaApiKey: String? = null,
    val semanticScholarApiKey: String? = null,
    val coreApiKey: String? = null,
    val dplaApiKey: String? = null,
    val nasaAdsToken: String? = null,
    val smithsonianApiKey: String? = null,
    val troveApiKey: String? = null,
    val scopusApiKey: String? = null,
    val lensApiToken: String? = null,
    val webSearchApiKey: String? = null,
    val webSearchEndpoint: String? = null,
    val crawl4aiEndpoint: String? = null,
    val crawl4aiApiToken: String? = null,
)

/**
 * Normalised result shared by every scientific catalog.
 *
 * `pdfUrl` is only set when the source exposes a direct PDF; results without one
 * can still be opened in the in-app WebView from the result card. `doi` is used
 * to merge the same work returned by several catalogs, and `additionalSources`
 * records which other catalogs contained the same work.
 */
data class ScientificArticle(
    val id: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val abstractText: String? = null,
    val year: String? = null,
    val source: ScientificSource,
    val pdfUrl: String? = null,
    val landingUrl: String? = null,
    val doi: String? = null,
    val journal: String? = null,
    val additionalSources: List<ScientificSource> = emptyList(),
    val collection: String? = null,
    val citationCount: Int? = null,
)

/** A PDF in the app-private papers folder plus its matching library row, if any. */
data class DownloadedPaperItem(
    val id: String,
    val title: String,
    val authors: String?,
    val sourceLabel: String?,
    val pdfFile: File,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val bookId: String?,
)

object ScientificStorage {
    fun papersDir(context: Context): File =
        File(context.filesDir, "scientific_papers").apply { mkdirs() }
}

/** References and citing works for one seed article. */
data class SnowballResult(
    val sourceArticle: ScientificArticle,
    val references: List<ScientificArticle> = emptyList(),
    val citedBy: List<ScientificArticle> = emptyList(),
)
