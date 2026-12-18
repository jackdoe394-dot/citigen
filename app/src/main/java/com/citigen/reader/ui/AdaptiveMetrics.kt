package com.citigen.reader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.ui.unit.sp
import kotlin.math.min

/** Material 3's 5 width breakpoints (including Large 1200dp & Extra-Large 1600dp). */
enum class AdaptiveWidthClass {
    ULTRA_COMPACT, // < 360 dp (Foldable cover screens like Z Fold6 cover, narrow split-screen)
    COMPACT,       // 360..599 dp (Standard & tall 20:9 phones)
    MEDIUM,        // 600..839 dp (8" mini tablets, unfolded foldables, portrait 10-11" tablets)
    EXPANDED,      // 840..1199 dp (Landscape 10-11" tablets, portrait 12-13" tablets)
    LARGE,         // 1200..1599 dp (Landscape 12-14.6" tablets: Tab S10 Ultra, Pad P12, MatePad Pro)
    EXTRA_LARGE,   // >= 1600 dp (Samsung DeX, desktop mode, tri-fold / external monitors)
}

/** Material 3's 3 height breakpoints. */
enum class AdaptiveHeightClass {
    COMPACT,  // < 480 dp (Phones in landscape)
    MEDIUM,   // 480..899 dp (Phones in portrait, tablets in landscape)
    EXPANDED, // >= 900 dp (Tablets in portrait, tall foldables)
}

enum class AdaptiveNavMode {
    SCROLLABLE_BOTTOM_DOCK, // Portrait phones & narrow cover screens (9+ buttons never wrap/squish)
    COMPACT_SIDE_RAIL,      // Landscape phones (height < 480 dp — protects vertical reading space)
    STANDARD_SIDE_RAIL,     // Foldables & 8"-12" tablets (600..1199 dp)
    PERMANENT_SIDE_DRAWER,  // Large/Ultra tablets & DeX (>= 1200 dp)
}

enum class DeviceFormProfile {
    NARROW_COVER_OR_SPLIT,
    PHONE_PORTRAIT,
    PHONE_LANDSCAPE,
    UNFOLDED_FOLDABLE,
    MINI_OR_PORTRAIT_TABLET,
    STANDARD_TABLET,
    LARGE_TABLET,
    ULTRA_TABLET_OR_DEX,
}

@Immutable
data class AdaptiveMetrics(
    val widthDp: Float,
    val heightDp: Float,
    val aspectRatio: Float,
    val widthClass: AdaptiveWidthClass,
    val heightClass: AdaptiveHeightClass,
    val formProfile: DeviceFormProfile,
    val navMode: AdaptiveNavMode,
    /** Width-based ratio vs 411 dp phone draft (clamped). */
    val wScale: Float,
    /** Height-based ratio vs 915 dp phone draft (clamped). */
    val hScale: Float,
    /** Balanced proportional scale (min-axis inspired by ScreenUtil .r, clamped for readability). */
    val scale: Float,
    /** Accessibility-aware font multiplier clamped so controls never shatter. */
    val fontScaleClamp: Float,
    val screenPadding: Dp,
    val itemSpacing: Dp,
    val cardPadding: Dp,
    val topBarHeight: Dp,
    val gridColumns: Int,
    val maxContentWidth: Dp,
    val navRailWidth: Dp,
) {
    /** Proportional dimension scaled by balanced ratio (recommended default). */
    fun r(baseDp: Float): Dp = (baseDp * scale).dp

    /** Width-proportional dimension. */
    fun w(baseDp: Float): Dp = (baseDp * wScale).dp

    /** Height-proportional dimension. */
    fun h(baseDp: Float): Dp = (baseDp * hScale).dp

    /** Proportional typography that respects system font scale without breaking layout bounds. */
    fun sp(baseSp: Float): TextUnit = (baseSp * scale * fontScaleClamp).sp

    /** Percentage of available window width (0f..1f). */
    fun sw(fraction: Float): Dp = (widthDp * fraction.coerceIn(0f, 1f)).dp

    /** Percentage of available window height (0f..1f). */
    fun sh(fraction: Float): Dp = (heightDp * fraction.coerceIn(0f, 1f)).dp

    /**
     * Computes optimal grid columns for any card minimum width, accounting for
     * side navigation rail/drawer width so cards never look cramped or overly wide.
     */
    fun columnsForMinCardWidth(minCardWidthDp: Float, maxColumns: Int = 4): Int {
        val navChrome = if (navMode == AdaptiveNavMode.SCROLLABLE_BOTTOM_DOCK) 0f else navRailWidth.value
        val contentCap = if (maxContentWidth == Dp.Infinity) widthDp else min(widthDp, maxContentWidth.value)
        val usableWidth = (contentCap - navChrome - screenPadding.value * 2f).coerceAtLeast(240f)
        return (usableWidth / minCardWidthDp).toInt().coerceIn(1, maxColumns)
    }
}

