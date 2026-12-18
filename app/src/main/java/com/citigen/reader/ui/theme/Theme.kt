package com.citigen.reader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.citigen.reader.data.repository.ReaderSettings
import com.citigen.reader.data.repository.ReaderTheme

private val SepiaColorScheme = lightColorScheme(
    primary = Color(0xFF6D4C41),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8D3C0),
    onPrimaryContainer = Color(0xFF3B2A20),
    secondary = Color(0xFF8D6E63),
    background = Color(0xFFF6EFDF),
    onBackground = Color(0xFF3D3229),
    surface = Color(0xFFFBF5E8),
    onSurface = Color(0xFF3D3229),
    surfaceVariant = Color(0xFFEDE0C8),
    onSurfaceVariant = Color(0xFF5C4B36),
)

/** Derives a complete scheme from a page palette without introducing new hues. */
private fun paletteColorScheme(theme: ReaderTheme, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = Color(theme.pageForeground),
        onPrimary = Color(theme.pageBackground),
        primaryContainer = Color(theme.pageBackground),
        onPrimaryContainer = Color(theme.pageForeground),
        secondary = Color(theme.pageForeground),
        background = Color(theme.pageBackground),
        onBackground = Color(theme.pageForeground),
        surface = Color(theme.pageBackground),
        onSurface = Color(theme.pageForeground),
        surfaceVariant = Color(theme.pageBackground),
        onSurfaceVariant = Color(theme.pageForeground).copy(alpha = 0.75f),
    )
} else {
    lightColorScheme(
        primary = Color(theme.pageForeground),
        onPrimary = Color(theme.pageBackground),
        background = Color(theme.pageBackground),
        onBackground = Color(theme.pageForeground),
        surface = Color(theme.pageBackground),
        onSurface = Color(theme.pageForeground),
        surfaceVariant = Color(theme.pageBackground),
        onSurfaceVariant = Color(theme.pageForeground).copy(alpha = 0.75f),
    )
}

@Composable
fun CitigenTheme(
    settings: ReaderSettings,
    artworkAccent: ArtworkAccentConfig? = null,
    content: @Composable () -> Unit,
) {
    CitigenTheme(
        theme = settings.theme,
        artworkAccent = artworkAccent,
        content = content,
    )
}

@Composable
fun CitigenTheme(
    theme: ReaderTheme,
    artworkAccent: ArtworkAccentConfig? = null,
    content: @Composable () -> Unit,
) {
    val colorScheme = when (theme) {
        ReaderTheme.LIGHT -> paletteColorScheme(ReaderTheme.LIGHT, dark = false)
        ReaderTheme.SEPIA -> SepiaColorScheme
        ReaderTheme.DARK, ReaderTheme.BLACK, ReaderTheme.AMBER,
        ReaderTheme.NIGHT_RED, ReaderTheme.CHARCOAL,
        -> paletteColorScheme(theme, dark = true)
        ReaderTheme.SYSTEM ->
            if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    }
    val dark = when (theme) {
        ReaderTheme.LIGHT, ReaderTheme.SEPIA -> false
        ReaderTheme.SYSTEM -> isSystemInDarkTheme()
        else -> true
    }

    MaterialTheme(
        colorScheme = animatedArtworkScheme(colorScheme, artworkAccent, dark),
        content = content,
    )
}
