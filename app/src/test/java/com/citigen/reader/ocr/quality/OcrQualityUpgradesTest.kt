package com.citigen.reader.ocr.quality
import org.junit.Assert.*; import org.junit.Test
class OcrQualityUpgradesTest {
  @Test fun chromeMaskPeelsHeaders() {
    val w = 160; val h = 224
    val ps = (0 until 12).map { p -> val ink = BooleanArray(w * h)
      for (y in 6..9) for (x in (20 + p % 3) until 90) ink[y * w + x] = true
      for (y in 208..212) for (x in (74 + p % 2) until 86) ink[y * w + x] = true
      for (y in 20..195 step 10) { val sx = 18 + (p * 7 + y) % 15; for (x in sx until sx + 40) { ink[y * w + x] = true; ink[(y + 1) * w + x] = true } }
      BinaryPageGrid(p, w, h, ink) }
    val m = OddEvenChromeMask.buildModel(ps, minN = 4)
    assertTrue(m.isChrome(0, NormBox(0.12f, 0.025f, 0.55f, 0.045f)))
    assertTrue(m.isChrome(1, NormBox(0.45f, 0.925f, 0.55f, 0.95f)))
    assertFalse(m.isChrome(0, NormBox(0.15f, 0.14f, 0.50f, 0.165f)))
  }
  @Test fun marginBandsDropped() {
    val m = (0 until 8).associateWith { p -> listOf(
      QualityToken(1, "${10 + p}", 0.95f, NormBox(0.08f, 0.03f, 0.13f, 0.06f), p),
      QualityToken(2, if (p % 2 == 0) "CHAP" else "TITLE", 0.95f, NormBox(0.2f, 0.03f, 0.45f, 0.06f), p),
      QualityToken(3, "Body", 0.95f, NormBox(0.1f, 0.25f, 0.22f, 0.28f), p)) }
    val c = OddEvenChromeMask.filterMarginTextBands(m); for (p in 0 until 8) assertEquals(listOf("Body"), c[p]!!.map { it.text }) }
  @Test fun consistencyDigitsAndPatches() {
    val b = NormBox(0.1f, 0.2f, 0.3f, 0.23f); val ts = buildList {
      repeat(3) { add(QualityToken(it, "Popescu", 0.96f, b, it)); add(QualityToken(10 + it, "ministrul", 0.95f, b, it)); add(QualityToken(20 + it, "1928", 0.98f, b, it)) }
      repeat(4) { add(QualityToken(30 + it, "casa", 0.95f, b, it)); add(QualityToken(40 + it, "masa", 0.95f, b, it)) }
      add(QualityToken(50, "P0pescu,", 0.72f, b, 3)); add(QualityToken(51, "rninistrul", 0.92f, b, 3)); add(QualityToken(52, "1923", 0.62f, b, 3)); add(QualityToken(53, "rasa", 0.50f, b, 5)) }
    val d = BookConsistencyPass.auditTokens(ts).takeLast(4)
    assertEquals("Popescu,", d[0].outputText); assertEquals("ministrul", d[1].outputText); assertEquals(DecisionKind.FLAG_HONEST_PATCH, d[2].kind); assertEquals("ambiguous_match", d[3].reason)
    assertNotNull(HonestPatchRenderer.checkTopology(QualityToken(9, "abcdefghij", 0.99f, NormBox(0.1f, 0.2f, 0.12f, 0.24f), 0)))
    assertTrue(HonestPatchRenderer.renderTokenHtml(d[2], "p.jpg").contains("class=\"ocr-patch\"")) } }