val LocalAdaptiveMetrics = staticCompositionLocalOf {
    computeAdaptiveMetrics(widthDp = 411f, heightDp = 915f, systemFontScale = 1f)
}

fun computeAdaptiveMetrics(
    widthDp: Float,
    heightDp: Float,
    systemFontScale: Float,
): AdaptiveMetrics {
    val safeW = widthDp.coerceAtLeast(280f)
    val safeH = heightDp.coerceAtLeast(320f)
    val aspect = safeW / safeH

    val widthClass = when {
        safeW < 360f -> AdaptiveWidthClass.ULTRA_COMPACT
        safeW < 600f -> AdaptiveWidthClass.COMPACT
        safeW < 840f -> AdaptiveWidthClass.MEDIUM
        safeW < 1200f -> AdaptiveWidthClass.EXPANDED
        safeW < 1600f -> AdaptiveWidthClass.LARGE
        else -> AdaptiveWidthClass.EXTRA_LARGE
    }

    val heightClass = when {
        safeH < 480f -> AdaptiveHeightClass.COMPACT
        safeH < 900f -> AdaptiveHeightClass.MEDIUM
        else -> AdaptiveHeightClass.EXPANDED
    }

    val isSquareFoldable = widthClass == AdaptiveWidthClass.MEDIUM && aspect in 0.78f..1.28f

    val formProfile = when {
        heightClass == AdaptiveHeightClass.COMPACT -> DeviceFormProfile.PHONE_LANDSCAPE
        widthClass == AdaptiveWidthClass.ULTRA_COMPACT -> DeviceFormProfile.NARROW_COVER_OR_SPLIT
        widthClass == AdaptiveWidthClass.COMPACT -> DeviceFormProfile.PHONE_PORTRAIT
        isSquareFoldable -> DeviceFormProfile.UNFOLDED_FOLDABLE
        widthClass == AdaptiveWidthClass.MEDIUM -> DeviceFormProfile.MINI_OR_PORTRAIT_TABLET
        widthClass == AdaptiveWidthClass.EXPANDED -> DeviceFormProfile.STANDARD_TABLET
        widthClass == AdaptiveWidthClass.LARGE -> DeviceFormProfile.LARGE_TABLET
        else -> DeviceFormProfile.ULTRA_TABLET_OR_DEX
    }

    val navMode = when {
        heightClass == AdaptiveHeightClass.COMPACT -> AdaptiveNavMode.COMPACT_SIDE_RAIL
        widthClass == AdaptiveWidthClass.ULTRA_COMPACT ||
            widthClass == AdaptiveWidthClass.COMPACT -> AdaptiveNavMode.SCROLLABLE_BOTTOM_DOCK
        widthClass == AdaptiveWidthClass.MEDIUM ||
            widthClass == AdaptiveWidthClass.EXPANDED -> AdaptiveNavMode.STANDARD_SIDE_RAIL
        else -> AdaptiveNavMode.PERMANENT_SIDE_DRAWER
    }

    // Proportional ratios anchored to a 411x915 dp phone baseline, strictly clamped per tier
    val rawWScale = (safeW / 411f).coerceIn(0.84f, 1.24f)
    val rawHScale = (safeH / 915f).coerceIn(0.84f, 1.22f)
    val balancedScale = when (formProfile) {
        DeviceFormProfile.NARROW_COVER_OR_SPLIT -> (safeW / 380f).coerceIn(0.84f, 0.90f)
        DeviceFormProfile.PHONE_PORTRAIT -> (safeW / 411f).coerceIn(0.88f, 0.98f)
        DeviceFormProfile.PHONE_LANDSCAPE -> 0.92f
        DeviceFormProfile.UNFOLDED_FOLDABLE -> 1.04f
        DeviceFormProfile.MINI_OR_PORTRAIT_TABLET -> 1.06f
        DeviceFormProfile.STANDARD_TABLET -> 1.10f
        DeviceFormProfile.LARGE_TABLET -> 1.14f
        DeviceFormProfile.ULTRA_TABLET_OR_DEX -> 1.16f
    }

    // Keep text accessible while preventing extreme system font scaling from cascading out of cards
    val fontClamp = when {
        systemFontScale <= 1.0f -> systemFontScale.coerceAtLeast(0.85f)
        else -> (1f + (systemFontScale - 1f) * 0.45f).coerceAtMost(1.22f)
    }

    val columns = when (formProfile) {
        DeviceFormProfile.NARROW_COVER_OR_SPLIT,
        DeviceFormProfile.PHONE_PORTRAIT -> 1
        DeviceFormProfile.PHONE_LANDSCAPE,
        DeviceFormProfile.UNFOLDED_FOLDABLE,
        DeviceFormProfile.MINI_OR_PORTRAIT_TABLET -> 2
        DeviceFormProfile.STANDARD_TABLET -> if (safeW >= 960f) 3 else 2
        DeviceFormProfile.LARGE_TABLET -> 3
        DeviceFormProfile.ULTRA_TABLET_OR_DEX -> 4
    }

    val maxContentWidth = when (formProfile) {
        DeviceFormProfile.NARROW_COVER_OR_SPLIT,
        DeviceFormProfile.PHONE_PORTRAIT,
        DeviceFormProfile.PHONE_LANDSCAPE -> Dp.Infinity
        DeviceFormProfile.UNFOLDED_FOLDABLE -> 780.dp
        DeviceFormProfile.MINI_OR_PORTRAIT_TABLET -> 820.dp
        DeviceFormProfile.STANDARD_TABLET -> 1040.dp
        DeviceFormProfile.LARGE_TABLET -> 1180.dp
        DeviceFormProfile.ULTRA_TABLET_OR_DEX -> 1280.dp
    }

    val navRailWidth = when (navMode) {
        AdaptiveNavMode.SCROLLABLE_BOTTOM_DOCK -> 0.dp
        AdaptiveNavMode.COMPACT_SIDE_RAIL -> 64.dp
        AdaptiveNavMode.STANDARD_SIDE_RAIL -> 84.dp
        AdaptiveNavMode.PERMANENT_SIDE_DRAWER -> if (widthClass == AdaptiveWidthClass.EXTRA_LARGE) 232.dp else 212.dp
    }

    val topBarHeight = when (heightClass) {
        AdaptiveHeightClass.COMPACT -> 48.dp
        else -> (56f * balancedScale).coerceIn(52f, 64f).dp
    }

    return AdaptiveMetrics(
        widthDp = safeW,
        heightDp = safeH,
        aspectRatio = aspect,
        widthClass = widthClass,
        heightClass = heightClass,
        formProfile = formProfile,
        navMode = navMode,
        wScale = rawWScale,
        hScale = rawHScale,
        scale = balancedScale,
        fontScaleClamp = fontClamp,
        screenPadding = (12f * balancedScale).coerceIn(10f, 20f).dp,
        itemSpacing = (8f * balancedScale).coerceIn(6f, 14f).dp,
        cardPadding = (12f * balancedScale).coerceIn(10f, 18f).dp,
        topBarHeight = topBarHeight,
        gridColumns = columns,
        maxContentWidth = maxContentWidth,
        navRailWidth = navRailWidth,
    )
}

