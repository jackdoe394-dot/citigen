package com.citigen.reader.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor

object ArtworkBrightness {
    /**
     * Returns a recommended scrim alpha in [0.42f, 0.78f].
     * Brighter paintings receive a darker scrim so foreground text stays legible.
     */
    fun scrimAlphaFor(bitmap: Bitmap?): Float {
        if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) return 0.60f
        // Hardware bitmaps cannot be read pixel by pixel; keep the neutral scrim.
        if (bitmap.config == Bitmap.Config.HARDWARE) return 0.60f
        val thumb = runCatching { Bitmap.createScaledBitmap(bitmap, 16, 16, true) }
            .getOrNull() ?: return 0.60f
        var luminanceSum = 0.0
        val total = thumb.width * thumb.height
        for (y in 0 until thumb.height) {
            for (x in 0 until thumb.width) {
                val pixel = runCatching { thumb.getPixel(x, y) }.getOrNull()
                if (pixel == null) {
                    if (thumb != bitmap) thumb.recycle()
                    return 0.60f
                }
                val r = AndroidColor.red(pixel) / 255.0
                val g = AndroidColor.green(pixel) / 255.0
                val b = AndroidColor.blue(pixel) / 255.0
                luminanceSum += (0.2126 * r + 0.7152 * g + 0.0722 * b)
            }
        }
        if (thumb != bitmap) thumb.recycle()
        val avgLuminance = (luminanceSum / total).toFloat().coerceIn(0f, 1f)
        return (0.42f + avgLuminance * 0.36f).coerceIn(0.42f, 0.78f)
    }
}
