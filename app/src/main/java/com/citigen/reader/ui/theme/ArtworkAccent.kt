package com.citigen.reader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import com.citigen.reader.art.ArtAccentStyle
import com.citigen.reader.art.ArtImageCache
import com.citigen.reader.art.ArtWallpaperStore
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ArtworkAccentConfig(
    val seedColor: Color,
    val style: ArtAccentStyle,
)

/** Generates an accent set from the active Arkivism artwork; reading surfaces stay untouched. */
fun artworkAccentScheme(
    base: ColorScheme,
    config: ArtworkAccentConfig,
    dark: Boolean,
): ColorScheme {
    val hct = Hct.fromInt(config.seedColor.toArgb())
    val scheme = when (config.style) {
        ArtAccentStyle.TONAL -> SchemeTonalSpot(hct, dark, 0.0)
        ArtAccentStyle.VIBRANT -> SchemeVibrant(hct, dark, 0.0)
        ArtAccentStyle.CONTENT -> SchemeContent(hct, dark, 0.0)
    }
    return base.copy(
        primary = Color(scheme.primary),
        onPrimary = Color(scheme.onPrimary),
        primaryContainer = Color(scheme.primaryContainer),
        onPrimaryContainer = Color(scheme.onPrimaryContainer),
        secondary = Color(scheme.secondary),
        onSecondary = Color(scheme.onSecondary),
        secondaryContainer = Color(scheme.secondaryContainer),
        onSecondaryContainer = Color(scheme.onSecondaryContainer),
        tertiary = Color(scheme.tertiary),
        onTertiary = Color(scheme.onTertiary),
        tertiaryContainer = Color(scheme.tertiaryContainer),
        onTertiaryContainer = Color(scheme.onTertiaryContainer),
    )
}

@Composable
fun animatedArtworkScheme(
    base: ColorScheme,
    config: ArtworkAccentConfig?,
    dark: Boolean,
): ColorScheme {
    if (config == null) return base
    return artworkAccentScheme(base, config, dark)
}

/**
 * Collects the active Arkivism artwork and the user's accent choice, then samples
 * a 128 px thumbnail off the main thread.
 */
@Composable
fun rememberArtworkAccentConfig(
    enabled: Boolean,
    store: ArtWallpaperStore,
    cache: ArtImageCache,
): ArtworkAccentConfig? {
    val current by store.currentArtPieceFlow.collectAsStateWithLifecycle(initialValue = null)
    val style by store.accentStyleFlow.collectAsStateWithLifecycle(initialValue = ArtAccentStyle.VIBRANT)
    var seed by remember { mutableStateOf<Color?>(null) }

    LaunchedEffect(current?.id, enabled) {
        if (!enabled || current == null) {
            seed = null
            return@LaunchedEffect
        }
        val piece = current ?: return@LaunchedEffect
        val sampled = withContext(Dispatchers.IO) {
            if (!cache.exists(piece.id)) {
                cache.getOrDownload(piece.id, piece.imageUrl)
            }
            val bitmap = cache.decodeThumbnail(piece.id, 128)
            val swatch = bitmap?.let { image ->
                Palette.from(image).generate().let { palette ->
                    palette.vibrantSwatch
                        ?: palette.lightVibrantSwatch
                        ?: palette.darkVibrantSwatch
                        ?: palette.mutedSwatch
                        ?: palette.dominantSwatch
                }
            }
            swatch?.rgb?.let(::Color)
        }
        seed = sampled
    }

    return if (enabled) seed?.let { ArtworkAccentConfig(it, style) } else null
}
