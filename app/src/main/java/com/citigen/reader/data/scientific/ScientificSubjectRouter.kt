package com.citigen.reader.data.scientific

import com.citigen.reader.data.research.ResearchResource
import com.citigen.reader.data.research.ResearchResourceKind
import com.citigen.reader.data.research.ResearchSubject

/** Capability metadata for every searchable API source in CITIGEN. */
data class SourceProfile(
    val source: ScientificSource,
    val primaryPresets: Set<SubjectPreset>,
    val secondaryPresets: Set<SubjectPreset> = emptySet(),
    val dateFilterMode: DateFilterMode = DateFilterMode.POST_FILTER,
    val supportsNativePdfOnly: Boolean = false,
    val minIntervalMs: Long = PerSourceGate.DEFAULT_MIN_INTERVAL_MS,
    val maxPdfMb: Double = 60.0,
) {
    val allPresets: Set<SubjectPreset> get() = primaryPresets + secondaryPresets
}

/** Resolved execution plan across API sources, web directory entries, and identifier fast-paths. */
data class SearchRoutePlan(
    val preset: SubjectPreset,
    val window: PublicationWindow,
    val directIdentifier: DirectIdentifier?,
    val apiSources: List<ScientificSource>,
    val skippedTimeless: List<ScientificSource>,
    val skippedPaused: List<ScientificSource>,
)

/**
 * Distributes every ScientificSource (46 APIs) and every ResearchSubject (83+ web entries)
 * into focused discipline presets with capability-aware date and identifier routing.
 */
object ScientificSubjectRouter {

    private val P = SubjectPreset::class.java
    private val G = SubjectPreset.GENERAL
    private val PHY = SubjectPreset.PHYSICS_CS_ENERGY
    private val MED = SubjectPreset.MEDICINE_BIO
    private val CHEM = SubjectPreset.CHEMISTRY_MATERIALS
    private val EARTH = SubjectPreset.EARTH_CLIMATE_BIO
    private val PSYCH = SubjectPreset.PSYCHOLOGY_EDUCATION
    private val ECON = SubjectPreset.ECONOMICS_LAW_POLICY
    private val HIST = SubjectPreset.HISTORY_ARCHAEOLOGY
    private val HUM = SubjectPreset.HUMANITIES_ART_BOOKS

