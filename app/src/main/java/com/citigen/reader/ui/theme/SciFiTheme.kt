package com.citigen.reader.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.citigen.reader.ui.LocalAdaptiveMetrics
import com.citigen.reader.ui.proportionalTypography

/**
 * Local theme for the Home command deck only.
 *
 * The old cyan/green/amber telemetry palette was removed: this is now a
 * neutral monochrome scheme. The three accent names are kept for source
 * compatibility with the screens that reference them, but carry no hue.
 */
val SciFiCyan = Color(0xFFEDEDED)
val SciFiGreen = Color(0xFFC4C4C4)
val SciFiAmber = Color(0xFF9E9E9E)
val SciFiBackground = Color(0xFF0B0B0B)
val SciFiPanel = Color(0x99181818)
val SciFiPanelStrong = Color(0xEE141414)
val SciFiBorder = Color(0x33FFFFFF)
val SciFiMuted = Color(0xFFB3B3B3)

private val SciFiColorScheme = darkColorScheme(
    primary = SciFiCyan,
    onPrimary = Color(0xFF101010),
    primaryContainer = Color(0xFF2C2C2C),
    onPrimaryContainer = Color(0xFFF2F2F2),
    secondary = SciFiGreen,
    onSecondary = Color(0xFF141414),
    secondaryContainer = Color(0xFF232323),
    onSecondaryContainer = Color(0xFFEAEAEA),
    tertiary = SciFiAmber,
    onTertiary = Color(0xFF141414),
    tertiaryContainer = Color(0xFF1E1E1E),
    onTertiaryContainer = Color(0xFFDDDDDD),
    background = SciFiBackground,
    onBackground = Color(0xFFF2F2F2),
    surface = SciFiPanelStrong,
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = SciFiPanel,
    onSurfaceVariant = SciFiMuted,
    outline = SciFiBorder,
)

@Composable
fun SciFiTheme(
    artworkAccent: ArtworkAccentConfig? = null,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = animatedArtworkScheme(SciFiColorScheme, artworkAccent, dark = true),
        content = content,
    )
}

/**
 * App-wide shell for every non-reader screen. It always has a dark base and
 * pure white text; the current artwork may only tint the accent roles, never
 * the text or the reading surfaces. With no artwork the base is OLED black.
 */
@Composable
fun ArtworkAppTheme(
    artworkAccent: ArtworkAccentConfig? = null,
    content: @Composable () -> Unit,
) {
    val base = SciFiColorScheme.copy(
        background = Color.Black,
        onBackground = Color.White,
        surface = SciFiPanelStrong,
        onSurface = Color.White,
        surfaceVariant = SciFiPanel,
        onSurfaceVariant = Color.White,
    )
    val metrics = LocalAdaptiveMetrics.current
    MaterialTheme(
        colorScheme = animatedArtworkScheme(base, artworkAccent, dark = true),
        typography = metrics.proportionalTypography(),
        content = content,
    )
}
