package com.citigen.reader.ui
import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import com.citigen.reader.ui.theme.AppThemePreset
import com.citigen.reader.ui.theme.LocalAppTheme
import kotlin.math.*

private fun Color.shiftHue(deg: Float, boostVal: Boolean = false): Color {
    val hsv = FloatArray(3).also { AndroidColor.colorToHSV(toArgb(), it) }
    hsv[0] = (hsv[0] + deg % 360f + 360f) % 360f
    if (hsv[1] >= 0.12f) hsv[1] = (hsv[1] * 1.05f).coerceIn(0.45f, 1f)
    if (boostVal) hsv[2] = hsv[2].coerceIn(0.48f, 1f)
    return Color(AndroidColor.HSVToColor(hsv))
}
@Composable
fun AuroraBackdrop(appTheme: AppThemePreset = LocalAppTheme.current, modifier: Modifier = Modifier) {
    val tr = rememberInfiniteTransition(label = "aurora")
    val twoPi = (2.0 * PI).toFloat()
    val p1 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "p1")
    val p2 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(19000, easing = LinearEasing)), label = "p2")
    val p3 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(23000, easing = LinearEasing)), label = "p3")
    val cc = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(17000, easing = LinearEasing)), label = "cc")
    val bgHsv = FloatArray(3).also { AndroidColor.colorToHSV(appTheme.backgroundTop.toArgb(), it) }
    val boost = 0.90f + (bgHsv[1] * bgHsv[2]).coerceIn(0f, 1f) * 0.45f
    Box(modifier.drawBehind {
        val w = size.width; val h = size.height; if (w <= 0f || h <= 0f) return@drawBehind
        val a1 = p1.value; val a2 = p2.value; val a3 = p3.value; val c = cc.value
        val bA = ((sin(c) + 1f) * 0.5f).coerceIn(0f, 1f); val bB = ((cos(c * 0.85f + 1.2f) + 1f) * 0.5f).coerceIn(0f, 1f)
        val m = max(w, h)
        drawRect(Brush.linearGradient(listOf(
            lerp(appTheme.backgroundTop, appTheme.backgroundBottom, 0.35f + 0.25f * bA),
            appTheme.backgroundBottom,
            lerp(appTheme.backgroundBottom, appTheme.backgroundTop, 0.35f + 0.30f * bB),
        ), Offset.Zero, Offset(w, h)))
        fun orb(x: Float, y: Float, r: Float, col: Color, al: Float) {
            val a = (al * boost).coerceAtMost(0.58f)
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a), col.copy(alpha = a * 0.42f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        }
        orb(w * (0.25f + 0.22f * cos(a1)), h * (0.22f + 0.16f * sin(a1)), m * 0.68f, lerp(appTheme.accent, appTheme.accent.shiftHue(45f, true), bA), 0.40f)
        orb(w * (0.78f + 0.18f * sin(a2)), h * (0.42f + 0.22f * cos(a2)), m * 0.64f, lerp(appTheme.secondary, appTheme.accent.shiftHue(-55f, true), bB), 0.35f)
        orb(w * (0.34f + 0.24f * sin(a3 + 0.8f)), h * (0.78f + 0.14f * cos(a3)), m * 0.62f, lerp(appTheme.accent.shiftHue(125f, true), appTheme.backgroundTop.shiftHue(25f, true), bA), 0.30f)
        orb(w * (0.66f + 0.20f * cos(a2 + 2.1f)), h * (0.18f + 0.18f * sin(a3 + 1.5f)), m * 0.52f, lerp(appTheme.secondary.shiftHue(-35f, true), appTheme.accent.shiftHue(85f, true), bB), 0.26f)
    })
}