    val profiles: Map<ScientificSource, SourceProfile> = listOf(
        // Cross-disciplinary backbones
        SourceProfile(ScientificSource.OPENALEX, setOf(G, PHY, MED, CHEM, EARTH, PSYCH, ECON, HIST, HUM), dateFilterMode = DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.CROSSREF, setOf(G, MED, CHEM, ECON), setOf(PHY, EARTH, PSYCH, HIST, HUM), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.DOAJ, setOf(G, MED, EARTH, PSYCH, ECON), setOf(PHY, CHEM, HUM), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.SEMANTIC_SCHOLAR, setOf(G, PHY, PSYCH), setOf(MED, CHEM, EARTH, ECON), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.CORE, setOf(G), setOf(PHY, MED, CHEM, EARTH, PSYCH, ECON, HUM), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.OPENAIRE, setOf(G, EARTH, ECON), setOf(PHY, MED, CHEM, PSYCH, HIST, HUM), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.HAL, setOf(G, PHY, PSYCH, ECON, HIST, HUM), setOf(MED, CHEM, EARTH), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.ZENODO, setOf(G, PHY, CHEM, EARTH), setOf(MED, PSYCH, ECON, HIST, HUM), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.SCOPUS, emptySet(), setOf(G, PHY, MED, CHEM, EARTH, ECON), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.LENS, emptySet(), setOf(G, PHY, MED, CHEM, EARTH, ECON), DateFilterMode.POST_FILTER),

        // Physics, Math, CS & Energy
        SourceProfile(ScientificSource.ARXIV, setOf(PHY), setOf(CHEM, ECON, G), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.NASA_ADS, setOf(PHY), setOf(EARTH), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.OSTI, setOf(PHY, CHEM, EARTH), setOf(G), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.GWOSC, setOf(PHY), emptySet(), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.SCHOLARPEDIA, setOf(PHY, PSYCH), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),

        // Medicine, Health & Life Sciences
        SourceProfile(ScientificSource.PUBMED, setOf(MED), setOf(PSYCH, CHEM), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.EUROPE_PMC, setOf(MED, PSYCH), setOf(CHEM, EARTH), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.BIORXIV_MEDRXIV, setOf(MED), setOf(EARTH, PSYCH), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.CLINICAL_TRIALS, setOf(MED), emptySet(), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.ELIFE, setOf(MED), setOf(EARTH, PSYCH), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),

        // Chemistry & Materials
        SourceProfile(ScientificSource.PUBCHEM, setOf(CHEM), setOf(MED), DateFilterMode.TIMELESS_ARCHIVE),

        // Earth, Climate & Biodiversity
        SourceProfile(ScientificSource.USGS, setOf(EARTH), emptySet(), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true, maxPdfMb = 50.0),
        SourceProfile(ScientificSource.GBIF, setOf(EARTH), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.CATALOGUE_OF_LIFE, setOf(EARTH), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),

        // Psychology, Brain & Education
        SourceProfile(ScientificSource.PSYARXIV, setOf(PSYCH), setOf(MED), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.ERIC, setOf(PSYCH), setOf(ECON), DateFilterMode.POST_FILTER),

        // Economics, Law & Public Policy
        SourceProfile(ScientificSource.WORLD_BANK, setOf(ECON), setOf(EARTH), DateFilterMode.NATIVE_API, supportsNativePdfOnly = true),
        SourceProfile(ScientificSource.FEDERAL_REGISTER, setOf(ECON), emptySet(), DateFilterMode.NATIVE_API),

        // History, Archaeology & Ancient World
        SourceProfile(ScientificSource.PLEIADES, setOf(HIST), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.OPEN_CONTEXT, setOf(HIST), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.TDAR, setOf(HIST), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.PAPYRI, setOf(HIST), setOf(HUM), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.ORACC, setOf(HIST), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.CDLI, setOf(HIST), emptySet(), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.CHRONICLING_AMERICA, setOf(HIST), setOf(HUM), DateFilterMode.NATIVE_API),
        SourceProfile(ScientificSource.TROVE, setOf(HIST), setOf(HUM), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.PRIMARY_SOURCES, emptySet(), setOf(HIST, HUM), DateFilterMode.TIMELESS_ARCHIVE),

        // Humanities, Classics, Art & Books
        SourceProfile(ScientificSource.OPENEDITION, setOf(HUM, ECON), setOf(HIST, PSYCH), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.SEFARIA, setOf(HUM), setOf(HIST), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.CHINESE_TEXT, setOf(HUM), setOf(HIST), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.MET_MUSEUM, setOf(HUM), setOf(HIST), DateFilterMode.TIMELESS_ARCHIVE),
        SourceProfile(ScientificSource.SMITHSONIAN, setOf(HUM), setOf(HIST, EARTH), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.LIBRARY_OF_CONGRESS, setOf(HUM), setOf(HIST), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.DPLA, setOf(HUM), setOf(HIST), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.EUROPEANA, setOf(HUM), setOf(HIST), DateFilterMode.POST_FILTER),
        SourceProfile(ScientificSource.GUTENBERG, setOf(HUM), setOf(HIST), DateFilterMode.TIMELESS_ARCHIVE),
    ).associateBy { it.source }

    fun profileOf(source: ScientificSource): SourceProfile? = profiles[source]

    fun dateFilterModeOf(source: ScientificSource): DateFilterMode =
        profiles[source]?.dateFilterMode ?: DateFilterMode.POST_FILTER

    fun presetsFor(subject: ResearchSubject): Set<SubjectPreset> = when (subject) {
        ResearchSubject.SCIENCE,
        ResearchSubject.MULTIDISCIPLINARY,
        ResearchSubject.OPEN_DATA -> setOf(G)
        ResearchSubject.PHYSICS,
        ResearchSubject.ASTRONOMY -> setOf(PHY)
        ResearchSubject.MEDICINE -> setOf(MED)
        ResearchSubject.CHEMISTRY -> setOf(CHEM)
        ResearchSubject.BIOLOGY -> setOf(EARTH, MED)
        ResearchSubject.GEOGRAPHY -> setOf(EARTH)
        ResearchSubject.EDUCATION -> setOf(PSYCH)
        ResearchSubject.LAW_POLITICS,
        ResearchSubject.ECONOMY -> setOf(ECON)
        ResearchSubject.HISTORY,
        ResearchSubject.ARCHAEOLOGY,
        ResearchSubject.DAILY_LIFE,
        ResearchSubject.ANTHROPOLOGY,
        ResearchSubject.ARCHIVES -> setOf(HIST)
        ResearchSubject.RELIGION,
        ResearchSubject.MYTHOLOGY,
        ResearchSubject.FOLKTALES,
        ResearchSubject.LANGUAGE_LITERATURE,
        ResearchSubject.ART,
        ResearchSubject.PHILOSOPHY -> setOf(HUM)
    }

