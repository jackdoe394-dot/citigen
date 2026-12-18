package com.citigen.reader.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * 21 Curated Aesthetic App Themes inspired by internetaesthetics.com
 * (Executive & Editorial, Atmospheric & Aero, Cyber & Synth) + Custom Spectrum Palette.
 *
 * STRICT 3-TIER THEME SCOPE:
 * - App Themes (this file): Settings, Find books, Science, AI, Radio, Audiobooks ONLY.
 * - Art Themes (Art & culture): Home and Library ONLY.
 * - Reading Themes (EPUB / PDF / DjVu) & News Theme: Inside their own implementations ONLY.
 */
data class AppThemePreset(
    val id: String,
    val name: String,
    val category: String,
    val accent: Color,
    val secondary: Color,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val cardSurface: Color,
    val cardBorder: Color = Color.White.copy(alpha = 0.16f),
) {
    fun backgroundBrush(): Brush = Brush.verticalGradient(listOf(backgroundTop, backgroundBottom))
}

val LocalAppTheme = staticCompositionLocalOf { AppThemeCatalog.presets.first() }

object AppThemeCatalog {
    const val CUSTOM_ID = "custom"
    const val DEFAULT_ID = "executive_obsidian"

    val presets: List<AppThemePreset> = listOf(
        // --- Executive & Editorial ---
        AppThemePreset("executive_obsidian", "Executive Obsidian", "Executive", Color(0xFF58A6FF), Color(0xFF3FB950), Color(0xFF0D1117), Color(0xFF090D13), Color(0xFF151B24), Color(0xFF263042)),
        AppThemePreset("swiss_grid", "Swiss International Grid", "Executive", Color(0xFFEF4444), Color(0xFFF8FAFC), Color(0xFF18181B), Color(0xFF09090B), Color(0xFF222226), Color(0xFF3F3F46)),
        AppThemePreset("bauhaus_primary", "Bauhaus Primary", "Executive", Color(0xFF3B82F6), Color(0xFFEAB308), Color(0xFF1E293B), Color(0xFF0F172A), Color(0xFF263349), Color(0xFF3B4D6B)),
        AppThemePreset("dark_academia", "Dark Academia", "Executive", Color(0xFFD97706), Color(0xFFFDE68A), Color(0xFF271B14), Color(0xFF140D09), Color(0xFF33241B), Color(0xFF523B2D)),
        AppThemePreset("art_deco_noir", "Art Deco Noir", "Executive", Color(0xFFFBBF24), Color(0xFF34D399), Color(0xFF111827), Color(0xFF070A12), Color(0xFF1A2336), Color(0xFF3B475E)),
        AppThemePreset("brutalist_mono", "Brutalist Monochrome", "Executive", Color(0xFFE2E8F0), Color(0xFF94A3B8), Color(0xFF141414), Color(0xFF080808), Color(0xFF1F1F1F), Color(0xFF383838)),
        AppThemePreset("pure_amoled", "Pure AMOLED", "Executive", Color(0xFF38BDF8), Color(0xFFA78BFA), Color(0xFF000000), Color(0xFF05070B), Color(0xFF0E131D), Color(0xFF1F2937)),

        // --- Atmospheric & Aero ---
        AppThemePreset("frutiger_aero", "Frutiger Aero Glass", "Atmospheric", Color(0xFF22D3EE), Color(0xFF4ADE80), Color(0xFF0B3B49), Color(0xFF06232E), Color(0xFF114B5C), Color(0xFF23728A)),
        AppThemePreset("solarpunk_botanical", "Solarpunk Botanical", "Atmospheric", Color(0xFF34D399), Color(0xFFFACC15), Color(0xFF103629), Color(0xFF081F17), Color(0xFF174737), Color(0xFF286B54)),
        AppThemePreset("nordic_frost", "Nordic Frost", "Atmospheric", Color(0xFF60A5FA), Color(0xFF2DD4BF), Color(0xFF162A3E), Color(0xFF0C1824), Color(0xFF1E3750), Color(0xFF325475)),
        AppThemePreset("y2k_chrome", "Y2K Chrome", "Atmospheric", Color(0xFF93C5FD), Color(0xFFE879F9), Color(0xFF1B2541), Color(0xFF0E1426), Color(0xFF243154), Color(0xFF3D4F80)),
        AppThemePreset("lofi_midnight", "Lo-Fi Midnight", "Atmospheric", Color(0xFFC084FC), Color(0xFFF472B6), Color(0xFF221A38), Color(0xFF120D21), Color(0xFF2D234A), Color(0xFF483A70)),

        // --- Cyber & Synth ---
        AppThemePreset("cyberpunk_tokyo", "Cyberpunk Tokyo", "Cyber", Color(0xFF22D3EE), Color(0xFFF43F5E), Color(0xFF161338), Color(0xFF0A081E), Color(0xFF211C4F), Color(0xFF3B3280)),
        AppThemePreset("synthwave_dusk", "Synthwave Dusk", "Cyber", Color(0xFFFB7185), Color(0xFFFBBF24), Color(0xFF35143B), Color(0xFF1A091F), Color(0xFF461B4E), Color(0xFF6E2D7A)),
        AppThemePreset("matrix_phosphor", "Matrix Phosphor", "Cyber", Color(0xFF4ADE80), Color(0xFF22C55E), Color(0xFF071F12), Color(0xFF030F08), Color(0xFF0C2E1B), Color(0xFF185232)),
        AppThemePreset("vaporwave_twilight", "Vaporwave Twilight", "Cyber", Color(0xFFF472B6), Color(0xFF2DD4BF), Color(0xFF2B1947), Color(0xFF160B29), Color(0xFF38225C), Color(0xFF56378A)),
        AppThemePreset("cassette_futurism", "Cassette Futurism", "Cyber", Color(0xFFFB923C), Color(0xFFFACC15), Color(0xFF291D16), Color(0xFF140E0A), Color(0xFF38281E), Color(0xFF594030)),
        AppThemePreset("deep_space", "Deep Space", "Cyber", Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFF0B1736), Color(0xFF050B1C), Color(0xFF11224D), Color(0xFF203A7A)),
        AppThemePreset("neo_noir_crimson", "Neo-Noir Crimson", "Cyber", Color(0xFFFB7185), Color(0xFFF87171), Color(0xFF2B1117), Color(0xFF14070A), Color(0xFF3B1820), Color(0xFF612835)),
        AppThemePreset("cyber_bunker", "Cyber-Bunker", "Cyber", Color(0xFFFACC15), Color(0xFF38BDF8), Color(0xFF1C2229), Color(0xFF0E1216), Color(0xFF262F38), Color(0xFF3C4957)),
        AppThemePreset("minimalist_paper", "Minimalist Ink", "Cyber", Color(0xFF7DD3FC), Color(0xFFA5B4FC), Color(0xFF18202C), Color(0xFF0D1219), Color(0xFF212B3B), Color(0xFF35445C)),
    )

    fun fromHsv(hue: Float, saturation: Float, value: Float): Color {
        val c = android.graphics.Color.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)))
        return Color(c)
    }

    fun resolve(
        presetId: String,
        customAccentArgb: Long,
        customSurfaceArgb: Long,
    ): AppThemePreset {
        if (presetId == CUSTOM_ID) {
            val accent = Color(customAccentArgb)
            val surface = Color(customSurfaceArgb)
            return AppThemePreset(
                id = CUSTOM_ID,
                name = "Custom Palette",
                category = "Custom",
                accent = accent,
                secondary = accent.copy(alpha = 0.85f),
                backgroundTop = surface,
                backgroundBottom = Color(
                    red = (surface.red * 0.58f).coerceIn(0f, 1f),
                    green = (surface.green * 0.58f).coerceIn(0f, 1f),
                    blue = (surface.blue * 0.58f).coerceIn(0f, 1f),
                    alpha = 1f,
                ),
                cardSurface = Color(
                    red = (surface.red * 0.85f + 0.05f).coerceIn(0f, 1f),
                    green = (surface.green * 0.85f + 0.05f).coerceIn(0f, 1f),
                    blue = (surface.blue * 0.85f + 0.05f).coerceIn(0f, 1f),
                    alpha = 0.94f,
                ),
                cardBorder = accent.copy(alpha = 0.35f),
            )
        }
        return presets.firstOrNull { it.id == presetId } ?: presets.first()
    }
}