/**
 * Wrap your root theme/NavHost once inside MainActivity. Uses BoxWithConstraints so
 * split-screen, HyperOS floating windows, foldables, and Samsung DeX update instantaneously.
 */
@Composable
fun ProvideCitigenAdaptiveMetrics(
    content: @Composable () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        val metrics = remember(widthDp, heightDp, fontScale) {
            computeAdaptiveMetrics(widthDp, heightDp, fontScale)
        }
        CompositionLocalProvider(LocalAdaptiveMetrics provides metrics) {
            content()
        }
    }
}

/**
 * Centers content cleanly on tablets/DeX without stretching lines across 14.6" screens,
 * while filling 100% width on phones with consistent proportional horizontal padding.
 */
@Composable
fun AdaptiveContentContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val metrics = LocalAdaptiveMetrics.current
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = metrics.maxContentWidth)
                .padding(horizontal = metrics.screenPadding),
        ) {
            content()
        }
    }
}

/**
 * Proportional Material 3 Typography driven by [AdaptiveMetrics.scale], ensuring
 * phones (Honor 200 Pro, Samsung, Huawei, OnePlus, Oppo, Motorola) never suffer
 * text cascading while tablets (Tab S9, MatePad Pro, Lenovo Tab P12, OnePlus Pad,
 * Honor MagicPad 2) scale up proportionally.
 */
fun AdaptiveMetrics.proportionalTypography(base: Typography = Typography()): Typography {
    fun scaleStyle(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.text.TextStyle {
        val scaledFont = if (style.fontSize != TextUnit.Unspecified) {
            (style.fontSize.value * scale).sp
        } else {
            style.fontSize
        }
        val scaledLine = if (style.lineHeight != TextUnit.Unspecified) {
            (style.lineHeight.value * scale).sp
        } else {
            style.lineHeight
        }
        return style.copy(fontSize = scaledFont, lineHeight = scaledLine)
    }
    return Typography(
        displayLarge = scaleStyle(base.displayLarge),
        displayMedium = scaleStyle(base.displayMedium),
        displaySmall = scaleStyle(base.displaySmall),
        headlineLarge = scaleStyle(base.headlineLarge),
        headlineMedium = scaleStyle(base.headlineMedium),
        headlineSmall = scaleStyle(base.headlineSmall),
        titleLarge = scaleStyle(base.titleLarge),
        titleMedium = scaleStyle(base.titleMedium),
        titleSmall = scaleStyle(base.titleSmall),
        bodyLarge = scaleStyle(base.bodyLarge),
        bodyMedium = scaleStyle(base.bodyMedium),
        bodySmall = scaleStyle(base.bodySmall),
        labelLarge = scaleStyle(base.labelLarge),
        labelMedium = scaleStyle(base.labelMedium),
        labelSmall = scaleStyle(base.labelSmall),
    )
}
