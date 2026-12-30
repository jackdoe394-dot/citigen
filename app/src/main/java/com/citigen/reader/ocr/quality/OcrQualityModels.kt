package com.citigen.reader.ocr.quality

enum class PageParity {
    EVEN, ODD;
    companion object {
        fun of(page: Int) = if ((page and 1) == 0) EVEN else ODD
    }
}
data class NormBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}
data class QualityToken(val id: Int, val text: String, val confidence: Float, val box: NormBox, val pageIndex: Int)
class BinaryPageGrid(val pageIndex: Int, val width: Int, val height: Int, val ink: BooleanArray) {
    val parity: PageParity get() = PageParity.of(pageIndex)
    fun inkFraction(): Float = if (ink.isEmpty()) 0f else ink.count { it }.toFloat() / ink.size
}
