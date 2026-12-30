package com.citigen.reader.data.scientific

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Pure-Kotlin adapters for HAL, OSTI, USGS, PsyArXiv, eLife, World Bank & HF Daily Papers. */
object DidaktProviders {
    const val HF_DAILY_PAPERS_ENDPOINT = "https://huggingface.co/api/daily_papers"
    const val HAL_ENDPOINT = "https://api.archives-ouvertes.fr/search/"
    const val OSTI_ENDPOINT = "https://www.osti.gov/api/v1/records"
    const val USGS_ENDPOINT = "https://pubs.usgs.gov/pubs-services/publication/"
    const val PSYARXIV_ENDPOINT = "https://www.psyarxiv.org/api/v1/preprints"
    const val ELIFE_ENDPOINT = "https://api.elifesciences.org/search"
    const val WORLD_BANK_ENDPOINT = "https://search.worldbank.org/api/v3/wds"

    private const val HAL_FIELDS =
        "halId_s,version_i,uri_s,title_s,en_title_s,authFullName_s,abstract_s,en_abstract_s," +
            "fileMain_s,domain_s,releasedDate_tdate,producedDate_s,language_s,docType_s,doiId_s," +
            "journalTitle_s,submitType_s"
    private const val WB_FIELDS =
        "id,docdt,lang,docty,display_title,authr,abstracts,pdfurl,repnb,url,guid"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val HTML_RE = Regex("<[^>]+>")
    private val WS_RE = Regex("\\s+")
    private val SIZE_RE = Regex("""([\d.]+)\s*(kb|mb|gb|b)\b""", RegexOption.IGNORE_CASE)

