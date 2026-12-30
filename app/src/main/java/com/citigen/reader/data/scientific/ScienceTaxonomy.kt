package com.citigen.reader.data.scientific

import android.content.Context
import com.citigen.reader.data.research.ResearchSubject

enum class TaxonomyLevel { DOMAIN, FIELD, SUBFIELD }

/** Unified taxonomy spanning 26 STEM/academic fields, 250+ subfields, AND CITIGEN's native disciplines. */
data class ScienceTaxonomyNode(
    val id: String,
    val parentId: String?,
    val code: String,
    val name: String,
    val level: TaxonomyLevel,
    val preset: SubjectPreset,
    val openAlexFilter: String? = null,
    val arxivCategories: List<String> = emptyList(),
    val halDomains: List<String> = emptyList(),
    val elifeSubjects: List<String> = emptyList(),
    val psyarxivSubjects: List<String> = emptyList(),
    val ostiSubjects: List<String> = emptyList(),
    val usgsPhrases: List<String> = emptyList(),
    val doajTerms: List<String> = emptyList(),
    val epmcPhrases: List<String> = emptyList(),
    val citigenSources: Set<ScientificSource> = emptySet(),
    val citigenWebSubjects: Set<ResearchSubject> = emptySet(),
    val isCitigenNative: Boolean = false,
)

class ScienceTaxonomyCatalog(val nodes: List<ScienceTaxonomyNode>) {
    private val byId = nodes.associateBy { it.id }
    val fields: List<ScienceTaxonomyNode> = nodes.filter { it.level == TaxonomyLevel.FIELD }
    val subfields: List<ScienceTaxonomyNode> = nodes.filter { it.level == TaxonomyLevel.SUBFIELD }

    fun findById(id: String?): ScienceTaxonomyNode? = id?.let(byId::get)
    fun childrenOf(parentId: String): List<ScienceTaxonomyNode> = nodes.filter { it.parentId == parentId }
    fun forPreset(preset: SubjectPreset): List<ScienceTaxonomyNode> =
        nodes.filter { it.level != TaxonomyLevel.DOMAIN && (preset == SubjectPreset.GENERAL || it.preset == preset) }

    fun search(query: String, limit: Int = 40): List<ScienceTaxonomyNode> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return fields.take(limit)
        return nodes.asSequence()
            .filter { it.level != TaxonomyLevel.DOMAIN }
            .filter { it.name.lowercase().contains(q) || it.code.lowercase().contains(q) || it.preset.displayName.lowercase().contains(q) }
            .sortedWith(compareByDescending<ScienceTaxonomyNode> { it.name.lowercase().startsWith(q) }.thenBy { it.level.ordinal }.thenBy { it.name })
            .take(limit).toList()
    }
}

object ScienceTaxonomy {
    @Volatile private var cached: ScienceTaxonomyCatalog? = null

    fun load(context: Context): ScienceTaxonomyCatalog = cached ?: synchronized(this) {
        cached ?: run {
            val am = context.applicationContext.assets
            fun read(name: String): String = runCatching { am.open("science_taxonomy/$name").bufferedReader().use { it.readText() } }.getOrDefault("")
            parse(read("subjects.tsv"), read("repositories.tsv"), read("doaj.tsv"), read("europe-pmc.tsv")).also { cached = it }
        }
    }

    fun parse(subjectsTsv: String, reposTsv: String, doajTsv: String, epmcTsv: String): ScienceTaxonomyCatalog {
        val repoMap = HashMap<String, MutableMap<String, MutableList<String>>>()
        reposTsv.lineSequence().drop(1).forEach { line ->
            val p = line.split('\t'); if (p.size < 3) return@forEach
            val prov = p[1].substringBefore(':')
            val vals = p[2].split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "-" }
            repoMap.getOrPut(p[0]) { HashMap() }.getOrPut(prov) { mutableListOf() }.addAll(vals)
        }
        val doajMap = HashMap<String, List<String>>()
        doajTsv.lineSequence().drop(1).forEach { line ->
            val p = line.split('\t'); if (p.size < 4) return@forEach
            doajMap[p[0]] = p[3].split('|').map { it.trim() }.filter { it.isNotEmpty() && it != "-" }
        }
        val epmcMap = HashMap<String, List<String>>()
        epmcTsv.lineSequence().drop(1).forEach { line ->
            val p = line.split('\t'); if (p.size < 3) return@forEach
            epmcMap[p[0]] = p[2].split('|').map { it.trim() }.filter { it.isNotEmpty() && it != "-" }
        }

