package com.citigen.reader.ocr.quality
object HonestPatchRenderer {
  private val BAD = setOf('\uFFFD', '\u00A4', '\u25A1', '|', '~')
  const val HONEST_PATCH_CSS = "img.ocr-patch{display:inline;height:1.08em;width:auto;vertical-align:-0.18em;margin:0 0.04em;mix-blend-mode:multiply;}@media(prefers-color-scheme:dark){img.ocr-patch{filter:invert(1);mix-blend-mode:screen;}}"
  fun checkTopology(t: QualityToken, pageAspect: Float = 0.707f): String? {
    if (t.box.width <= 0f || t.box.height <= 0f) return "empty_box"
    val (_, c, _) = BookConsistencyPass.splitEdgePunct(t.text); if (c.isEmpty()) return null
    if (c.any { it in BAD }) return "corrupt_glyph"
    val sym = c.count { !it.isLetterOrDigit() && it != '-' && it != '.' && it != ',' }
    if (c.length >= 3 && sym.toFloat() / c.length >= 0.5f) return "suspicious_symbols"
    if (c.length >= 3) { val r = ((t.box.width * pageAspect) / t.box.height) / c.length; if (r < 0.14f || r > 1.85f) return "topology_aspect_mismatch" }
    if (c.length >= 4 && c.any { it.isLowerCase() }) { var j = 0; for (i in 2 until c.length) if (c[i - 1].isLowerCase() && c[i].isUpperCase()) j++; if (j >= 2) return "case_jitter" }
    return null
  }
  fun renderTokenHtml(d: TokenDecision, patchSrc: String?): String {
    val esc = escapeHtml(d.outputText)
    return when (d.kind) {
      DecisionKind.FLAG_HONEST_PATCH -> if (patchSrc != null) {
        val s = escapeHtml(patchSrc); val ti = escapeHtml("Original scan (${d.reason})")
        "<img class=\"ocr-patch\" src=\"$s\" alt=\"$esc\" title=\"$ti\" />"
      } else esc
      DecisionKind.FIX_FROM_BOOK_VOCAB -> "<span data-ocr-fix=\"${escapeHtml(d.token.text)}\">$esc</span>"
      DecisionKind.KEEP -> esc
    }
  }
  fun escapeHtml(t: String) = buildString(t.length) {
    for (ch in t) when (ch) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(ch) }
  }
}