    private fun safeTerms(raw: String): List<String> =
        raw.split(Regex("""[\s"\\]+""")).map { it.trim() }.filter { it.isNotEmpty() }
    private fun enc(v: String): String = URLEncoder.encode(v, StandardCharsets.UTF_8.name())
    private fun parseRoot(b: String): JsonElement = json.parseToJsonElement(b.trimStart())
    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
    private fun JsonObject.intVal(k: String): Int =
        (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() ?: 0
    private fun JsonObject.str(k: String): String? =
        (this[k] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
    private fun JsonObject.firstStr(k: String): String? = when (val v = this[k]) {
        is JsonArray -> v.asSequence()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            .firstOrNull()
        is JsonPrimitive -> v.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
        else -> null
    }
    private fun clean(s: String?): String? =
        s?.replace(HTML_RE, " ")?.replace(WS_RE, " ")?.trim()?.takeIf(String::isNotEmpty)
    private fun yearOf(s: String?): String? = PublicationWindow.extractYear(s)?.toString()

    fun buildHalUrl(
        query: String,
        searchType: ScientificSearchType,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        pdfOnly: Boolean = false,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        preset: SubjectPreset = SubjectPreset.GENERAL,
        todayEpochMs: Long = System.currentTimeMillis(),
        page: Int = 1,
        halDomainsOverride: List<String> = emptyList(),
    ): String {
        val terms = safeTerms(query)
        val q = if (terms.isEmpty()) "*:*" else terms.joinToString(" AND ") { term ->
            when (searchType) {
                ScientificSearchType.TITLE -> """title_t:"$term""""
                ScientificSearchType.AUTHOR -> """authFullName_t:"$term""""
                ScientificSearchType.SUBJECT -> """keyword_t:"$term""""
                ScientificSearchType.ALL -> """(title_t:"$term" OR abstract_t:"$term")"""
            }
        }
        val fq = buildList {
            if (pdfOnly) add("submitType_s:file")
            val domains = halDomainsOverride.ifEmpty { ScientificSubjectRouter.halDomainFilter(preset) }
            if (domains.isNotEmpty() && (halDomainsOverride.isNotEmpty() || preset != SubjectPreset.GENERAL)) {
                val sep = "\" OR \""
                add("""domain_s:("${domains.joinToString(sep)}")""")
            }
            val fromIso = window.fromIsoDate(todayEpochMs)
            val toIso = window.toIsoDate(todayEpochMs)
            if (fromIso != null && toIso != null) {
                add("releasedDate_tdate:[${fromIso}T00:00:00Z TO ${toIso}T23:59:59Z]")
            }
        }.joinToString(" AND ")
        val sort = if (feedMode == FeedMode.RECENT) "releasedDate_tdate desc,docid desc" else "score desc,docid asc"
        return buildString {
            append(HAL_ENDPOINT).append("?q=").append(enc(q))
            if (fq.isNotEmpty()) append("&fq=").append(enc(fq))
            val n = limit.coerceIn(1, 25); append("&fl=").append(enc(HAL_FIELDS)).append("&rows=").append(n).append("&start=").append((page.coerceAtLeast(1) - 1) * n)
            append("&sort=").append(enc(sort)).append("&wt=json")
        }
    }

    fun parseHal(body: String): List<ScientificArticle> {
        val docs = (parseRoot(body) as? JsonObject)?.obj("response")?.arr("docs") ?: return emptyList()
        return docs.mapNotNull { elem ->
            val doc = elem as? JsonObject ?: return@mapNotNull null
            val title = clean(doc.firstStr("en_title_s") ?: doc.firstStr("title_s")) ?: return@mapNotNull null
            val halId = doc.str("halId_s") ?: return@mapNotNull null
            val authors = doc.arr("authFullName_s")
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            ScientificArticle(
                id = "hal_$halId", title = title, authors = authors,
                abstractText = clean(doc.firstStr("en_abstract_s") ?: doc.firstStr("abstract_s")),
                year = yearOf(doc.str("producedDate_s") ?: doc.str("releasedDate_tdate")),
                source = ScientificSource.HAL,
                pdfUrl = doc.str("fileMain_s")?.replaceFirst("http://", "https://") ?: if (doc.str("submitType_s").equals("file", true)) doc.intVal("version_i").takeIf { it > 0 }?.let { "https://hal.science/${halId}v$it/document" } else null,
                landingUrl = doc.str("uri_s")?.replaceFirst("http://", "https://") ?: "https://hal.science/$halId",
                doi = doc.str("doiId_s"),
                journal = doc.str("journalTitle_s") ?: "HAL Open Archive",
            )
        }
    }

    fun buildOstiUrl(
        query: String,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        todayEpochMs: Long = System.currentTimeMillis(),
        page: Int = 1,
    ): String = buildString {
        append(OSTI_ENDPOINT).append("?rows=").append(limit.coerceIn(1, 25)).append("&page=").append(page.coerceAtLeast(1))
        val terms = safeTerms(query)
        if (terms.isNotEmpty()) append("&q=").append(enc(terms.joinToString(" AND ") { "\"$it\"" }))
        window.fromUsDate(todayEpochMs)?.let { append("&publication_date_start=").append(enc(it)) }
    }

    fun parseOsti(body: String): List<ScientificArticle> {
        val arr = when (val root = parseRoot(body)) {
            is JsonArray -> root
            is JsonObject -> root.arr("records") ?: return emptyList()
            else -> return emptyList()
        }
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("osti_id") ?: return@mapNotNull null
            val title = clean(obj.str("title")) ?: return@mapNotNull null
            val authors = obj.arr("authors")
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            var fullText: String? = null
            obj.arr("links")?.forEach { el ->
                if (fullText != null) return@forEach
                val link = el as? JsonObject ?: return@forEach
                val href = link.str("href") ?: return@forEach
                if (link.str("rel").equals("fulltext", true) || href.contains("/servlets/purl/") || href.endsWith(".pdf", true)) {
                    fullText = if (href.startsWith("http")) href else "https://www.osti.gov$href"
                }
            }
            ScientificArticle(
                id = "osti_$id", title = title, authors = authors,
                abstractText = clean(obj.str("description")),
                year = yearOf(obj.str("publication_date")), source = ScientificSource.OSTI,
                pdfUrl = fullText, landingUrl = "https://www.osti.gov/biblio/$id",
                doi = obj.str("doi"), journal = obj.str("journal_name") ?: obj.str("report_number") ?: "OSTI.gov",
            )
        }
    }

    fun isPdfTooLarge(sizeLabel: String?, maxMb: Double = 50.0): Boolean {
        val m = sizeLabel?.let { SIZE_RE.find(it) } ?: return false
        val value = m.groupValues[1].toDoubleOrNull() ?: return false
        val mb = when (m.groupValues[2].lowercase(Locale.ROOT)) {
            "gb" -> value * 1024.0; "mb" -> value; "kb" -> value / 1024.0
            else -> value / (1024.0 * 1024.0)
        }
        return mb > maxMb
    }

    fun buildUsgsUrl(query: String, limit: Int, window: PublicationWindow = PublicationWindow.AnyTime, page: Int = 1): String = buildString {
        append(USGS_ENDPOINT).append("?typeName=Report&page_number=").append(page.coerceAtLeast(1)).append("&page_size=").append(limit.coerceIn(1, 25))
        val terms = safeTerms(query)
        if (terms.isNotEmpty()) append("&q=").append(enc(terms.joinToString(" ")))
        if (window is PublicationWindow.LastDays) append("&pub_x_days=").append(window.days.coerceAtLeast(1) + 1)
    }

    fun parseUsgs(body: String, maxPdfMb: Double = 50.0): List<ScientificArticle> {
        val records = (parseRoot(body) as? JsonObject)?.arr("records") ?: return emptyList()
        return records.mapNotNull { elem ->
            val row = elem as? JsonObject ?: return@mapNotNull null
            val state = row.str("state")
            if (state != null && !state.equals("published", true)) return@mapNotNull null
            val title = clean(row.str("title")) ?: return@mapNotNull null
            val id = row.str("indexId") ?: row.str("id") ?: return@mapNotNull null
            val doi = row.str("doi")
            val authors = row.obj("contributors")?.arr("authors")?.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                (obj.str("text") ?: obj.str("given")?.let { g -> listOfNotNull(g, obj.str("family")).joinToString(" ") })
                    ?.takeIf(String::isNotBlank)
            }.orEmpty()
            var pdfUrl: String? = null
            row.arr("links")?.forEach { el ->
                if (pdfUrl != null) return@forEach
                val link = el as? JsonObject ?: return@forEach
                val url = link.str("url") ?: return@forEach
                val isPdf = link.obj("type")?.str("text").equals("pdf", true) || url.endsWith(".pdf", true)
                val rel = link.obj("rel")?.str("text").orEmpty()
                if (isPdf && (rel.contains("Document", true) || rel.isEmpty() || url.endsWith(".pdf", true)) &&
                    !isPdfTooLarge(link.str("size"), maxPdfMb)
                ) pdfUrl = url.replaceFirst("http://", "https://")
            }
            ScientificArticle(
                id = "usgs_$id", title = title, authors = authors,
                abstractText = clean(row.str("docAbstract") ?: row.str("abstract")),
                year = yearOf(row.str("publicationYear") ?: row.str("displayToPublicDate")),
                source = ScientificSource.USGS, pdfUrl = pdfUrl,
                landingUrl = doi?.let { "https://doi.org/$it" } ?: "https://pubs.usgs.gov/publication/$id",
                doi = doi, journal = row.obj("seriesTitle")?.str("text") ?: "USGS Publications",
            )
        }
    }

