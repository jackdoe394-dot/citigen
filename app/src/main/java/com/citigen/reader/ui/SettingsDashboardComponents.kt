package com.citigen.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.citigen.reader.ui.theme.AppThemeCatalog
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.LocalizedText as Text

enum class SettingsSubWindow {
    DASHBOARD,
    AI_HUB,
    THEMES,
    SCIENCE_DBS,
    FONTS_DICTIONARY_GOALS,
    GENERAL_BACKUP_DIAGNOSTICS,
    CONTACT,
}

object ExecutiveSettingsTokens {
    val ScreenBgTop = Color(0xFF0D1117)
    val ScreenBgBottom = Color(0xFF090D13)
    val ScreenBrush = Brush.verticalGradient(listOf(ScreenBgTop, ScreenBgBottom))
    val CardSurface = Color(0xFF151B24)
    val CardBorder = Color(0xFF263042)
    val IconWellSurface = Color(0xFF1C2432)
    val IconWellBorder = Color(0xFF2D384D)
    val BadgeSurface = Color(0xFF1D2533)
    val BadgeBorder = Color(0xFF313E54)
    val BadgeText = Color(0xFFD8E0EA)
    val PrimaryText = Color(0xFFFFFFFF)
    val BodyText = Color(0xFFD8E0EA)
    val TelemetryText = Color(0xFF9AA5B4)
    val ChevronTint = Color(0xFF9AA5B4)
}

@Composable
fun ExecutiveBadgePill(
    text: String,
    showLock: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = appTheme.backgroundTop.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, appTheme.cardBorder),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
            if (showLock) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = appTheme.accent,
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = "[ $text ]",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                ),
                color = ExecutiveSettingsTokens.BodyText,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ExecutiveTypographyGlyph(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier,
    ) {
        androidx.compose.material3.Text(
            text = "A",
            color = tint,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Serif,
        )
        Spacer(Modifier.width(2.dp))
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .height(15.dp)
                .background(tint.copy(alpha = 0.85f)),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDashboardTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badges: List<Pair<String, Boolean>> = emptyList(),
    statusSummary: String? = null,
    customIcon: (@Composable () -> Unit)? = null,
    footerContent: (@Composable () -> Unit)? = null,
) {
    val appTheme = LocalAppTheme.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = appTheme.cardSurface.copy(alpha = 0.44f),
        border = BorderStroke(1.dp, appTheme.cardBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Top)
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(appTheme.backgroundTop.copy(alpha = 0.42f))
                    .border(1.dp, appTheme.cardBorder, RoundedCornerShape(10.dp)),
            ) {
                if (customIcon != null) {
                    customIcon()
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = ExecutiveSettingsTokens.PrimaryText,
                    )
                    badges.forEach { (badgeLabel, hasLock) ->
                        ExecutiveBadgePill(text = badgeLabel, showLock = hasLock)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    color = ExecutiveSettingsTokens.BodyText,
                )
                if (!statusSummary.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = statusSummary,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = ExecutiveSettingsTokens.TelemetryText,
                    )
                }
                if (footerContent != null) {
                    Spacer(Modifier.height(10.dp))
                    footerContent()
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = ExecutiveSettingsTokens.TelemetryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun ExecutiveSettingsTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(appTheme.cardSurface.copy(alpha = 0.46f))
            .statusBarsPadding()
            .padding(top = 16.dp, bottom = 10.dp, start = 8.dp, end = 8.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = ExecutiveSettingsTokens.PrimaryText,
            )
        }
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = ExecutiveSettingsTokens.PrimaryText,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                ),
                color = appTheme.accent,
            )
        }
    }
}

@Composable
fun SettingsSubWindowHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = appTheme.cardSurface.copy(alpha = 0.44f),
        border = BorderStroke(1.dp, appTheme.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = ExecutiveSettingsTokens.PrimaryText,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ExecutiveSettingsTokens.PrimaryText,
                )
                Text(
                    text = "RETURN TO READER SETTINGS OVERVIEW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 0.9.sp,
                    ),
                    color = ExecutiveSettingsTokens.TelemetryText,
                )
            }
        }
    }
}

