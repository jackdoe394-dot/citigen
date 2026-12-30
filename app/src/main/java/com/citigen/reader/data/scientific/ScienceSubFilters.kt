package com.citigen.reader.data.scientific

import com.citigen.reader.data.research.ResearchSubject

/**
 * Focused sub-discipline filter inside a SubjectPreset.
 * Covers all 46 CITIGEN APIs and 23 ResearchSubject categories—much broader than Didakt.
 */
data class PresetSubFilter(
    val id: String,
    val preset: SubjectPreset,
    val label: String,
    val apiSources: Set<ScientificSource> = emptySet(),
    val webSubjects: Set<ResearchSubject> = emptySet(),
    val arxivCategories: List<String> = emptyList(),
    val halDomains: List<String> = emptyList(),
)

object ScienceSubFilters {
    val all: List<PresetSubFilter> = listOf(
        // General
        PresetSubFilter("gen_oa", SubjectPreset.GENERAL, "Open Access Core",
            setOf(ScientificSource.OPENALEX, ScientificSource.DOAJ, ScientificSource.OPENAIRE, ScientificSource.HAL, ScientificSource.ZENODO)),
        PresetSubFilter("gen_preprints", SubjectPreset.GENERAL, "Preprints & Reports",
            setOf(ScientificSource.ARXIV, ScientificSource.BIORXIV_MEDRXIV, ScientificSource.PSYARXIV, ScientificSource.HAL, ScientificSource.OSTI)),
        PresetSubFilter("gen_citation", SubjectPreset.GENERAL, "Citation Indexes",
            setOf(ScientificSource.OPENALEX, ScientificSource.CROSSREF, ScientificSource.SEMANTIC_SCHOLAR, ScientificSource.SCOPUS, ScientificSource.LENS)),

        // Physics, Math, CS & Energy
        PresetSubFilter("phy_ai", SubjectPreset.PHYSICS_CS_ENERGY, "AI & Computing",
            setOf(ScientificSource.ARXIV, ScientificSource.OPENALEX, ScientificSource.SEMANTIC_SCHOLAR, ScientificSource.HAL),
            arxivCategories = listOf("cs.AI", "cs.LG", "cs.CL", "cs.CV", "cs.SE"), halDomains = listOf("info")),
        PresetSubFilter("phy_astro", SubjectPreset.PHYSICS_CS_ENERGY, "Astro & Gravity",
            setOf(ScientificSource.NASA_ADS, ScientificSource.GWOSC, ScientificSource.ARXIV, ScientificSource.OPENALEX),
            setOf(ResearchSubject.ASTRONOMY), arxivCategories = listOf("astro-ph", "gr-qc"), halDomains = listOf("phys.astr")),
        PresetSubFilter("phy_energy", SubjectPreset.PHYSICS_CS_ENERGY, "Energy & Labs",
            setOf(ScientificSource.OSTI, ScientificSource.OPENALEX, ScientificSource.ZENODO, ScientificSource.HAL),
            arxivCategories = listOf("physics", "nucl-ex", "nucl-th"), halDomains = listOf("phys", "spi")),
        PresetSubFilter("phy_math", SubjectPreset.PHYSICS_CS_ENERGY, "Math & Theory",
            setOf(ScientificSource.ARXIV, ScientificSource.SCHOLARPEDIA, ScientificSource.HAL, ScientificSource.OPENALEX),
            arxivCategories = listOf("math", "math-ph", "stat"), halDomains = listOf("math")),

        // Medicine & Life Sciences
        PresetSubFilter("med_peer", SubjectPreset.MEDICINE_BIO, "Peer-Reviewed",
            setOf(ScientificSource.PUBMED, ScientificSource.EUROPE_PMC, ScientificSource.ELIFE, ScientificSource.OPENALEX, ScientificSource.DOAJ),
            setOf(ResearchSubject.MEDICINE, ResearchSubject.BIOLOGY)),
        PresetSubFilter("med_preprints", SubjectPreset.MEDICINE_BIO, "bioRxiv / medRxiv",
            setOf(ScientificSource.BIORXIV_MEDRXIV, ScientificSource.EUROPE_PMC, ScientificSource.HAL)),
        PresetSubFilter("med_trials", SubjectPreset.MEDICINE_BIO, "Clinical Trials",
            setOf(ScientificSource.CLINICAL_TRIALS, ScientificSource.PUBMED, ScientificSource.EUROPE_PMC)),

        // Chemistry & Materials
        PresetSubFilter("chem_compounds", SubjectPreset.CHEMISTRY_MATERIALS, "Compounds (PubChem)",
            setOf(ScientificSource.PUBCHEM, ScientificSource.OPENALEX, ScientificSource.EUROPE_PMC),
            setOf(ResearchSubject.CHEMISTRY)),
        PresetSubFilter("chem_materials", SubjectPreset.CHEMISTRY_MATERIALS, "Materials & Energy",
            setOf(ScientificSource.OSTI, ScientificSource.OPENALEX, ScientificSource.CROSSREF, ScientificSource.ZENODO),
            halDomains = listOf("chim")),

        // Earth, Climate & Biodiversity
        PresetSubFilter("earth_geo", SubjectPreset.EARTH_CLIMATE_BIO, "Geology & Water (USGS)",
            setOf(ScientificSource.USGS, ScientificSource.OSTI, ScientificSource.OPENALEX, ScientificSource.ZENODO),
            setOf(ResearchSubject.GEOGRAPHY), halDomains = listOf("sdu")),
        PresetSubFilter("earth_species", SubjectPreset.EARTH_CLIMATE_BIO, "Species & Taxonomy",
            setOf(ScientificSource.GBIF, ScientificSource.CATALOGUE_OF_LIFE, ScientificSource.OPENALEX, ScientificSource.ELIFE),
            setOf(ResearchSubject.BIOLOGY)),
        PresetSubFilter("earth_climate", SubjectPreset.EARTH_CLIMATE_BIO, "Climate & Ecology",
            setOf(ScientificSource.OPENALEX, ScientificSource.USGS, ScientificSource.OPENAIRE, ScientificSource.DOAJ, ScientificSource.WORLD_BANK),
            setOf(ResearchSubject.GEOGRAPHY, ResearchSubject.BIOLOGY), halDomains = listOf("sde")),

        // Psychology, Brain & Education
        PresetSubFilter("psych_preprints", SubjectPreset.PSYCHOLOGY_EDUCATION, "Psychology & Cognition",
            setOf(ScientificSource.PSYARXIV, ScientificSource.EUROPE_PMC, ScientificSource.SCHOLARPEDIA, ScientificSource.OPENALEX, ScientificSource.HAL),
            halDomains = listOf("shs.psy", "scco")),
        PresetSubFilter("psych_edu", SubjectPreset.PSYCHOLOGY_EDUCATION, "Education (ERIC)",
            setOf(ScientificSource.ERIC, ScientificSource.OPENALEX, ScientificSource.DOAJ, ScientificSource.HAL),
            setOf(ResearchSubject.EDUCATION), halDomains = listOf("shs.edu")),

        // Economics, Law & Public Policy
        PresetSubFilter("econ_dev", SubjectPreset.ECONOMICS_LAW_POLICY, "Development & Finance",
            setOf(ScientificSource.WORLD_BANK, ScientificSource.OPENALEX, ScientificSource.OPENAIRE, ScientificSource.CROSSREF),
            setOf(ResearchSubject.ECONOMY), halDomains = listOf("shs.eco")),
        PresetSubFilter("econ_law", SubjectPreset.ECONOMICS_LAW_POLICY, "Law & Regulation",
            setOf(ScientificSource.FEDERAL_REGISTER, ScientificSource.OPENALEX, ScientificSource.DOAJ, ScientificSource.OPENEDITION),
            setOf(ResearchSubject.LAW_POLITICS), halDomains = listOf("shs.droit", "shs.scipo")),

        // History, Archaeology & Ancient World (CITIGEN specialty)
        PresetSubFilter("hist_ane", SubjectPreset.HISTORY_ARCHAEOLOGY, "Near East & Cuneiform",
            setOf(ScientificSource.ORACC, ScientificSource.CDLI, ScientificSource.PLEIADES, ScientificSource.OPEN_CONTEXT),
            setOf(ResearchSubject.HISTORY, ResearchSubject.ARCHAEOLOGY)),
        PresetSubFilter("hist_papyri", SubjectPreset.HISTORY_ARCHAEOLOGY, "Papyri & Classics",
            setOf(ScientificSource.PAPYRI, ScientificSource.PLEIADES, ScientificSource.OPENEDITION, ScientificSource.HAL),
            setOf(ResearchSubject.HISTORY, ResearchSubject.ARCHAEOLOGY, ResearchSubject.LANGUAGE_LITERATURE)),
        PresetSubFilter("hist_arch", SubjectPreset.HISTORY_ARCHAEOLOGY, "Field Archaeology",
            setOf(ScientificSource.OPEN_CONTEXT, ScientificSource.TDAR, ScientificSource.PLEIADES, ScientificSource.OPENALEX),
            setOf(ResearchSubject.ARCHAEOLOGY, ResearchSubject.ANTHROPOLOGY), halDomains = listOf("shs.archeo")),
        PresetSubFilter("hist_press", SubjectPreset.HISTORY_ARCHAEOLOGY, "Historic Press & Archives",
            setOf(ScientificSource.CHRONICLING_AMERICA, ScientificSource.TROVE, ScientificSource.DPLA, ScientificSource.EUROPEANA, ScientificSource.LIBRARY_OF_CONGRESS),
            setOf(ResearchSubject.ARCHIVES, ResearchSubject.HISTORY, ResearchSubject.DAILY_LIFE)),

        // Humanities, Classics, Art & Books (CITIGEN specialty)
        PresetSubFilter("hum_religion", SubjectPreset.HUMANITIES_ART_BOOKS, "Religion & Sacred Texts",
            setOf(ScientificSource.SEFARIA, ScientificSource.CHINESE_TEXT, ScientificSource.OPENEDITION, ScientificSource.HAL),
            setOf(ResearchSubject.RELIGION, ResearchSubject.MYTHOLOGY, ResearchSubject.PHILOSOPHY), halDomains = listOf("shs.relig", "shs.phil")),
        PresetSubFilter("hum_art", SubjectPreset.HUMANITIES_ART_BOOKS, "Museums & Art History",
            setOf(ScientificSource.MET_MUSEUM, ScientificSource.SMITHSONIAN, ScientificSource.EUROPEANA, ScientificSource.DPLA),
            setOf(ResearchSubject.ART, ResearchSubject.ARCHIVES), halDomains = listOf("shs.art")),
        PresetSubFilter("hum_books", SubjectPreset.HUMANITIES_ART_BOOKS, "Literature & Open Books",
            setOf(ScientificSource.GUTENBERG, ScientificSource.OPENEDITION, ScientificSource.LIBRARY_OF_CONGRESS, ScientificSource.PRIMARY_SOURCES),
            setOf(ResearchSubject.LANGUAGE_LITERATURE, ResearchSubject.FOLKTALES), halDomains = listOf("shs.litt")),
    )

    fun forPreset(preset: SubjectPreset): List<PresetSubFilter> = all.filter { it.preset == preset }
    fun byId(id: String?): PresetSubFilter? = id?.let { key -> all.firstOrNull { it.id == key } }
}
