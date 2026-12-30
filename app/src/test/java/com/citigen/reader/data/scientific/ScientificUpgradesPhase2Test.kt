package com.citigen.reader.data.scientific

import com.citigen.reader.data.research.ResearchSubject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScientificUpgradesPhase2Test {
    @Before
    fun reset() {
        PerSourceGate.reset()
        ScientificSearchCache.clear()
    }

    @Test
    fun everyConcreteSourceHasProfileAndDeduperPriority() {
        val concrete = ScientificSource.entries.filter {
            it != ScientificSource.ALL && it != ScientificSource.WEB_SEARCH
        }
        assertEquals(46, concrete.size)
        concrete.forEach { source ->
            assertTrue("Missing router profile for $source", ScientificSubjectRouter.profileOf(source) != null)
            val p = ScientificArticleDeduper.priorityOf(source)
            assertTrue("Expected non-negative priority for $source", p >= 0)
        }
    }

    @Test
    fun everyResearchSubjectMapsToPreset() {
        ResearchSubject.entries.forEach { subject ->
            assertTrue("Missing preset for $subject", ScientificSubjectRouter.presetsFor(subject).isNotEmpty())
        }
    }

    @Test
    fun recencyWindowSkipsTimelessArchivesWhileYearRangeKeepsThem() {
        val weekPlan = ScientificSubjectRouter.resolvePlan(
            query = "roman pottery",
            preset = SubjectPreset.HISTORY_ARCHAEOLOGY,
            window = PublicationWindow.LastDays(7),
        )
        assertTrue(ScientificSource.PLEIADES in weekPlan.skippedTimeless)
        assertFalse(ScientificSource.PLEIADES in weekPlan.apiSources)
        assertTrue(ScientificSource.HAL in weekPlan.apiSources)

        val historicPlan = ScientificSubjectRouter.resolvePlan(
            query = "roman pottery",
            preset = SubjectPreset.HISTORY_ARCHAEOLOGY,
            window = PublicationWindow.YearRange(1880, 1920),
        )
        assertTrue(ScientificSource.PLEIADES in historicPlan.apiSources)
        assertTrue(historicPlan.skippedTimeless.isEmpty())
    }

    @Test
    fun directIdentifierRoutesToSpecialistApis() {
        val usgs = ScientificSubjectRouter.resolvePlan("10.3133/sir20245012", SubjectPreset.GENERAL, PublicationWindow.LastDays(7))
        assertTrue(usgs.directIdentifier is DirectIdentifier.Doi)
        assertTrue(ScientificSource.USGS in usgs.apiSources)
        assertTrue(ScientificSource.OPENALEX in usgs.apiSources)

        val nct = ScientificSubjectRouter.resolvePlan("NCT04280705")
        assertEquals(listOf(ScientificSource.CLINICAL_TRIALS), nct.apiSources)
    }

    @Test
    fun parsesAllDidaktProviderPayloadsAndHfTrending() {
        val hal = DidaktProviders.parseHal(
            """{"response":{"docs":[{"halId_s":"hal-0123","en_title_s":["Quantum Test"],"authFullName_s":["Ada L"],"en_abstract_s":["Abstract"],"fileMain_s":"https://hal.science/hal-0123/document","producedDate_s":"2025","doiId_s":"10.1000/hal"}]}}"""
        )
        assertEquals(1, hal.size)
        assertEquals("Quantum Test", hal[0].title)
        assertEquals("https://hal.science/hal-0123/document", hal[0].pdfUrl)

        val osti = DidaktProviders.parseOsti(
            """[{"osti_id":"99911","title":"Fusion Report","authors":["Doe, J"],"publication_date":"2025-05-01","doi":"10.2172/99911","links":[{"rel":"fulltext","href":"/servlets/purl/99911"}]}]"""
        )
        assertEquals("https://www.osti.gov/servlets/purl/99911", osti[0].pdfUrl)

        val usgs = DidaktProviders.parseUsgs(
            """{"records":[{"indexId":"sir2024","title":"Basin Study","doi":"10.3133/sir2024","publicationYear":"2024","links":[{"type":{"text":"PDF"},"rel":{"text":"Document"},"url":"https://pubs.usgs.gov/big.pdf","size":"120 MB"},{"type":{"text":"PDF"},"rel":{"text":"Document"},"url":"https://pubs.usgs.gov/ok.pdf","size":"8 MB"}]}]}"""
        )
        assertEquals("https://pubs.usgs.gov/ok.pdf", usgs[0].pdfUrl)
        assertTrue(DidaktProviders.isPdfTooLarge("120 MB", 50.0))

        val psy = DidaktProviders.parsePsyArxiv(
            """{"results":[{"id":"abc12","title":"Memory Study","authors":[{"name":"Carl J"}],"firstPostedAt":"2025-03-01T00:00:00Z","doi":"10.31234/osf.io/abc12"}]}"""
        )
        assertEquals("Memory Study", psy[0].title)
        assertEquals("2025", psy[0].year)

        val elife = DidaktProviders.parseElife(
            """{"items":[{"id":"12345","title":"Cell Signal","doi":"10.7554/eLife.12345","published":"2025-02-02T00:00:00Z","pdf":"https://cdn.elifesciences.org/12345.pdf","abstract":{"content":[{"text":"Line one."}]}}]}"""
        )
        assertEquals("https://cdn.elifesciences.org/12345.pdf", elife[0].pdfUrl)

        val wb = DidaktProviders.parseWorldBank(
            """{"documents":{"facets":{},"D1":{"guid":"g1","display_title":"Trade Policy","docdt":"2025-04-01","repnb":"WPS100","pdfurl":"http://documents.worldbank.org/a.pdf","authors":{"0":{"author":"A. Smith"}},"abstracts":{"cdata!":"Growth note"}}}}"""
        )
        assertEquals(1, wb.size)
        assertEquals("https://documents.worldbank.org/a.pdf", wb[0].pdfUrl)

        val trending = DidaktProviders.parseDailyPaperArxivIds(
            """[{"paper":{"id":"2501.00001","upvotes":10}},{"paper":{"id":"2501.00002","upvotes":99}}]"""
        )
        assertEquals(listOf("2501.00002", "2501.00001"), trending)
    }

    @Test
    fun isoWeekHandlesYearBoundary() {
        val dec31_2025 = 1_767_139_200_000L
        assertEquals("2026-W01", DidaktProviders.isoWeekParam(dec31_2025))
        assertEquals("2025-W52", DidaktProviders.isoWeekParam(dec31_2025 - 3L * 86_400_000L))
    }

    @Test
    fun deduperAppliesPostFiltersAfterMergeAndSortsRecent() {
        val a1 = ScientificArticle(id = "oa_1", title = "Deep Ocean", year = "2024", source = ScientificSource.OPENALEX, doi = "10.1000/abc")
        val a2 = ScientificArticle(id = "hal_1", title = "Deep Ocean", year = "2024", source = ScientificSource.HAL, doi = "10.1000/abc", pdfUrl = "https://hal.science/x.pdf")
        val newer = ScientificArticle(id = "ax_1", title = "Solar Flare", year = "2025", source = ScientificSource.ARXIV, pdfUrl = "https://arxiv.org/pdf/1.pdf")
        val out = ScientificArticleDeduper.dedupe(
            articles = listOf(a1, a2, newer),
            query = "deep ocean",
            window = PublicationWindow.YearRange(2024, 2025),
            pdfOnly = true,
            feedMode = FeedMode.RECENT,
        )
        assertEquals(listOf("2025", "2024"), out.map { it.year })
    }
}
