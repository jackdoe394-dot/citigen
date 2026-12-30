package com.citigen.reader.ocr.quality
import java.text.Normalizer; import java.util.Locale; import kotlin.math.abs
enum class DecisionKind { KEEP, FIX_FROM_BOOK_VOCAB, FLAG_HONEST_PATCH }
data class TokenDecision(val token: QualityToken, val kind: DecisionKind, val outputText: String, val reason: String, val anchorCount: Int = 0, val editCost: Float = 0f)
class BookVocab(val rawCounts: Map<String, Int>, val trustedCounts: Map<String, Int>, val bestSurface: Map<String, String>, val byLength: Map<Int, List<String>>)
object BookConsistencyPass {
  private const val EP = ".,;:!?\"'()[]{}\u00ab\u00bb\u201e\u201c\u2014\u2013-`~*#"
  private val MERGE = mapOf("rn" to 'm', "nn" to 'm', "ri" to 'n', "cl" to 'd', "ci" to 'a', "vv" to 'w', "li" to 'h', "ll" to 'u', "ii" to 'u', "cj" to 'q')
  private val HOMO = setOf("0o", "o0", "1l", "l1", "1i", "i1", "il", "li", "5s", "s5", "8b", "b8", "6b", "b6", "ce", "ec", "uv", "vu", "ft", "tf", "nh", "hn")
  fun foldAscii(t: String) = Normalizer.normalize(t.lowercase(Locale.ROOT).replace('\u0219', 's').replace('\u015f', 's').replace('\u021b', 't').replace('\u0163', 't'), Normalizer.Form.NFD).replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
  fun splitEdgePunct(r: String): Triple<String, String, String> {
    var s = 0; var e = r.length; while (s < e && r[s] in EP) s++; while (e > s && r[e - 1] in EP) e--
    return Triple(r.substring(0, s), r.substring(s, e), r.substring(e))
  }
  fun buildVocab(tokens: List<QualityToken>, confThr: Float = 0.85f, minCnt: Int = 3): BookVocab {
    val raw = HashMap<String, Int>(); val tr = HashMap<String, Int>(); val surf = HashMap<String, HashMap<String, Int>>()
    for (t in tokens) {
      val (_, core, _) = splitEdgePunct(t.text); if (core.length < 3) continue
      val k = foldAscii(core); raw[k] = (raw[k] ?: 0) + 1
      if (core.all { it.isLetter() || it == '-' } && (t.confidence < 0f || t.confidence >= confThr)) {
        tr[k] = (tr[k] ?: 0) + 1; val m = surf.getOrPut(k) { HashMap() }; m[core] = (m[core] ?: 0) + 1 } }
    val tc = HashMap<String, Int>(); val bs = HashMap<String, String>(); val byL = HashMap<Int, MutableList<String>>()
    for ((k, c) in tr) if (c >= minCnt) { tc[k] = c; bs[k] = surf[k]!!.maxByOrNull { it.value }!!.key; byL.getOrPut(k.length) { ArrayList() }.add(k) }
    return BookVocab(raw, tc, bs, byL)
  }
  fun auditTokens(tokens: List<QualityToken>, vocab: BookVocab = buildVocab(tokens), pageAspect: Float = 0.707f, minConf: Float = 0.65f, digConf: Float = 0.88f, maxLow: Float = 1.2f, maxHigh: Float = 0.65f, minGap: Float = 0.35f, allowMix: Boolean = true) =
    tokens.map { auditOne(it, vocab, pageAspect, minConf, digConf, maxLow, maxHigh, minGap, allowMix) }
  private fun auditOne(t: QualityToken, v: BookVocab, asp: Float, minC: Float, digC: Float, maxL: Float, maxH: Float, gap: Float, allowMix: Boolean): TokenDecision {
    HonestPatchRenderer.checkTopology(t, asp)?.let { return TokenDecision(t, DecisionKind.FLAG_HONEST_PATCH, t.text, it) }
    val (pre, core, suf) = splitEdgePunct(t.text); if (core.isEmpty()) return TokenDecision(t, DecisionKind.KEEP, t.text, "punct")
    val hasC = t.confidence >= 0f; val lowC = hasC && t.confidence < minC
    val dig = core.count { it.isDigit() }; val ltr = core.count { it.isLetter() }
    if (dig > 0 && ltr == 0) return if (hasC && t.confidence < digC) TokenDecision(t, DecisionKind.FLAG_HONEST_PATCH, t.text, "low_conf_number") else TokenDecision(t, DecisionKind.KEEP, t.text, "number_ok")
    val mix = dig == 1 && ltr >= 3 && allowMix
    if (dig > 0 && !mix) return if (dig >= 2 || lowC) TokenDecision(t, DecisionKind.FLAG_HONEST_PATCH, t.text, "mixed_alnum") else TokenDecision(t, DecisionKind.KEEP, t.text, "short_code")
    val k = foldAscii(core); val rf = v.rawCounts[k] ?: 0; val tf = v.trustedCounts[k] ?: 0
    if (tf > 0 && !lowC) return TokenDecision(t, DecisionKind.KEEP, t.text, "in_book_vocab", tf)
    if (!(lowC || mix || (rf <= 1 && tf == 0 && core.length >= 4))) return TokenDecision(t, DecisionKind.KEEP, t.text, "accepted")
    val maxC = if (lowC || mix) maxL else maxH; val cands = ArrayList<Pair<String, Float>>()
    for (len in (k.length - 1)..(k.length + 1)) for (c in v.byLength[len].orEmpty()) if (c != k && (v.trustedCounts[c] ?: 0) >= rf.coerceAtLeast(1) * 3) { val cost = ocrConfusionCost(k, c); if (cost <= maxC) cands.add(c to cost) }
    if (cands.isEmpty()) return if (lowC || mix) TokenDecision(t, DecisionKind.FLAG_HONEST_PATCH, t.text, if (mix) "unresolved_mix" else "low_confidence") else TokenDecision(t, DecisionKind.KEEP, t.text, "rare_kept")
    cands.sortWith(compareBy<Pair<String, Float>> { it.second }.thenByDescending { v.trustedCounts[it.first] ?: 0 })
    if (cands.size >= 2 && cands[1].second - cands[0].second < gap) return if (lowC || mix) TokenDecision(t, DecisionKind.FLAG_HONEST_PATCH, t.text, "ambiguous_match") else TokenDecision(t, DecisionKind.KEEP, t.text, "ambiguous_kept")
    val (bk, bc) = cands[0]; val anc = v.bestSurface[bk] ?: bk
    return TokenDecision(t, DecisionKind.FIX_FROM_BOOK_VOCAB, "$pre${applyCasing(core, anc)}$suf", if (mix) "alpha_digit_homoglyph" else "book_vocab_consistency", v.trustedCounts[bk] ?: 0, bc) }
  fun ocrConfusionCost(a: String, b: String): Float { val m = a.length; val n = b.length; if (abs(m - n) > 2) return 99f
    val dp = Array(m + 1) { FloatArray(n + 1) }; for (i in 0..m) dp[i][0] = i.toFloat(); for (j in 0..n) dp[0][j] = j.toFloat()
    for (i in 1..m) for (j in 1..n) {
      val sc = if (a[i - 1] == b[j - 1]) 0f else if ("${a[i - 1]}${b[j - 1]}" in HOMO) 0.45f else 1f
      var best = minOf(dp[i - 1][j - 1] + sc, minOf(dp[i - 1][j] + 1f, dp[i][j - 1] + 1f))
      if (i >= 2 && MERGE[a.substring(i - 2, i)] == b[j - 1]) best = minOf(best, dp[i - 2][j - 1] + 0.45f); if (j >= 2 && MERGE[b.substring(j - 2, j)] == a[i - 1]) best = minOf(best, dp[i - 1][j - 2] + 0.45f)
      dp[i][j] = best }; return dp[m][n] }
  private fun applyCasing(s: String, a: String): String { val ls = s.filter { it.isLetter() }; return if (ls.isNotEmpty() && ls.all { it.isUpperCase() }) a.uppercase(Locale.ROOT) else if (s.firstOrNull()?.isUpperCase() == true && a.isNotEmpty()) a.replaceFirstChar { it.titlecase(Locale.ROOT) } else a }
}
