package com.citigen.reader.data.scientific

import java.util.Locale

/**
 * Curated open web collections that either have no usable JSON API or return
 * landing pages instead of direct PDFs. These are links, not scraped pages:
 * OpenEdition OAI-PMH and Europeana cover the machine-readable
 * results, while this catalog makes the remaining archives discoverable in the
 * same scientific-articles screen without scraping 30+ sites.
 */
data class PrimarySourceCollection(
    val name: String,
    val category: String,
    val description: String,
    val url: String,
)

object PrimarySourceCatalog {
    val collections: List<PrimarySourceCollection> = listOf(
        // Multi-format primary-source libraries.
        PrimarySourceCollection(
            "Europeana",
            "Books & periodicals",
            "Over 50 million items from European museums, libraries and archives: letters, photographs, maps, books and cultural records.",
            "https://www.europeana.eu/en/search",
        ),
        PrimarySourceCollection(
            "Gallica (BnF)",
            "Books & periodicals",
            "Bibliothèque nationale de France digital library with books, manuscripts, maps, prints and European, medieval and colonial history sources.",
            "https://gallica.bnf.fr/",
        ),
        PrimarySourceCollection(
            "HathiTrust Digital Library",
            "Books & periodicals",
            "Full-text search across millions of research-library volumes, legal codes and public-domain historical books.",
            "https://www.hathitrust.org/",
        ),
        PrimarySourceCollection(
            "World Digital Library / Library of Congress",
            "Books & periodicals",
            "High-resolution primary documents, maps, photographs and rare books worldwide with scholarly context.",
            "https://www.loc.gov/collections/world-digital-library/",
        ),
        PrimarySourceCollection(
            "Library of Congress Collections",
            "Books & periodicals",
            "Curated U.S. and world-history collections, including rare books, maps, prints and photographs.",
            "https://www.loc.gov/collections/",
        ),
        PrimarySourceCollection(
            "Directory of Open Access Books",
            "Books & periodicals",
            "Peer-reviewed open-access academic books and monographs from scholarly publishers.",
            "https://www.doabooks.org/",
        ),

        // Manuscripts and rare documents.
        PrimarySourceCollection(
            "e-codices",
            "Manuscripts",
            "Virtual Manuscript Library of Switzerland: high-resolution medieval and early modern manuscripts with scholarly descriptions.",
            "https://www.e-codices.unifr.ch/en",
        ),
        PrimarySourceCollection(
            "DigiVatLib",
            "Manuscripts",
            "Vatican Apostolic Library digitised manuscripts, incunabula, Renaissance and classical archival material.",
            "https://digi.vatlib.it/",
        ),
        PrimarySourceCollection(
            "Endangered Archives Programme",
            "Manuscripts",
            "British Library programme preserving rare manuscripts and local archives across Africa, Asia, Latin America and Eastern Europe.",
            "https://eap.bl.uk/",
        ),
        PrimarySourceCollection(
            "Monasterium.net",
            "Manuscripts",
            "Europe's largest virtual archive of medieval and early modern charters, deeds and legal documents.",
            "https://www.monasterium.net/",
        ),
        PrimarySourceCollection(
            "Digital Bodleian",
            "Manuscripts",
            "Oxford Bodleian Libraries' manuscripts, papyri, maps and rare printed works.",
            "https://digital.bodleian.ox.ac.uk/",
        ),

        // Historic newspapers.
        PrimarySourceCollection(
            "Chronicling America",
            "Newspapers",
            "Library of Congress collection of millions of searchable U.S. newspaper pages from 1756 to 1963.",
            "https://chroniclingamerica.loc.gov/",
        ),
        PrimarySourceCollection(
            "ANNO — Austrian Newspapers Online",
            "Newspapers",
            "Austrian National Library archive of Central and Eastern European newspapers, including German, Hungarian, Romanian and Czech titles.",
            "https://anno.onb.ac.at/",
        ),
        PrimarySourceCollection(
            "Delpher",
            "Newspapers",
            "National Library of the Netherlands collection of Dutch newspapers, books and radio bulletins from 1618 onward.",
            "https://www.delpher.nl/",
        ),
        PrimarySourceCollection(
            "Trove",
            "Newspapers",
            "National Library of Australia newspaper, gazette and magazine archive with full-text OCR search.",
            "https://trove.nla.gov.au/",
        ),
        PrimarySourceCollection(
            "British Newspaper Archive (free collection)",
            "Newspapers",
            "Over a million free-to-view 18th- and 19th-century British and colonial newspaper pages.",
            "https://www.britishnewspaperarchive.co.uk/",
        ),
        PrimarySourceCollection(
            "Welsh Newspapers Online",
            "Newspapers",
            "Free full text of more than a million 19th- and early 20th-century Welsh newspaper pages.",
            "https://newspapers.library.wales/",
        ),

        // Specialised history, law and regional portals.
        PrimarySourceCollection(
            "Proceedings of the Old Bailey",
            "Law & history",
            "Nearly 200,000 searchable criminal-trial transcripts from London, 1674–1913.",
            "https://www.oldbaileyonline.org/",
        ),
        PrimarySourceCollection(
            "Perseus Digital Library",
            "Classics",
            "Greek and Roman primary texts in original languages with English translations.",
            "https://www.perseus.tufts.edu/hopper/",
        ),
        PrimarySourceCollection(
            "Avalon Project",
            "Law & history",
            "Yale Law School primary documents in law, history and diplomacy, from ancient codes to modern treaties.",
            "https://avalon.law.yale.edu/",
        ),
        PrimarySourceCollection(
            "Arcanum",
            "Regional archives",
            "Central and European historical maps, charters, newspapers and local archives.",
            "https://www.arcanum.com/en/",
        ),
        PrimarySourceCollection(
            "Digibuc",
            "Regional archives",
            "Bucharest Metropolitan Library digital collections of Romanian books, periodicals and historical documents.",
            "https://digibuc.bibmet.ro/",
        ),
        PrimarySourceCollection(
            "Biblioteca Digitală Națională",
            "Regional archives",
            "National Library of Romania digital books, periodicals, manuscripts and historic documents.",
            "https://bibliotecadigitala.ro/",
        ),
        PrimarySourceCollection(
            "Hungaricana",
            "Regional archives",
            "Hungarian public collections portal for historical maps, charters, newspapers and local archives.",
            "https://hungaricana.hu/en/",
        ),

        // Open journal platforms and curated scholarly societies.
        PrimarySourceCollection(
            "OpenEdition Journals",
            "Journals",
            "Open-access journals in history, social sciences and humanities, also exposed through OAI-PMH.",
            "https://journals.openedition.org/",
        ),
        PrimarySourceCollection(
            "Persée",
            "Journals",
            "French open-access portal for scholarly journals and books in humanities and social sciences.",
            "https://www.perse.fr/",
        ),
        PrimarySourceCollection(
            "JSTOR Open",
            "Journals",
            "Open-access journal content and primary-source collections available without subscription.",
            "https://www.jstor.org/open",
        ),
        PrimarySourceCollection(
            "Journal of Machine Learning Research",
            "Journals",
            "Peer-reviewed machine-learning research, fully open access.",
            "https://jmlr.org/",
        ),
        PrimarySourceCollection(
            "Transactions on Machine Learning Research",
            "Journals",
            "Open peer-reviewed machine-learning journal covering all areas of the field.",
            "https://openreview.net/group?id=TMLR",
        ),
        PrimarySourceCollection(
            "Journal of Artificial Intelligence Research",
            "Journals",
            "Open-access artificial-intelligence research journal covering all areas of AI.",
            "https://www.jair.org/",
        ),
        PrimarySourceCollection(
            "PLOS",
            "Journals",
            "Open-access journals including PLOS Biology, PLOS Medicine, PLOS ONE and PLOS Computational Biology.",
            "https://journals.plos.org/",
        ),
        PrimarySourceCollection(
            "eLife",
            "Journals",
            "Open-access journal publishing research in life sciences and medicine.",
            "https://elifesciences.org/",
        ),
        PrimarySourceCollection(
            "Nature Communications",
            "Journals",
            "Open-access Nature journal covering all areas of science.",
            "https://www.nature.com/ncomms/",
        ),
        PrimarySourceCollection(
            "Science Advances",
            "Journals",
            "Open-access Science journal publishing original research across disciplines.",
            "https://www.science.org/journal/sciadv",
        ),
        PrimarySourceCollection(
            "BMC Medicine",
            "Journals",
            "Open-access medical journal from BioMed Central.",
            "https://bmcmedicine.biomedcentral.com/",
        ),
        PrimarySourceCollection(
            "BMJ Open",
            "Journals",
            "Open-access general medical journal from the BMJ.",
            "https://bmjopen.bmj.com/",
        ),
        PrimarySourceCollection(
            "Frontiers in Psychology",
            "Journals",
            "Open-access psychology journal covering all areas of psychological science.",
            "https://www.frontiersin.org/journals/psychology",
        ),
        PrimarySourceCollection(
            "Historein",
            "Journals",
            "Open-access history journal from the National and Kapodistrian University of Athens.",
            "https://ejournals.epublishing.ekt.gr/index.php/historein",
        ),
        PrimarySourceCollection(
            "Storicamente",
            "Journals",
            "Open-access history journal covering social and cultural history.",
            "https://storicamente.org/",
        ),
        PrimarySourceCollection(
            "World History Connected",
            "Journals",
            "Open-access journal and teaching resource for world history.",
            "https://worldhistoryconnected.press.illinois.edu/",
        ),
        PrimarySourceCollection(
            "Journal of World-Systems Research",
            "Journals",
            "Open-access journal for world-systems, global and historical sociology research.",
            "https://jwsr.pitt.edu/",
        ),
        PrimarySourceCollection(
            "Digital Humanities Quarterly",
            "Journals",
            "Open-access peer-reviewed journal of digital humanities research.",
            "http://www.digitalhumanities.org/dhq/",
        ),
        PrimarySourceCollection(
            "Zeithistorische Forschungen",
            "Journals",
            "Open-access journal for contemporary history, with English translations of selected articles.",
            "https://zeithistorische-forschungen.de/",
        ),
    ).distinctBy { it.url.lowercase(Locale.ROOT) }

    fun search(query: String, type: ScientificSearchType, limit: Int): List<ScientificArticle> {
        val needle = query.trim()
        if (needle.isBlank()) return emptyList()
        return collections.filter { it.matches(needle, type) }
            .take(limit.coerceIn(1, 50))
            .map { collection ->
                ScientificArticle(
                    id = "collection_" + collection.url.hashCode().toString(),
                    title = collection.name,
                    authors = listOf(collection.category),
                    abstractText = collection.description,
                    source = ScientificSource.PRIMARY_SOURCES,
                    landingUrl = collection.url,
                    journal = collection.category,
                    collection = collection.name,
                )
            }
    }

    private fun PrimarySourceCollection.matches(
        query: String,
        type: ScientificSearchType,
    ): Boolean {
        val haystack = when (type) {
            ScientificSearchType.TITLE -> name
            ScientificSearchType.SUBJECT -> "$category $description"
            ScientificSearchType.AUTHOR,
            ScientificSearchType.ALL,
            -> "$name $category $description"
        }.lowercase(Locale.ROOT)
        return query.split(Regex("\\s+")).all { token ->
            haystack.contains(token.lowercase(Locale.ROOT))
        }
    }
}
