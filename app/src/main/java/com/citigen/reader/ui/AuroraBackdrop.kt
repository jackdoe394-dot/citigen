package com.citigen.reader.ui
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import kotlin.math.*

@Composable
fun AuroraBackdrop(modifier: Modifier = Modifier) {
    val tr = rememberInfiniteTransition(label = "aurora")
    val twoPi = (2.0 * PI).toFloat()
    val p1 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "p1")
    val p2 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(19000, easing = LinearEasing)), label = "p2")
    val p3 = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(23000, easing = LinearEasing)), label = "p3")
    val cc = tr.animateFloat(0f, twoPi, infiniteRepeatable(tween(17000, easing = LinearEasing)), label = "cc")
    Box(modifier.drawBehind {
        val w = size.width; val h = size.height
        if (w <= 0f || h <= 0f) return@drawBehind
        val a1 = p1.value; val a2 = p2.value; val a3 = p3.value; val c = cc.value
        val bA = ((sin(c) + 1f) * 0.5f).coerceIn(0f, 1f)
        val bB = ((cos(c * 0.85f + 1.2f) + 1f) * 0.5f).coerceIn(0f, 1f)
        val m = max(w, h)
        drawRect(Brush.linearGradient(listOf(
            lerp(Color(0xFF070B16), Color(0xFF0D0A1E), bA),
            Color(0xFF090D18),
            lerp(Color(0xFF07131E), Color(0xFF100B1C), bB),
        ), Offset.Zero, Offset(w, h)))
        fun orb(x: Float, y: Float, r: Float, col: Color, al: Float) {
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = al), col.copy(alpha = al * 0.42f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        }
        orb(w * (0.25f + 0.22f * cos(a1)), h * (0.22f + 0.16f * sin(a1)), m * 0.68f, lerp(Color(0xFF2B6CFF), Color(0xFF06B6D4), bA), 0.36f)
        orb(w * (0.78f + 0.18f * sin(a2)), h * (0.42f + 0.22f * cos(a2)), m * 0.64f, lerp(Color(0xFF7C3AED), Color(0xFFA855F7), bB), 0.32f)
        orb(w * (0.34f + 0.24f * sin(a3 + 0.8f)), h * (0.78f + 0.14f * cos(a3)), m * 0.62f, lerp(Color(0xFFEC4899), Color(0xFF6366F1), bA), 0.26f)
        orb(w * (0.66f + 0.20f * cos(a2 + 2.1f)), h * (0.18f + 0.18f * sin(a3 + 1.5f)), m * 0.52f, lerp(Color(0xFF14B8A6), Color(0xFF38BDF8), bB), 0.22f)
    })
}
