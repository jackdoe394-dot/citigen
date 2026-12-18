package com.citigen.reader.art

import kotlinx.serialization.Serializable

/** Lightweight metadata for one public-domain artwork used by the wallpaper rotation. */
@Serializable
data class ArtPiece(
    val id: String,
    val title: String,
    val artist: String? = null,
    val cultureOrEra: String? = null,
    val source: String? = null,
    val imageUrl: String,
    /** Museum-written story about the work, when the source provides one. */
    val story: String? = null,
    val didYouKnow: String? = null,
    val artistBio: String? = null,
    val sourceUrl: String? = null,
    val imageCredit: String? = null,
)

/** How closely the generated Material palette follows the artwork's own colours. */
enum class ArtAccentStyle(val key: String, val label: String) {
    TONAL("tonal", "Tonal"),
    VIBRANT("vibrant", "Vibrant"),
    CONTENT("content", "Exact artwork"),
    ;

    companion object {
        fun from(value: String?): ArtAccentStyle =
            entries.firstOrNull { it.key == value?.trim()?.lowercase() } ?: TONAL
    }
}
