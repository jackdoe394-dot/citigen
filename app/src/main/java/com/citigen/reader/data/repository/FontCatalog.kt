package com.citigen.reader.data.repository

/**
 * Starter fonts for the offline picker. Every file comes from google/fonts;
 * several families are also curated by brabadu/awesome-fonts. Live search uses
 * [FontSearchRepository] to query both repositories for many more families.
 */
data class FontCatalogEntry(
    val id: String,
    val label: String,
    val fileName: String,
    val url: String,
    val source: String,
)

object FontCatalog {
    private const val GOOGLE_FONTS = "https://raw.githubusercontent.com/google/fonts/main"
    private const val GOOGLE = "google/fonts"
    private const val CURATED = "brabadu/awesome-fonts + google/fonts"

    val entries = listOf(
        FontCatalogEntry(
            id = "opensans_regular",
            label = "OpenSans Regular",
            fileName = "OpenSans-Regular.ttf",
            url = "$GOOGLE_FONTS/ofl/opensans/OpenSans%5Bwdth%2Cwght%5D.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "opensans_semibold",
            label = "OpenSans Semibold",
            fileName = "OpenSans-SemiBold.ttf",
            url = "$GOOGLE_FONTS/ofl/opensans/OpenSans%5Bwdth%2Cwght%5D.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "merriweather",
            label = "Merriweather",
            fileName = "Merriweather.ttf",
            url = "$GOOGLE_FONTS/ofl/merriweather/Merriweather%5Bopsz%2Cwdth%2Cwght%5D.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "roboto",
            label = "Roboto",
            fileName = "Roboto-Regular.ttf",
            url = "$GOOGLE_FONTS/ofl/roboto/Roboto%5Bwdth%2Cwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "caudex",
            label = "Caudex",
            fileName = "Caudex-Regular.ttf",
            url = "$GOOGLE_FONTS/ofl/caudex/Caudex-Regular.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "langar",
            label = "Langar",
            fileName = "Langar-Regular.ttf",
            url = "$GOOGLE_FONTS/ofl/langar/Langar-Regular.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "caveat",
            label = "Caveat",
            fileName = "Caveat.ttf",
            url = "$GOOGLE_FONTS/ofl/caveat/Caveat%5Bwght%5D.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "redditsans",
            label = "RedditSans",
            fileName = "RedditSans.ttf",
            url = "$GOOGLE_FONTS/ofl/redditsans/RedditSans%5Bwght%5D.ttf",
            source = GOOGLE,
        ),
        FontCatalogEntry(
            id = "inter",
            label = "Inter",
            fileName = "Inter.ttf",
            url = "$GOOGLE_FONTS/ofl/inter/Inter%5Bopsz%2Cwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "worksans",
            label = "WorkSans",
            fileName = "WorkSans.ttf",
            url = "$GOOGLE_FONTS/ofl/worksans/WorkSans%5Bwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "publicsans",
            label = "Public Sans",
            fileName = "PublicSans.ttf",
            url = "$GOOGLE_FONTS/ofl/publicsans/PublicSans%5Bwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "urbanist",
            label = "Urbanist",
            fileName = "Urbanist.ttf",
            url = "$GOOGLE_FONTS/ofl/urbanist/Urbanist%5Bwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "librefranklin",
            label = "Libre Franklin",
            fileName = "LibreFranklin.ttf",
            url = "$GOOGLE_FONTS/ofl/librefranklin/LibreFranklin%5Bwght%5D.ttf",
            source = CURATED,
        ),
        FontCatalogEntry(
            id = "barlow",
            label = "Barlow",
            fileName = "Barlow-Regular.ttf",
            url = "$GOOGLE_FONTS/ofl/barlow/Barlow-Regular.ttf",
            source = CURATED,
        ),
    )

    fun findByFileName(name: String): FontCatalogEntry? =
        entries.firstOrNull { it.fileName.equals(name, ignoreCase = true) }
}
