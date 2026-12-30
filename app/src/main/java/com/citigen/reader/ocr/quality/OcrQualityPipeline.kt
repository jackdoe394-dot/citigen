package com.citigen.reader.ocr.quality
import com.citigen.reader.reader.*; import kotlinx.coroutines.runBlocking
data class BookAudit(val byPage: Map<Int, List<TokenDecision>>, val patches: Map<String, Pair<Int, NormBox>>)
object OcrQualityPipeline {
  fun toTokens(byPage: Map<Int, List<OcrWord>>): Map<Int, List<QualityToken>> {
    var id = 1
    return byPage.mapValues { (p, ws) -> ws.map { QualityToken(id++, it.text, it.confidence, NormBox(it.left, it.top, it.right, it.bottom), p) } } }
  suspend fun sampleChrome(doc: ReaderDocument, pages: List<Int>): ChromeModel {
    if (pages.size < 8) return ChromeModel(ParityMask.EMPTY, ParityMask.EMPTY)
    val pick = pickEvenly(pages.filter { (it and 1) == 0 }, 8) + pickEvenly(pages.filter { (it and 1) == 1 }, 8)
    val grids = pick.mapNotNull { p -> OcrPageRenderer.render(doc, p, true)?.let { b -> try { AndroidPatchCropper.extractBinaryGrid(p, b) } finally { b.recycle() } } }
    return OddEvenChromeMask.buildModel(grids) }
  private fun pickEvenly(xs: List<Int>, m: Int) = if (xs.size <= m) xs else List(m) { xs[(it * (xs.size - 1)) / (m - 1)] }
  suspend fun auditForExport(doc: ReaderDocument, byPage: Map<Int, List<OcrWord>>): BookAudit {
    val chrome = sampleChrome(doc, byPage.keys.sorted())
    val clean = OddEvenChromeMask.filterMarginTextBands(toTokens(byPage).mapValues { (_, ts) -> chrome.filterTokens(ts) })
    val decs = BookConsistencyPass.auditTokens(clean.entries.sortedBy { it.key }.flatMap { it.value }).groupBy { it.token.pageIndex }
    val ps = LinkedHashMap<String, Pair<Int, NormBox>>()
    for ((p, ds) in decs) for (d in ds) if (d.kind == DecisionKind.FLAG_HONEST_PATCH) ps["patch-p${p + 1}-${d.token.id}.jpg"] = p to d.token.box
    return BookAudit(decs, ps) }
  suspend fun refineBookCache(doc: ReaderDocument, path: String) {
    val bp = (0 until doc.pageCount).associateWith { TextExtractor.cachedOcrWordsForPath(path, it) }.filterValues { it.isNotEmpty() }; if (bp.size < 2) return
    val audit = auditForExport(doc, bp); var ch = false
    for ((p, orig) in bp) { val ws = audit.byPage[p].orEmpty().map { OcrWord(it.outputText, it.token.box.left, it.token.box.top, it.token.box.right, it.token.box.bottom, it.token.confidence) }
      if (ws != orig) { ch = true; TextExtractor.storeOcrWordsForPath(path, p, ws.joinToString(" ") { it.text }, ws) } }; if (ch) TextExtractor.clearOcrCache() }
  fun cropPatchBlocking(doc: ReaderDocument, p: Int, box: NormBox): ByteArray? = runBlocking { OcrPageRenderer.render(doc, p, false)?.let { b -> try { AndroidPatchCropper.cropTokenToJpegBytes(b, box) } finally { b.recycle() } } }
}