        val rawRows = subjectsTsv.lineSequence().drop(1).mapNotNull { line ->
            val p = line.split('\t'); if (p.size < 7) null else p
        }.toList()
        val parentOf = rawRows.associate { it[0] to it[1].takeIf { v -> v != "-" } }
        val oaOf = rawRows.associate { it[0] to it[3].takeIf { v -> v != "-" } }

        fun oaToFilter(oa: String?): String? = when {
            oa == null -> null
            oa.startsWith("subfield:") -> "primary_topic.subfield.id:subfields/${oa.substringAfter(':')}"
            oa.startsWith("field:") -> "primary_topic.field.id:fields/${oa.substringAfter(':')}"
            oa.startsWith("domain:") -> "primary_topic.domain.id:domains/${oa.substringAfter(':')}"
            else -> null
        }

        fun resolvePreset(id: String, name: String): SubjectPreset {
            val low = name.lowercase()
            if (listOf("archaeol", "archeol", "histor", "classics", "papyro", "cuneiform", "ancient", "anthropol").any(low::contains))
                return SubjectPreset.HISTORY_ARCHAEOLOGY
            if (listOf("relig", "myth", "philosoph", "literature", "visual arts", "music", "linguist").any(low::contains))
                return SubjectPreset.HUMANITIES_ART_BOOKS
            if ("education" in low) return SubjectPreset.PSYCHOLOGY_EDUCATION
            var cur: String? = id
            while (cur != null) {
                when (oaOf[cur]) {
                    "field:16", "field:25", "field:15" -> return SubjectPreset.CHEMISTRY_MATERIALS
                    "field:19", "field:23", "field:11" -> return SubjectPreset.EARTH_CLIMATE_BIO
                    "field:17", "field:21", "field:22", "field:26", "field:31" -> return SubjectPreset.PHYSICS_CS_ENERGY
                    "field:13", "field:24", "field:27", "field:28", "field:29", "field:30", "field:34", "field:35", "field:36" -> return SubjectPreset.MEDICINE_BIO
                    "field:32" -> return SubjectPreset.PSYCHOLOGY_EDUCATION
                    "field:14", "field:18", "field:20", "field:33" -> return SubjectPreset.ECONOMICS_LAW_POLICY
                    "field:12" -> return SubjectPreset.HUMANITIES_ART_BOOKS
                }
                cur = parentOf[cur]
            }
            return SubjectPreset.GENERAL
        }

