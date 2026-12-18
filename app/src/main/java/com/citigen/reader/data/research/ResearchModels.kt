package com.citigen.reader.data.research

import com.citigen.reader.data.scientific.ScientificSource

/**
 * Subject of a research resource. They are intentionally separate - Physics is
 * not Astronomy, Chemistry is not Biology - and one resource can carry many.
 */
enum class ResearchSubject(val label: String) {
    RELIGION("Religion"),
    MYTHOLOGY("Mythology"),
    FOLKTALES("Folktales"),
    HISTORY("History"),
    ARCHAEOLOGY("Archaeology"),
    DAILY_LIFE("Daily life"),
    ANTHROPOLOGY("Anthropology"),
    LANGUAGE_LITERATURE("Language & literature"),
    ART("Art"),
    GEOGRAPHY("Geography"),
    LAW_POLITICS("Law & politics"),
    ECONOMY("Economy"),
    MEDICINE("Medicine"),
    SCIENCE("Science"),
    PHYSICS("Physics"),
    ASTRONOMY("Astronomy"),
    CHEMISTRY("Chemistry"),
    BIOLOGY("Biology"),
    PHILOSOPHY("Philosophy"),
    ARCHIVES("Archives"),
    EDUCATION("Education"),
    MULTIDISCIPLINARY("Multidisciplinary"),
    OPEN_DATA("Open data"),
}

/** Region is a property of a civilization, but a filter of its own. */
enum class ResearchRegion(val label: String) {
    MESOPOTAMIA_NEAR_EAST("Mesopotamia & Near East"),
    NORTH_AFRICA_NILE("North Africa & Nile Valley"),
    SUB_SAHARAN_AFRICA("Sub-Saharan Africa"),
    MEDITERRANEAN_WESTERN_EUROPE("Mediterranean & Western Europe"),
    EASTERN_NORTHERN_EUROPE("Eastern, Northern Europe & Carpathians"),
    STEPPE_CENTRAL_ASIA_CAUCASUS("Steppe, Central Asia & Caucasus"),
    SOUTH_ASIA("South Asia"),
    EAST_ASIA("East Asia"),
    SOUTHEAST_ASIA("Southeast Asia"),
    NORTH_AMERICA_ARCTIC("North America & Arctic"),
    MESOAMERICA_CARIBBEAN("Mesoamerica & Caribbean"),
    SOUTH_AMERICA("South America (Andes & Amazon)"),
    OCEANIA_AUSTRALIA("Oceania & Australia"),
}

enum class ResearchResourceKind {
    /** A database or archive you open in a browser. */
    WEB_DIRECTORY,

    /** The app can run this search itself through [apiSource]. */
    API_ENGINE,
}

/**
 * One entry of the research directory: a database, archive or in-app search
 * engine. Every entry is equal - there is no "primary source" privilege.
 */
data class ResearchResource(
    val id: String,
    val name: String,
    val url: String,
    val description: String,
    val subjects: Set<ResearchSubject>,
    /** Fine-grained themes, used by the Themes filter. */
    val themes: List<String> = emptyList(),
    val kind: ResearchResourceKind = ResearchResourceKind.WEB_DIRECTORY,
    /** Set when the Science screen can execute a real search for this entry. */
    val apiSource: ScientificSource? = null,
)

/** A civilization and the resources linked to it. Region stays a separate field. */
data class Civilization(
    val id: String,
    val name: String,
    val region: ResearchRegion,
    val resourceIds: List<String>,
)
