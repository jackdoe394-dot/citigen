package com.citigen.reader.ui

/**
 * Reference shorter-side width in dp for the current window.
 * Retained for the SettingsScreen display profile readout.
 */
fun effectiveReferenceShortSideDp(
    naturalShortSideDp: Float,
    profile: DeviceProfile?,
): Float {
    if (naturalShortSideDp <= 0f) return 0f
    if (profile == null || profile.kind == DeviceKind.FOLDABLE) return naturalShortSideDp
    val tolerance = if (profile.kind == DeviceKind.TABLET) 0.12f else 0.06f
    val catalogue = profile.shortSideDp.toFloat()
    return catalogue.coerceIn(
        naturalShortSideDp * (1f - tolerance),
        naturalShortSideDp * (1f + tolerance),
    )
}