        val parsed = rawRows.map { p ->
            val id = p[0]; val parent = p[1].takeIf { it != "-" }; val oa = p[3].takeIf { it != "-" }
            val level = when {
                parent == null -> TaxonomyLevel.DOMAIN
                oa?.startsWith("field:") == true -> TaxonomyLevel.FIELD
                else -> TaxonomyLevel.SUBFIELD
            }
            val repos = repoMap[id].orEmpty()
            ScienceTaxonomyNode(
                id = id, parentId = parent, code = p[2], name = p[6].trim(), level = level,
                preset = resolvePreset(id, p[6]), openAlexFilter = oaToFilter(oa),
                arxivCategories = p[4].split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "-" },
                halDomains = repos["hal"].orEmpty(), elifeSubjects = repos["elife"].orEmpty(),
                psyarxivSubjects = repos["psyarxiv"].orEmpty(), ostiSubjects = repos["osti"].orEmpty(),
                usgsPhrases = repos["usgs"].orEmpty(), doajTerms = doajMap[id].orEmpty(), epmcPhrases = epmcMap[id].orEmpty(),
            )
        }
        return ScienceTaxonomyCatalog(parsed + citigenNativeNodes())
    }

    /** Extended CITIGEN disciplines & subfields beyond Didakt's STEM-only catalog. */
    fun citigenNativeNodes(): List<ScienceTaxonomyNode> = listOf(
        ScienceTaxonomyNode("c_hist", null, "cit.HIST", "Ancient World & Archaeology (CITIGEN)", TaxonomyLevel.FIELD, SubjectPreset.HISTORY_ARCHAEOLOGY,
            citigenSources = setOf(ScientificSource.PLEIADES, ScientificSource.OPEN_CONTEXT, ScientificSource.TDAR, ScientificSource.ORACC, ScientificSource.CDLI, ScientificSource.PAPYRI),
            citigenWebSubjects = setOf(ResearchSubject.HISTORY, ResearchSubject.ARCHAEOLOGY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hist_ane", "c_hist", "cit.ANE", "Ancient Near East & Cuneiform", TaxonomyLevel.SUBFIELD, SubjectPreset.HISTORY_ARCHAEOLOGY,
            citigenSources = setOf(ScientificSource.ORACC, ScientificSource.CDLI, ScientificSource.PLEIADES, ScientificSource.OPEN_CONTEXT),
            citigenWebSubjects = setOf(ResearchSubject.HISTORY, ResearchSubject.ARCHAEOLOGY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hist_pap", "c_hist", "cit.PAP", "Papyrology & Classical Epigraphy", TaxonomyLevel.SUBFIELD, SubjectPreset.HISTORY_ARCHAEOLOGY,
            citigenSources = setOf(ScientificSource.PAPYRI, ScientificSource.PLEIADES, ScientificSource.OPENEDITION, ScientificSource.HAL),
            citigenWebSubjects = setOf(ResearchSubject.HISTORY, ResearchSubject.LANGUAGE_LITERATURE), isCitigenNative = true),
        ScienceTaxonomyNode("c_hist_arch", "c_hist", "cit.ARCH", "Field Archaeology & Artifacts", TaxonomyLevel.SUBFIELD, SubjectPreset.HISTORY_ARCHAEOLOGY,
            halDomains = listOf("shs.archeo"), citigenSources = setOf(ScientificSource.OPEN_CONTEXT, ScientificSource.TDAR, ScientificSource.PLEIADES, ScientificSource.OPENALEX),
            citigenWebSubjects = setOf(ResearchSubject.ARCHAEOLOGY, ResearchSubject.ANTHROPOLOGY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hist_press", "c_hist", "cit.PRESS", "Historic Newspapers & Archival Press", TaxonomyLevel.SUBFIELD, SubjectPreset.HISTORY_ARCHAEOLOGY,
            citigenSources = setOf(ScientificSource.CHRONICLING_AMERICA, ScientificSource.TROVE, ScientificSource.DPLA, ScientificSource.EUROPEANA, ScientificSource.LIBRARY_OF_CONGRESS),
            citigenWebSubjects = setOf(ResearchSubject.ARCHIVES, ResearchSubject.HISTORY, ResearchSubject.DAILY_LIFE), isCitigenNative = true),
        ScienceTaxonomyNode("c_hum", null, "cit.HUM", "World Religions, Art & Classical Texts (CITIGEN)", TaxonomyLevel.FIELD, SubjectPreset.HUMANITIES_ART_BOOKS,
            citigenSources = setOf(ScientificSource.SEFARIA, ScientificSource.CHINESE_TEXT, ScientificSource.MET_MUSEUM, ScientificSource.SMITHSONIAN, ScientificSource.GUTENBERG, ScientificSource.OPENEDITION),
            citigenWebSubjects = setOf(ResearchSubject.RELIGION, ResearchSubject.MYTHOLOGY, ResearchSubject.ART, ResearchSubject.LANGUAGE_LITERATURE), isCitigenNative = true),
        ScienceTaxonomyNode("c_hum_rel", "c_hum", "cit.REL", "Sacred Texts & Comparative Religion", TaxonomyLevel.SUBFIELD, SubjectPreset.HUMANITIES_ART_BOOKS,
            halDomains = listOf("shs.relig"), citigenSources = setOf(ScientificSource.SEFARIA, ScientificSource.CHINESE_TEXT, ScientificSource.OPENEDITION, ScientificSource.HAL),
            citigenWebSubjects = setOf(ResearchSubject.RELIGION, ResearchSubject.MYTHOLOGY, ResearchSubject.PHILOSOPHY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hum_east", "c_hum", "cit.EAST", "East Asian Classics & Philosophy", TaxonomyLevel.SUBFIELD, SubjectPreset.HUMANITIES_ART_BOOKS,
            citigenSources = setOf(ScientificSource.CHINESE_TEXT, ScientificSource.OPENEDITION, ScientificSource.OPENALEX, ScientificSource.GUTENBERG),
            citigenWebSubjects = setOf(ResearchSubject.PHILOSOPHY, ResearchSubject.LANGUAGE_LITERATURE, ResearchSubject.HISTORY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hum_myth", "c_hum", "cit.MYTH", "Mythology, Folktales & Ethnography", TaxonomyLevel.SUBFIELD, SubjectPreset.HUMANITIES_ART_BOOKS,
            halDomains = listOf("shs.anthro-se"), citigenSources = setOf(ScientificSource.OPENEDITION, ScientificSource.HAL, ScientificSource.GUTENBERG, ScientificSource.DPLA),
            citigenWebSubjects = setOf(ResearchSubject.MYTHOLOGY, ResearchSubject.FOLKTALES, ResearchSubject.ANTHROPOLOGY), isCitigenNative = true),
        ScienceTaxonomyNode("c_hum_art", "c_hum", "cit.ART", "Art History & Museum Collections", TaxonomyLevel.SUBFIELD, SubjectPreset.HUMANITIES_ART_BOOKS,
            halDomains = listOf("shs.art"), citigenSources = setOf(ScientificSource.MET_MUSEUM, ScientificSource.SMITHSONIAN, ScientificSource.EUROPEANA, ScientificSource.DPLA),
            citigenWebSubjects = setOf(ResearchSubject.ART, ResearchSubject.ARCHIVES), isCitigenNative = true),
        ScienceTaxonomyNode("c_bio_tax", null, "cit.SPECIES", "Biodiversity & Species Taxonomy (GBIF / CoL)", TaxonomyLevel.FIELD, SubjectPreset.EARTH_CLIMATE_BIO,
            citigenSources = setOf(ScientificSource.GBIF, ScientificSource.CATALOGUE_OF_LIFE, ScientificSource.ELIFE, ScientificSource.OPENALEX),
            citigenWebSubjects = setOf(ResearchSubject.BIOLOGY), isCitigenNative = true),
        ScienceTaxonomyNode("c_chem_pub", null, "cit.PUBCHEM", "Chemical Compounds & Pharmacology (PubChem)", TaxonomyLevel.FIELD, SubjectPreset.CHEMISTRY_MATERIALS,
            citigenSources = setOf(ScientificSource.PUBCHEM, ScientificSource.EUROPE_PMC, ScientificSource.OPENALEX),
            citigenWebSubjects = setOf(ResearchSubject.CHEMISTRY, ResearchSubject.MEDICINE), isCitigenNative = true),
        ScienceTaxonomyNode("c_med_nct", null, "cit.TRIALS", "Clinical Trials & Interventions (NCT)", TaxonomyLevel.FIELD, SubjectPreset.MEDICINE_BIO,
            citigenSources = setOf(ScientificSource.CLINICAL_TRIALS, ScientificSource.PUBMED, ScientificSource.EUROPE_PMC),
            citigenWebSubjects = setOf(ResearchSubject.MEDICINE), isCitigenNative = true),
        ScienceTaxonomyNode("c_phy_gw", null, "cit.GW", "Gravitational Waves & Astrophysics (GWOSC / ADS)", TaxonomyLevel.FIELD, SubjectPreset.PHYSICS_CS_ENERGY,
            arxivCategories = listOf("astro-ph", "gr-qc"), citigenSources = setOf(ScientificSource.GWOSC, ScientificSource.NASA_ADS, ScientificSource.ARXIV, ScientificSource.OPENALEX),
            citigenWebSubjects = setOf(ResearchSubject.ASTRONOMY, ResearchSubject.PHYSICS), isCitigenNative = true),
        ScienceTaxonomyNode("c_law_fed", null, "cit.LAW", "Law, Regulation & Development Policy", TaxonomyLevel.FIELD, SubjectPreset.ECONOMICS_LAW_POLICY,
            halDomains = listOf("shs.droit", "shs.eco"), citigenSources = setOf(ScientificSource.FEDERAL_REGISTER, ScientificSource.WORLD_BANK, ScientificSource.OPENALEX, ScientificSource.DOAJ),
            citigenWebSubjects = setOf(ResearchSubject.LAW_POLITICS, ResearchSubject.ECONOMY), isCitigenNative = true),
    )
}
