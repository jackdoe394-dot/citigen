package com.citigen.reader.data.scientific

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScientificTaxonomyAndSubFiltersTest {
    @Test
    fun loadsExtendedTaxonomyAndSubFilters() {
        val dir = File("src/main/assets/science_taxonomy")
        val cat = ScienceTaxonomy.parse(
            File(dir, "subjects.tsv").readText(),
            File(dir, "repositories.tsv").readText(),
            File(dir, "doaj.tsv").readText(),
            File(dir, "europe-pmc.tsv").readText(),
        )
        assertTrue("Expected >30 fields (26 base + CITIGEN native), got ${cat.fields.size}", cat.fields.size > 30)
        assertTrue("Expected >250 subfields, got ${cat.subfields.size}", cat.subfields.size > 250)
        val ane = cat.findById("c_hist_ane")!!
        assertEquals(SubjectPreset.HISTORY_ARCHAEOLOGY, ane.preset)
        assertTrue(ScientificSource.ORACC in ane.citigenSources)
        val ai = cat.findById("d003")!!
        assertTrue("cs.AI" in ai.arxivCategories)
        assertEquals("primary_topic.subfield.id:subfields/1702", ai.openAlexFilter)
        val plan = ScientificSubjectRouter.resolvePlan("cuneiform", subFilter = ScienceSubFilters.byId("hist_ane"))
        assertTrue(ScientificSource.ORACC in plan.apiSources)
    }
}
