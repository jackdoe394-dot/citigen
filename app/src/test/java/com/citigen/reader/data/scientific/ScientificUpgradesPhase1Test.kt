package com.citigen.reader.data.scientific

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScientificUpgradesPhase1Test {
    @Before
    fun clearGate() {
        PerSourceGate.reset()
    }

    @Test
    fun gatePausesOn429AndHonorsRetryAfter() = runBlocking {
        assertTrue(PerSourceGate.acquire("TEST_SRC", minIntervalMs = 0L))
        PerSourceGate.recordHttpStatus("TEST_SRC", 429, retryAfterHeader = "12")
        assertTrue(PerSourceGate.isPaused("TEST_SRC"))
        assertFalse(PerSourceGate.acquire("TEST_SRC", minIntervalMs = 0L))
        assertTrue(PerSourceGate.remainingCooldownMs("TEST_SRC") in 1_000L..12_000L)
        PerSourceGate.recordSuccess("TEST_SRC")
        assertFalse(PerSourceGate.isPaused("TEST_SRC"))
    }

    @Test
    fun publicationWindowFormatsDatesAndFiltersYears() {
        val fixedUtc = 1_767_139_200_000L // 2025-12-31T00:00:00Z
        val week = PublicationWindow.LastDays(7)
        assertEquals("2025-12-24", week.fromIsoDate(fixedUtc))
        assertEquals("2025-12-31", week.toIsoDate(fixedUtc))
        assertEquals("12/24/2025", week.fromUsDate(fixedUtc))
        assertTrue(week.skipsTimelessArchives)

        val historic = PublicationWindow.YearRange(1920, 1890)
        assertEquals("1890-1920", historic.label())
        assertFalse(historic.skipsTimelessArchives)
        assertTrue(historic.matchesYear("1905", fixedUtc))
        assertFalse(historic.matchesYear("1950", fixedUtc))
        assertFalse(historic.matchesYear(null, fixedUtc))
    }

    @Test
    fun directIdentifierParserRecognizesAllSupportedIds() {
        val doi = DirectIdentifierParser.parse("https://doi.org/10.3133/sir20245012.") as DirectIdentifier.Doi
        assertEquals("10.3133/sir20245012", doi.value)
        assertTrue(doi.isUsgs)

        assertEquals(DirectIdentifier.ArxivId("2401.12345v2"), DirectIdentifierParser.parse("https://arxiv.org/pdf/2401.12345v2.pdf"))
        assertEquals(DirectIdentifier.PmcId("PMC9876543"), DirectIdentifierParser.parse("pmc9876543"))
        assertEquals(DirectIdentifier.PmId("38123456"), DirectIdentifierParser.parse("PMID:38123456"))
        assertEquals(DirectIdentifier.NctId("NCT04280705"), DirectIdentifierParser.parse("nct04280705"))
        assertEquals(DirectIdentifier.OstiId("1987654"), DirectIdentifierParser.parse("https://www.osti.gov/biblio/1987654"))
        assertEquals(DirectIdentifier.GwEvent("GW150914"), DirectIdentifierParser.parse("gw150914"))
        assertNull(DirectIdentifierParser.parse("quantum gravity review"))
    }

    @Test
    fun citationFormatterBuildsValidRis() {
        val article = ScientificArticle(
            id = "test_1",
            title = "Sample Study",
            authors = listOf("Ada Lovelace", "Alan Turing"),
            year = "2025",
            source = ScientificSource.OPENALEX,
            doi = "10.1000/xyz",
            journal = "Nature",
            pdfUrl = "https://example.org/paper.pdf",
        )
        val ris = CitationFormatter.toRis(article)
        assertTrue(ris.startsWith("TY  - JOUR"))
        assertTrue(ris.contains("TI  - Sample Study"))
        assertTrue(ris.contains("AU  - Ada Lovelace"))
        assertTrue(ris.contains("DO  - 10.1000/xyz"))
        assertTrue(ris.endsWith("ER  - "))
    }
}