    /** Routes a non-API ResearchDirectoryData entry to the right SubjectPreset(s). */
    fun matchingWebResources(
        preset: SubjectPreset,
        allResources: List<ResearchResource>,
        window: PublicationWindow = PublicationWindow.AnyTime,
        expandAll: Boolean = false,
    ): List<ResearchResource> {
        // Short recency windows skip historical/timeless web directories.
        if (window.skipsTimelessArchives && (preset == HIST || preset == HUM)) {
            return emptyList()
        }
        return allResources.filter { res ->
            if (res.kind != ResearchResourceKind.WEB_DIRECTORY) return@filter false
            val resPresets = res.subjects.flatMap(::presetsFor).toSet()
            when {
                preset == G && !expandAll -> res.subjects.any {
                    it == ResearchSubject.OPEN_DATA || it == ResearchSubject.MULTIDISCIPLINARY
                }
                else -> preset in resPresets
            }
        }
    }

    private val archiveStopWords = setOf(
        "the", "and", "for", "with", "from", "that", "this", "into", "over",
        "ancient", "early", "late", "empire", "kingdom", "civilization",
        "cultures", "culture", "tribes", "republic", "period", "history",
        "modern", "pre", "classical", "dynasty", "state", "states", "people",
    )

    /**
     * Auto-matches query text against the 195 civilizations (including aliases
     * in parentheses) and all WEB_DIRECTORY archives so the main Science search
     * bar both routes them to Tavily and surfaces one-tap WebView chips.
     */
    fun matchingArchivesForQuery(
        query: String,
        allResources: List<ResearchResource> = com.citigen.reader.data.research.ResearchDirectoryData.resources,
        civilizations: List<com.citigen.reader.data.research.Civilization> = com.citigen.reader.data.research.ResearchDirectoryData.civilizations,
        limit: Int = 12,
    ): List<ResearchResource> {
        val q = query.trim().lowercase(java.util.Locale.ROOT)
        if (q.length < 3) return emptyList()
        val tokens = q.split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.length >= 3 && it !in archiveStopWords }
        if (tokens.isEmpty()) return emptyList()

        val webById = allResources.filter { it.kind == ResearchResourceKind.WEB_DIRECTORY }.associateBy { it.id }
        val scores = LinkedHashMap<String, Int>()
        fun bump(id: String, pts: Int) {
            if (id in webById) scores[id] = (scores[id] ?: 0) + pts
        }

        for (civ in civilizations) {
            val parts = civ.name.lowercase(java.util.Locale.ROOT)
                .split(Regex("[(),/&]|\\s+-\\s+"))
                .map { it.trim() }
                .filter { it.length >= 3 }
            var civHit = false
            for (part in parts) {
                val clean = part.split(Regex("\\s+")).filter { it.length >= 3 && it !in archiveStopWords }
                val phrase = clean.joinToString(" ")
                if (phrase.length >= 3 && Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(q)) {
                    civHit = true; break
                }
                if (clean.any { tok -> tok.length >= 4 && tok in tokens }) {
                    civHit = true; break
                }
            }
            if (civHit) civ.resourceIds.forEach { bump(it, 10) }
        }