    fun buildPsyArxivUrl(
        query: String,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        todayEpochMs: Long = System.currentTimeMillis(),
        page: Int = 1,
        subjectIds: List<String> = emptyList(),
    ): String = buildString {
        append(PSYARXIV_ENDPOINT).append("?language=en&page=").append(page.coerceAtLeast(1)).append("&per_page=").append(limit.coerceIn(1, 25))
        append("&sort=").append(if (feedMode == FeedMode.RECENT) "newest" else "relevance")
        window.fromIsoDate(todayEpochMs)?.let { append("&from=").append(enc(it)) }
        window.toIsoDate(todayEpochMs)?.let { append("&to=").append(enc(it)) }
        val terms = safeTerms(query)
        if (subjectIds.isNotEmpty()) append("&subjects=").append(enc(subjectIds.joinToString(",")))
        if (terms.isNotEmpty()) append("&q=").append(enc(terms.joinToString(" ") { "\"$it\"" }))
    }

    fun parsePsyArxiv(body: String): List<ScientificArticle> {
        val results = (parseRoot(body) as? JsonObject)?.arr("results") ?: return emptyList()
        return results.mapNotNull { elem ->
            val row = elem as? JsonObject ?: return@mapNotNull null
            val id = row.str("id") ?: return@mapNotNull null
            val title = clean(row.str("title")) ?: return@mapNotNull null
            val authors = row.arr("authors")?.mapNotNull { (it as? JsonObject)?.str("name") }.orEmpty()
            val doi = row.str("doi")
            val ver = row.intVal("version").takeIf { it > 0 }
            val pdf = (row.str("pdfUrl") ?: row.str("downloadUrl") ?: row.str("fileUrl"))
                ?.let { if (it.startsWith("http")) it else "https://www.psyarxiv.org$it" }
                ?: ver?.let { "https://www.psyarxiv.org/preprint/$id/v$it.pdf" }
            ScientificArticle(
                id = "psyarxiv_$id", title = title, authors = authors,
                abstractText = clean(row.str("abstract")), year = yearOf(row.str("firstPostedAt")),
                source = ScientificSource.PSYARXIV, pdfUrl = pdf,
                landingUrl = doi?.let { "https://doi.org/$it" } ?: "https://www.psyarxiv.org/preprints/$id",
                doi = doi, journal = "PsyArXiv",
            )
        }
    }