@Composable
fun VividAppThemesPickerSection(
    selectedPresetId: String,
    customAccentArgb: Long,
    customSurfaceArgb: Long,
    onSelectPreset: (String) -> Unit,
    onUpdateCustomPalette: (accentArgb: Long, surfaceArgb: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    var accentHue by remember { mutableFloatStateOf(212f) }
    var surfaceHue by remember { mutableFloatStateOf(215f) }
    var surfaceRichness by remember { mutableFloatStateOf(0.28f) }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = appTheme.backgroundTop.copy(alpha = 0.38f),
            border = BorderStroke(1.dp, appTheme.cardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Theme scope rules",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ExecutiveSettingsTokens.PrimaryText,
                )
                Text(
                    "• App Themes: applied ONLY to Settings, News, Find books, Science, AI, Radio, and Audiobooks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutiveSettingsTokens.BodyText,
                )
                Text(
                    "• Art Themes: managed in Art & culture, applied ONLY to Home and Library.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutiveSettingsTokens.TelemetryText,
                )
                Text(
                    "• Reading & News Themes: EPUB, PDF, DjVu, and News articles keep their own themes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutiveSettingsTokens.TelemetryText,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            "Curated Aesthetic Themes (21)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = ExecutiveSettingsTokens.PrimaryText,
        )
        Spacer(Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            AppThemeCatalog.presets.forEach { preset ->
                val isSelected = selectedPresetId == preset.id
                Box(
                    modifier = Modifier
                        .width(142.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(preset.backgroundBrush())
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) Color.White else preset.cardBorder,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectPreset(preset.id) }
                        .padding(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.matchParentSize()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(preset.accent))
                            Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(preset.secondary))
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = preset.category.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "Custom Color Spectrum Bar",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = ExecutiveSettingsTokens.PrimaryText,
        )
        Spacer(Modifier.height(8.dp))

        val quickExecutiveColors = listOf(
            Color(0xFF58A6FF), Color(0xFFFACC15), Color(0xFF10B981), Color(0xFF60A5FA),
            Color(0xFF94A3B8), Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFA78BFA),
            Color(0xFFFB923C), Color(0xFFF472B6),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            quickExecutiveColors.forEach { swatch ->
                val argb = swatch.toArgb().toLong() and 0xFFFFFFFFL
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(swatch)
                        .border(
                            width = if (selectedPresetId == AppThemeCatalog.CUSTOM_ID && customAccentArgb == argb) 2.dp else 1.dp,
                            color = if (selectedPresetId == AppThemeCatalog.CUSTOM_ID && customAccentArgb == argb) Color.White else appTheme.cardBorder,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable {
                            val surface = AppThemeCatalog.fromHsv(surfaceHue, 0.45f, surfaceRichness.coerceIn(0.14f, 0.55f))
                            onUpdateCustomPalette(argb, surface.toArgb().toLong() and 0xFFFFFFFFL)
                        },
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Accent color spectrum", style = MaterialTheme.typography.labelMedium, color = ExecutiveSettingsTokens.BodyText)
        Slider(
            value = accentHue,
            onValueChange = { h ->
                accentHue = h
                val accent = AppThemeCatalog.fromHsv(accentHue, 0.85f, 0.96f)
                val surface = AppThemeCatalog.fromHsv(surfaceHue, 0.45f, surfaceRichness.coerceIn(0.14f, 0.55f))
                onUpdateCustomPalette(
                    accent.toArgb().toLong() and 0xFFFFFFFFL,
                    surface.toArgb().toLong() and 0xFFFFFFFFL,
                )
            },
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = appTheme.accent),
        )

        Text("Background color spectrum", style = MaterialTheme.typography.labelMedium, color = ExecutiveSettingsTokens.BodyText)
        Slider(
            value = surfaceHue,
            onValueChange = { h ->
                surfaceHue = h
                val accent = AppThemeCatalog.fromHsv(accentHue, 0.85f, 0.96f)
                val surface = AppThemeCatalog.fromHsv(surfaceHue, 0.45f, surfaceRichness.coerceIn(0.14f, 0.55f))
                onUpdateCustomPalette(
                    accent.toArgb().toLong() and 0xFFFFFFFFL,
                    surface.toArgb().toLong() and 0xFFFFFFFFL,
                )
            },
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = appTheme.accent),
        )

        Text("Background vibrancy", style = MaterialTheme.typography.labelMedium, color = ExecutiveSettingsTokens.BodyText)
        Slider(
            value = surfaceRichness,
            onValueChange = { v ->
                surfaceRichness = v
                val accent = AppThemeCatalog.fromHsv(accentHue, 0.85f, 0.96f)
                val surface = AppThemeCatalog.fromHsv(surfaceHue, 0.45f, surfaceRichness.coerceIn(0.14f, 0.55f))
                onUpdateCustomPalette(
                    accent.toArgb().toLong() and 0xFFFFFFFFL,
                    surface.toArgb().toLong() and 0xFFFFFFFFL,
                )
            },
            valueRange = 0.14f..0.55f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = appTheme.accent),
        )
    }
}
