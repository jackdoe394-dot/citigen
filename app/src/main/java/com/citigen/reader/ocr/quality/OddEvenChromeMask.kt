package com.citigen.reader.ocr.quality
import java.text.Normalizer; import java.util.Locale
class ParityMask(val w: Int, val h: Int, val topY: Float, val botY: Float, val leftX: Float, val rightX: Float, val mask: BooleanArray, val n: Int) {
  fun isChromeBox(b: NormBox, thr: Float = 0.55f): Boolean {
    if (n == 0) return false
    if ((topY > 0f && b.bottom <= topY) || (botY < 1f && b.top >= botY) || (leftX > 0f && b.right <= leftX) || (rightX < 1f && b.left >= rightX)) return true
    if (w <= 0 || h <= 0 || mask.size != w * h || b.width <= 0f || b.height <= 0f) return false
    val x0 = (b.left * w).toInt().coerceIn(0, w - 1); val x1 = (b.right * w).toInt().coerceIn(x0, w - 1)
    val y0 = (b.top * h).toInt().coerceIn(0, h - 1); val y1 = (b.bottom * h).toInt().coerceIn(y0, h - 1)
    var hits = 0; var tot = 0; for (y in y0..y1) for (x in x0..x1) { tot++; if (mask[y * w + x]) hits++ }
    return tot > 0 && hits.toFloat() / tot >= thr
  }
  companion object { val EMPTY = ParityMask(0, 0, 0f, 1f, 0f, 1f, BooleanArray(0), 0) }
}
class ChromeModel(val even: ParityMask, val odd: ParityMask) {
  fun forPage(p: Int) = if (PageParity.of(p) == PageParity.EVEN) even else odd
  fun isChrome(p: Int, b: NormBox) = forPage(p).isChromeBox(b); fun filterTokens(ts: List<QualityToken>) = ts.filterNot { isChrome(it.pageIndex, it.box) }
}
object OddEvenChromeMask { const val W = 160; const val H = 224
  fun buildBinaryGrid(page: Int, argb: IntArray, sw: Int, sh: Int, gw: Int = W, gh: Int = H, rad: Int = 8, off: Int = 18, maxG: Int = 215): BinaryPageGrid {
    require(sw > 0 && sh > 0 && gw > 0 && gh > 0 && argb.size.toLong() >= sw.toLong() * sh)
    val g = IntArray(gw * gh); val pw = gw + 1; val sat = IntArray(pw * (gh + 1)); val ink = BooleanArray(gw * gh)
    for (y in 0 until gh) { val sr = ((y.toLong() * sh) / gh).toInt().coerceIn(0, sh - 1) * sw; var rs = 0; for (x in 0 until gw) { val c = argb[sr + ((x.toLong() * sw) / gw).toInt().coerceIn(0, sw - 1)]; val v = (((c ushr 16) and 255) * 77 + ((c ushr 8) and 255) * 150 + (c and 255) * 29) ushr 8; g[y * gw + x] = v; rs += v; sat[(y + 1) * pw + x + 1] = sat[y * pw + x + 1] + rs } }
    for (y in 0 until gh) for (x in 0 until gw) {
      val y0 = (y - rad).coerceAtLeast(0); val y1 = (y + rad + 1).coerceAtMost(gh); val x0 = (x - rad).coerceAtLeast(0); val x1 = (x + rad + 1).coerceAtMost(gw)
      val mean = (sat[y1 * pw + x1] - sat[y0 * pw + x1] - sat[y1 * pw + x0] + sat[y0 * pw + x0]) / ((x1 - x0) * (y1 - y0))
      val px = g[y * gw + x]; ink[y * gw + x] = px < mean - off && px < maxG
    }; return BinaryPageGrid(page, gw, gh, ink)
  }
  fun buildModel(pages: List<BinaryPageGrid>, thr: Float = 0.55f, minN: Int = 4): ChromeModel {
    val v = pages.filter { it.inkFraction() in 0.005f..0.45f }
    return ChromeModel(buildParity(v.filter { it.parity == PageParity.EVEN }, thr, minN), buildParity(v.filter { it.parity == PageParity.ODD }, thr, minN)) }
  private fun buildParity(ps: List<BinaryPageGrid>, thr: Float, minN: Int): ParityMask {
    if (ps.size < minN) return ParityMask.EMPTY; val w = ps[0].width; val h = ps[0].height
    val al = ps.filter { it.width == w && it.height == h }; if (al.size < minN) return ParityMask.EMPTY
    val n = al.size; val hits = IntArray(w * h); val rP = IntArray(h); val cP = IntArray(w)
    for (p in al) { for (y in 0 until h) { var r = 0; for (x in 0 until w) if (p.ink[y * w + x]) { hits[y * w + x]++; r++ }; if (r >= 2) rP[y]++ }; for (x in 0 until w) { var c = 0; for (y in 0 until h) if (p.ink[y * w + x]) c++; if (c >= 2) cP[x]++ } }
    return ParityMask(w, h, edgeCut(rP, n, false, true), edgeCut(rP, n, true, true), edgeCut(cP, n, false, false), edgeCut(cP, n, true, false), BooleanArray(w * h) { hits[it].toFloat() / n >= thr }, n) }
  private fun edgeCut(c: IntArray, n: Int, end: Boolean, v: Boolean): Float {
    val l = c.size; val miss = if (end) 1f else 0f; val hT = if (v) 0.40f else 0.50f; val cT = if (v) 0.30f else 0.35f; val gT = if (v) 0.25f else 0.20f
    val ms = (l * (if (v) 0.10f else 0.06f)).toInt(); val mb = (l * (if (v) 0.045f else 0.03f)).toInt().coerceAtLeast(3); val mg = (l * (if (v) 0.025f else 0.02f)).toInt().coerceAtLeast(if (v) 4 else 3)
    fun f(d: Int) = c[if (end) l - 1 - d else d].toFloat() / n
    var d = 0
    while (d <= ms && d < l) { if (f(d) >= hT) { val s = d; while (d + 1 < l && f(d + 1) >= cT) d++; if (d - s + 1 > mb) return miss; var g = 0; var i = d + 1; while (i < l && g < mg && f(i) < gT) { g++; i++ }; val cut = (d + 1 + mg / 2).toFloat() / l; return if (g >= mg) (if (end) 1f - cut else cut) else miss }; d++ }; return miss }
  fun filterMarginTextBands(byPage: Map<Int, List<QualityToken>>, topY: Float = 0.10f, botY: Float = 0.90f, minRep: Int = 3, minFrac: Float = 0.35f): Map<Int, List<QualityToken>> {
    val pCnt = mutableMapOf<PageParity, Int>(); val tS = mutableMapOf<Pair<PageParity, String>, Int>(); val bS = mutableMapOf<Pair<PageParity, String>, Int>()
    fun band(ts: List<QualityToken>, top: Boolean) = ts.filter { if (top) it.box.bottom <= topY else it.box.top >= botY }.sortedBy { it.box.left }
    for ((p, ts) in byPage) { val par = PageParity.of(p); pCnt[par] = (pCnt[par] ?: 0) + 1
      for ((top, map) in listOf(true to tS, false to bS)) { val l = band(ts, top); if (l.isNotEmpty()) { val sg = bandSig(l.joinToString(" ") { it.text }); if (sg.isNotEmpty()) map[par to sg] = (map[par to sg] ?: 0) + 1 } } }
    val numRx = Regex("^[-\\u2013\\u2014\\[\\(]?\\s*\\d{1,5}\\s*[-\\u2013\\u2014\\]\\)]?$"); val romRx = Regex("^[ivxlcdm]{1,7}$", RegexOption.IGNORE_CASE)
    fun drop(l: List<QualityToken>, par: PageParity, m: Map<Pair<PageParity, String>, Int>, tot: Int): Boolean {
      if (l.isEmpty()) return false; val txt = l.joinToString(" ") { it.text }.trim(); val sg = bandSig(txt)
      return (sg.isNotEmpty() && (m[par to sg] ?: 0).let { it >= minRep && it.toFloat() / tot >= minFrac }) || numRx.matches(txt) || (l.size == 1 && romRx.matches(txt)) }
    return byPage.mapValues { (p, ts) -> val par = PageParity.of(p); val tot = (pCnt[par] ?: 1).coerceAtLeast(1); val ids = HashSet<Int>()
      for ((top, map) in listOf(true to tS, false to bS)) { val l = band(ts, top); if (drop(l, par, map, tot)) l.forEach { ids.add(it.id) } }
      if (ids.isEmpty()) ts else ts.filterNot { it.id in ids } } }
  private fun bandSig(t: String) = Normalizer.normalize(t.lowercase(Locale.ROOT).replace('\u0219', 's').replace('\u015f', 's').replace('\u021b', 't').replace('\u0163', 't'), Normalizer.Form.NFD).replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").replace(Regex("\\d+"), "#").replace(Regex("\\s+"), " ").trim()
}