        for (res in webById.values) {
            val nameLow = res.name.lowercase(java.util.Locale.ROOT)
            val descLow = res.description.lowercase(java.util.Locale.ROOT)
            val themesLow = res.themes.map { it.lowercase(java.util.Locale.ROOT) }
            var pts = 0
            for (tok in tokens) {
                if (nameLow.contains(tok)) pts += 4
                if (themesLow.any { it == tok || it.contains(tok) }) pts += 3
                if (descLow.contains(tok)) pts += 1
            }
            if (pts >= 3) bump(res.id, pts)
        }

        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .mapNotNull { webById[it.key] }
    }

    /** Returns the targeted specialist APIs for a recognized DOI / arXiv / PMID / NCT / OSTI / GW ID. */
    fun sourcesForIdentifier(id: DirectIdentifier): List<ScientificSource> = when (id) {
        is DirectIdentifier.Doi -> buildList {
            add(ScientificSource.OPENALEX)
            add(ScientificSource.CROSSREF)
            if (id.isUsgs) add(ScientificSource.USGS)
            if (id.isElife) add(ScientificSource.ELIFE)
        }
        is DirectIdentifier.ArxivId -> listOf(
            ScientificSource.ARXIV,
            ScientificSource.OPENALEX,
            ScientificSource.SEMANTIC_SCHOLAR,
        )
        is DirectIdentifier.PmcId -> listOf(
            ScientificSource.EUROPE_PMC,
            ScientificSource.PUBMED,
            ScientificSource.OPENALEX,
        )
        is DirectIdentifier.PmId -> listOf(
            ScientificSource.PUBMED,
            ScientificSource.EUROPE_PMC,
            ScientificSource.OPENALEX,
        )
        is DirectIdentifier.NctId -> listOf(ScientificSource.CLINICAL_TRIALS)
        is DirectIdentifier.OstiId -> listOf(ScientificSource.OSTI, ScientificSource.OPENALEX)
        is DirectIdentifier.GwEvent -> listOf(ScientificSource.GWOSC)
    }

    /** Computes the exact list of APIs to execute for the current preset, window, and query. */
    fun resolvePlan(
        query: String,
        preset: SubjectPreset = G,
        window: PublicationWindow = PublicationWindow.AnyTime,
        expandAll: Boolean = false,
        explicitSources: Collection<ScientificSource>? = null,
        subFilter: PresetSubFilter? = null,
        taxonomyNode: ScienceTaxonomyNode? = null,
    ): SearchRoutePlan {
        val identifier = DirectIdentifierParser.parse(query)
        if (identifier != null) {
            val idSources = sourcesForIdentifier(identifier)
            val (paused, ready) = idSources.partition { PerSourceGate.isPaused(it.displayName.lowercase()) }
            return SearchRoutePlan(
                preset = preset,
                window = window,
                directIdentifier = identifier,
                apiSources = ready.ifEmpty { idSources },
                skippedTimeless = emptyList(),
                skippedPaused = paused,
            )
        }

        val effectivePreset = taxonomyNode?.preset ?: subFilter?.preset ?: preset
        val candidates = when {
            !explicitSources.isNullOrEmpty() ->
                explicitSources.filter { it != ScientificSource.ALL && it != ScientificSource.WEB_SEARCH }.distinct()
            taxonomyNode != null && taxonomyNode.citigenSources.isNotEmpty() ->
                (taxonomyNode.citigenSources + setOf(ScientificSource.OPENALEX)).toList()
            subFilter != null && subFilter.apiSources.isNotEmpty() ->
                subFilter.apiSources.toList()
            else -> {
            val primary = profiles.values
                .filter { effectivePreset in it.primaryPresets }
                .map { it.source }
            val secondary = if (expandAll) {
                profiles.values.filter { effectivePreset in it.secondaryPresets }.map { it.source }
            } else {
                emptyList()
            }
            (primary + secondary).distinct()
            }
        }

        val skippedTimeless = mutableListOf<ScientificSource>()
        val skippedPaused = mutableListOf<ScientificSource>()
        val selected = mutableListOf<ScientificSource>()

        for (source in candidates) {
            val profile = profiles[source]
            if (window.skipsTimelessArchives && profile?.dateFilterMode == DateFilterMode.TIMELESS_ARCHIVE) {
                skippedTimeless += source
            } else if (PerSourceGate.isPaused(source.displayName.lowercase())) {
                skippedPaused += source
            } else {
                selected += source
            }
        }

        return SearchRoutePlan(
            preset = preset,
            window = window,
            directIdentifier = null,
            apiSources = selected,
            skippedTimeless = skippedTimeless,
            skippedPaused = skippedPaused,
        )
    }

    /** Optional HAL top-level domain hints keyed by SubjectPreset. */
    fun halDomainFilter(preset: SubjectPreset): List<String> = when (preset) {
        SubjectPreset.PHYSICS_CS_ENERGY -> listOf("phys", "math", "info", "spi")
        SubjectPreset.MEDICINE_BIO -> listOf("sdv")
        SubjectPreset.CHEMISTRY_MATERIALS -> listOf("chim")
        SubjectPreset.EARTH_CLIMATE_BIO -> listOf("sdu", "sde")
        SubjectPreset.PSYCHOLOGY_EDUCATION -> listOf("shs.psy", "shs.edu", "scco")
        SubjectPreset.ECONOMICS_LAW_POLICY -> listOf("shs.eco", "shs.droit", "shs.scipo")
        SubjectPreset.HISTORY_ARCHAEOLOGY -> listOf("shs.hist", "shs.archeo", "shs.anthro-se")
        SubjectPreset.HUMANITIES_ART_BOOKS -> listOf("shs.art", "shs.litt", "shs.phil", "shs.relig")
        SubjectPreset.GENERAL -> emptyList()
    }
}
