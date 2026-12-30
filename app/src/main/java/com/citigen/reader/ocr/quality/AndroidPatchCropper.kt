package com.citigen.reader.ocr.quality
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

object AndroidPatchCropper {
  fun extractBinaryGrid(pageIndex: Int, bmp: Bitmap, gw: Int = OddEvenChromeMask.W, gh: Int = OddEvenChromeMask.H): BinaryPageGrid {
    val sc = Bitmap.createScaledBitmap(bmp, gw, gh, true)
    return try {
      val px = IntArray(gw * gh)
      sc.getPixels(px, 0, gw, 0, 0, gw, gh)
      OddEvenChromeMask.buildBinaryGrid(pageIndex, px, gw, gh, gw, gh)
    } finally { if (sc !== bmp) sc.recycle() }
  }
  fun cropTokenToJpegBytes(bmp: Bitmap, box: NormBox, maxH: Int = 64, quality: Int = 85): ByteArray {
    val bw = bmp.width; val bh = bmp.height; val rL = (box.left * bw).toInt(); val rT = (box.top * bh).toInt()
    val rR = (box.right * bw).toInt(); val rB = (box.bottom * bh).toInt(); val bH = (rB - rT).coerceAtLeast(1)
    val pX = (bH * 0.14f).toInt().coerceAtLeast(3); val pY = (bH * 0.18f).toInt().coerceAtLeast(3)
    val x = (rL - pX).coerceIn(0, (bw - 1).coerceAtLeast(0)); val y = (rT - pY).coerceIn(0, (bh - 1).coerceAtLeast(0))
    val x2 = (rR + pX).coerceIn(x + 1, bw); val y2 = (rB + pY).coerceIn(y + 1, bh)
    val crop = Bitmap.createBitmap(bmp, x, y, x2 - x, y2 - y)
    val outBmp = if (crop.height > maxH) {
      val sw = ((crop.width.toFloat() / crop.height) * maxH).toInt().coerceAtLeast(1)
      Bitmap.createScaledBitmap(crop, sw, maxH, true).also { if (it !== crop && crop !== bmp) crop.recycle() }
    } else crop
    return try { ByteArrayOutputStream().use { outBmp.compress(Bitmap.CompressFormat.JPEG, quality, it); it.toByteArray() } }
    finally { if (outBmp !== bmp) outBmp.recycle() }
  }
}