    fun buildElifeUrl(
        query: String,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
        todayEpochMs: Long = System.currentTimeMillis(),
        page: Int = 1,
        subjects: List<String> = emptyList(),
    ): String = buildString {
        append(ELIFE_ENDPOINT).append("?for=").append(enc(safeTerms(query).joinToString(" ")))
        append("&type[]=research-article&use-date=published&per-page=").append(limit.coerceIn(1, 25)).append("&page=").append(page.coerceAtLeast(1))
        append("&sort=").append(if (feedMode == FeedMode.RECENT) "date" else "relevance").append("&order=desc")
        window.fromIsoDate(todayEpochMs)?.let { append("&start-date=").append(enc(it)) }
        window.toIsoDate(todayEpochMs)?.let { append("&end-date=").append(enc(it)) }
        subjects.forEach { append("&subject[]=").append(enc(it)) }
    }

    fun parseElife(body: String): List<ScientificArticle> {
        val items = (parseRoot(body) as? JsonObject)?.arr("items") ?: return emptyList()
        return items.mapNotNull { elem ->
            val row = elem as? JsonObject ?: return@mapNotNull null
            val id = row.str("id") ?: return@mapNotNull null
            val title = clean(row.str("title")) ?: return@mapNotNull null
            val authors = row.arr("authors")?.mapNotNull { el ->
                val au = el as? JsonObject ?: return@mapNotNull null
                (au.str("name") ?: au.str("preferred"))?.takeIf(String::isNotBlank)
            }.orEmpty()
            val abstractText = row.obj("abstract")?.arr("content")
                ?.mapNotNull { clean((it as? JsonObject)?.str("text")) }
                ?.joinToString(" ")?.takeIf(String::isNotBlank)
            ScientificArticle(
                id = "elife_$id", title = title, authors = authors, abstractText = abstractText,
                year = yearOf(row.str("published")), source = ScientificSource.ELIFE,
                pdfUrl = row.str("pdf")?.replaceFirst("http://", "https://") ?: row.intVal("version").takeIf { it > 0 }?.let { "https://elifesciences.org/articles/$id/elife-$id-v$it.pdf" },
                landingUrl = "https://elifesciences.org/articles/$id",
                doi = row.str("doi"), journal = "eLife",
            )
        }
    }

    fun buildWorldBankUrl(
        query: String,
        limit: Int,
        window: PublicationWindow = PublicationWindow.AnyTime,
        todayEpochMs: Long = System.currentTimeMillis(),
        page: Int = 1,
    ): String = buildString {
        val n = limit.coerceIn(1, 25)
        append(WORLD_BANK_ENDPOINT).append("?format=json&fl=").append(enc(WB_FIELDS))
        append("&rows=").append(n).append("&os=").append((page.coerceAtLeast(1) - 1) * n)
        append("&docty=").append(enc("Policy Research Working Paper"))
        val terms = safeTerms(query)
        if (terms.isNotEmpty()) append("&qterm=").append(enc(terms.joinToString(" ")))
        window.fromIsoDate(todayEpochMs)?.let { append("&strdate=").append(enc(it)) }
        window.toIsoDate(todayEpochMs)?.let { append("&enddate=").append(enc(it)) }
    }

    fun parseWorldBank(body: String): List<ScientificArticle> {
        val docs = (parseRoot(body) as? JsonObject)?.obj("documents") ?: return emptyList()
        return docs.entries.mapNotNull { (key, value) ->
            if (key == "facets") return@mapNotNull null
            val row = value as? JsonObject ?: return@mapNotNull null
            val guid = row.str("guid") ?: key
            val title = clean(row.str("display_title")) ?: return@mapNotNull null
            val authors = when (val raw = row["authors"] ?: row["authr"]) {
                is JsonObject -> raw.values.mapNotNull { (it as? JsonObject)?.str("author") }
                is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                is JsonPrimitive -> raw.contentOrNull?.split(';')?.map { it.trim() }?.filter(String::isNotEmpty).orEmpty()
                else -> emptyList()
            }
            val abstractText = when (val abs = row["abstracts"]) {
                is JsonObject -> clean(abs.str("cdata!"))
                is JsonPrimitive -> clean(abs.contentOrNull)
                else -> null
            }
            ScientificArticle(
                id = "wb_$guid", title = title, authors = authors, abstractText = abstractText,
                year = yearOf(row.str("docdt")), source = ScientificSource.WORLD_BANK,
                pdfUrl = row.str("pdfurl")?.replaceFirst("http://", "https://"),
                landingUrl = row.str("url")?.replaceFirst("http://", "https://")
                    ?: "https://documents.worldbank.org/en/publication/documents-reports/documentdetail/$guid",
                doi = null,
                journal = row.str("repnb")?.let { "World Bank PRWP $it" } ?: "World Bank Working Papers",
            )
        }
    }

    fun isoWeekParam(epochMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = epochMs }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val isoDow = if (dow == Calendar.SUNDAY) 7 else dow - 1
        cal.add(Calendar.DAY_OF_MONTH, 4 - isoDow)
        return String.format(Locale.US, "%04d-W%02d", cal.get(Calendar.YEAR), ((cal.get(Calendar.DAY_OF_YEAR) - 1) / 7) + 1)
    }

    fun isoMonthParam(epochMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = epochMs }
        return String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    fun buildDailyPapersUrl(feedMode: FeedMode, page: Int = 0, limit: Int = 50, todayEpochMs: Long = System.currentTimeMillis()): String {
        val (k, v) = if (feedMode == FeedMode.POPULAR) "month" to isoMonthParam(todayEpochMs) else "week" to isoWeekParam(todayEpochMs)
        return "$HF_DAILY_PAPERS_ENDPOINT?$k=${enc(v)}&limit=${limit.coerceIn(1, 50)}&p=${page.coerceAtLeast(0)}"
    }

    fun parseDailyPaperArxivIds(body: String, maxResults: Int = 25): List<String> {
        val arr = parseRoot(body) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val p = (el as? JsonObject)?.obj("paper") ?: return@mapNotNull null
            p.str("id")?.let { it to p.intVal("upvotes") }
        }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .map { it.first }.distinct().take(maxResults.coerceIn(1, 50))
    }
}
