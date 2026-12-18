package com.citigen.reader.data.repository

import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Native Wiktionary client used by CITIGEN's dictionary.
 *
 * It follows the same shape as the dictionary in Liseur: a normalised HTTPS
 * site root drives both the definition API and the browser entry link, English
 * uses the definition REST endpoint, other editions fall back to Parsoid HTML,
 * and grammatical "form of" links are resolved into plain base forms.
 */
object DictionaryUrl {
    const val DEFAULT_BASE_URL = "https://en.wiktionary.org"

    fun normalise(input: String): String? {
        val trimmed = input.trim().substringBefore('?').substringBefore('#')
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host.orEmpty()
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        return (uri.scheme + "://" + host + uri.path.orEmpty()).trimEnd('/')
    }

    fun definitionApi(base: String, term: String): String =
        "${normalise(base) ?: DEFAULT_BASE_URL}/api/rest_v1/page/definition/${encode(term)}"

    fun pageHtmlApi(base: String, term: String): String =
        "${normalise(base) ?: DEFAULT_BASE_URL}/api/rest_v1/page/html/${encode(term)}"

    fun entryPage(base: String, term: String): String =
        "${normalise(base) ?: DEFAULT_BASE_URL}/wiki/${encode(term)}"

    fun translationsPage(base: String, term: String): String =
        "${normalise(base) ?: DEFAULT_BASE_URL}/wiki/${encode(term)}/translations"

    private fun encode(term: String): String =
        URLEncoder.encode(term, "UTF-8").replace("+", "%20")

    fun host(base: String): String =
        runCatching { URI(normalise(base) ?: DEFAULT_BASE_URL).host }.getOrDefault("wiktionary.org")
}

data class WiktionaryEdition(val code: String, val label: String, val host: String)

object WiktionaryEditions {
    val all: List<WiktionaryEdition> = listOf(
        "en" to "English", "fr" to "Français", "de" to "Deutsch", "es" to "Español",
        "it" to "Italiano", "pt" to "Português", "nl" to "Nederlands", "pl" to "Polski",
        "sv" to "Svenska", "da" to "Dansk", "no" to "Norsk", "fi" to "Suomi",
        "cs" to "Čeština", "hu" to "Magyar", "ro" to "Română", "ca" to "Català",
        "el" to "Ελληνικά", "ru" to "Русский", "uk" to "Українська", "tr" to "Türkçe",
        "ar" to "العربية", "fa" to "فارسی", "hi" to "हिन्दी", "ja" to "日本語",
        "ko" to "한국어", "zh" to "中文",
    ).map { (code, label) -> WiktionaryEdition(code, label, "$code.wiktionary.org") }

    fun find(code: String): WiktionaryEdition? = all.firstOrNull { it.code == code }

    fun codeForHost(host: String): String? = all.firstOrNull { it.host.equals(host, true) }?.code

    fun languagesFor(bookLanguage: String?): List<String> {
        val primary = bookLanguage.orEmpty().trim().replace('_', '-')
            .substringBefore('-').lowercase(Locale.ROOT)
        return (listOf(primary).filter { it.isNotBlank() } + "en").distinct().take(2)
    }
}

object DefinitionQuery {
    private val unicodeSpaces = Regex("[\\u00A0\\u1680\\u2000-\\u200A\\u202F\\u205F\\u3000]")
    private val pronunciationMarks = Regex("[·↑ˈˌ]")

    fun clean(raw: String): String {
        var text = raw.lineSequence().firstOrNull().orEmpty()
            .replace(unicodeSpaces, " ")
            .replace('’', '\'')
            .replace(pronunciationMarks, "")
            .trim()
        while (text.isNotEmpty() && !text.first().isLetterOrDigit() && text.first() != '\'') {
            text = text.drop(1)
        }
        while (text.isNotEmpty() && !text.last().isLetterOrDigit() && text.last() != '\'' && text.last() != '-') {
            text = text.dropLast(1)
        }
        return text
    }

    /**
     * Takes the single word a reader selection is pointing at. Long press in
     * PDF/DjVu already selects one word, but an overlong selection should not
     * be sent to Wiktionary as a phrase.
     */
    fun firstWord(raw: String): String {
        val cleaned = clean(raw)
        val match = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*").find(cleaned)
        return (match?.value ?: cleaned).take(MAX_WORD_CHARS)
    }

    private const val MAX_WORD_CHARS = 120

    fun fallbackWords(word: String, languageCode: String): List<String> {
        val candidates = when (languageCode.lowercase(Locale.ROOT)) {
            "en" -> listOf(word.removeSuffix("'s"))
            "fr" -> listOf(word.replace(Regex("^(?:[lsdmntjc]|qu)'(?=.{2})"), ""))
            else -> emptyList()
        }
        return candidates.map { it.trim() }.filter { it.isNotBlank() && it != word }.distinct()
    }
}

data class DictionarySense(
    val partOfSpeech: String,
    val definitions: List<String>,
    val language: String,
)

data class TranslationGroup(val language: String, val terms: List<String>)

data class DefinitionResult(
    val word: String,
    val senses: List<DictionarySense>,
    val translations: List<TranslationGroup>,
    val entryUrl: String,
    val baseUrl: String,
    val sourceLanguage: String,
)

sealed interface DefinitionOutcome {
    data class Found(val result: DefinitionResult) : DefinitionOutcome
    data object NotFound : DefinitionOutcome
    data class Failed(val message: String, val host: String) : DefinitionOutcome
}

/** HTTP + parsing for Wiktionary definitions and translation tables. */
class WiktionaryClient(
    private val userAgent: String = "CITIGEN/0.1.0 (https://github.com/chmouel/liseur; ebook reader)",
) {
    private val edition = WiktionaryEditions.all

    fun define(
        baseUrl: String,
        rawTerm: String,
        languages: List<String>,
        targetLanguage: String? = null,
    ): DefinitionOutcome {
        val term = DefinitionQuery.clean(rawTerm)
        if (term.isEmpty()) return DefinitionOutcome.NotFound
        val base = DictionaryUrl.normalise(baseUrl) ?: DictionaryUrl.DEFAULT_BASE_URL
        val code = WiktionaryEditions.codeForHost(DictionaryUrl.host(base))
        val preferred = languages.ifEmpty { WiktionaryEditions.languagesFor(null) }
        val candidates = listOf(term) + DefinitionQuery.fallbackWords(term, preferred.firstOrNull().orEmpty())
        var lastFailure: DefinitionOutcome.Failed? = null

        for (candidate in candidates) {
            val outcomes = mutableListOf<DefinitionOutcome>()
            val urls = if (code != null && code != "en") {
                listOf(DictionaryUrl.pageHtmlApi(base, candidate))
            } else {
                listOf(DictionaryUrl.definitionApi(base, candidate), DictionaryUrl.pageHtmlApi(base, candidate))
            }
            for ((index, url) in urls.withIndex()) {
                val accept = if (index == 0 && code != "fr" && code != "de") "application/json" else "text/html"
                when (val outcome = fetchDefinition(url, accept, preferred, base, candidate, depth = 0)) {
                    is DefinitionOutcome.Found -> {
                        val translations = targetLanguage?.takeIf { it.isNotBlank() }
                            ?.let { runCatching { translations(base, candidate, it, code) }.getOrDefault(emptyList()) }
                            ?: emptyList()
                        return DefinitionOutcome.Found(outcome.result.copy(translations = translations))
                    }
                    // A 404 from one endpoint must not stop the HTML endpoint or
                    // the next fallback word from being tried.
                    DefinitionOutcome.NotFound -> Unit
                    is DefinitionOutcome.Failed -> lastFailure = outcome
                }
            }
        }
        return lastFailure ?: DefinitionOutcome.NotFound
    }

    fun probe(baseUrl: String): String? {
        val base = DictionaryUrl.normalise(baseUrl) ?: return "Enter an HTTPS dictionary site."
        val outcome = define(base, "book", listOf("en"))
        return if (outcome is DefinitionOutcome.Failed) "${outcome.message} (${outcome.host})" else null
    }

    fun translations(
        baseUrl: String,
        term: String,
        targetLanguage: String,
        editionCode: String? = null,
    ): List<TranslationGroup> {
        val base = DictionaryUrl.normalise(baseUrl) ?: return emptyList()
        val target = targetLanguage.trim().lowercase(Locale.ROOT).substringBefore('-')
        val sources = listOfNotNull(editionCode, *WiktionaryEditions.languagesFor(null).toTypedArray()).distinct()
            .filter { it != target }
        if (target.isEmpty()) return emptyList()
        val pages = listOf(DictionaryUrl.pageHtmlApi(base, term), DictionaryUrl.pageHtmlApi(base, "$term/translations"))
        for (page in pages) {
            val response = get(page, "text/html") ?: continue
            val doc = Jsoup.parse(response.body)
            val groups = mutableListOf<TranslationGroup>()
            for (heading in doc.select("h2, h3")) {
                val label = heading.text().lowercase(Locale.ROOT)
                if (!listOf("translation", "traduc", "übersetzung", "vertaling", "перевод", "tłumaczeni",
                        "översättning", "oversettelse", "oversættelse", "käännökset").any { label.contains(it) }) continue
                val terms = mutableListOf<String>()
                var node = heading.nextElementSibling()
                while (node != null && node.tagName() !in setOf("h2", "h3")) {
                    node.select("[lang]").forEach { element ->
                        val language = element.attr("lang").lowercase(Locale.ROOT).substringBefore('-')
                        if (language == target) {
                            val value = element.text().trim()
                            if (value.isNotBlank() && value !in terms) terms += value
                        }
                    }
                    node = node.nextElementSibling()
                }
                if (terms.isNotEmpty()) groups += TranslationGroup(target, terms.take(12))
            }
            if (groups.isNotEmpty()) return groups
            if (page != pages.last()) continue
        }
        return emptyList()
    }

    private fun fetchDefinition(
        url: String,
        accept: String,
        languages: List<String>,
        base: String,
        displayedTerm: String,
        depth: Int,
    ): DefinitionOutcome {
        val response = get(url, accept) ?: return DefinitionOutcome.Failed("Network error", DictionaryUrl.host(base))
        if (response.code == 404) return DefinitionOutcome.NotFound
        if (response.code !in 200..299) {
            return DefinitionOutcome.Failed("HTTP ${response.code}", DictionaryUrl.host(base))
        }
        val senses = if (accept == "application/json" && response.body.trimStart().startsWith("{")) {
            parseJsonDefinition(response.body, languages)
        } else {
            parseHtmlDefinition(response.body, languages, WiktionaryEditions.codeForHost(DictionaryUrl.host(base)))
        }
        if (senses.isEmpty()) return DefinitionOutcome.NotFound

        val expanded = if (depth < 2) resolveReferences(base, senses, languages, depth) else senses
        return DefinitionOutcome.Found(
            DefinitionResult(
                word = displayedTerm,
                senses = expanded,
                translations = emptyList(),
                entryUrl = DictionaryUrl.entryPage(base, displayedTerm),
                baseUrl = base,
                sourceLanguage = expanded.firstOrNull()?.language.orEmpty(),
            ),
        )
    }

    private fun parseJsonDefinition(body: String, languages: List<String>): List<DictionarySense> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<DictionarySense>()
        for (code in languages) {
            val languageObject = root.optJSONObject(code) ?: continue
            val parts = languageObject.optJSONArray("partOfSpeech") ?: continue
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val pos = part.optString("partOfSpeech").takeIf { it.isNotBlank() } ?: continue
                val defs = mutableListOf<String>()
                val refs = mutableListOf<String>()
                val definitions = part.optJSONArray("definitions") ?: continue
                for (j in 0 until definitions.length()) {
                    val item = definitions.optJSONObject(j) ?: continue
                    val html = item.optString("definition")
                    val doc = Jsoup.parseBodyFragment(html)
                    doc.select("a.form-of-definition").forEach { link ->
                        val href = link.attr("href")
                        if (href.startsWith("./") || href.startsWith("/wiki/")) {
                            refs += link.text().trim()
                        }
                    }
                    val text = doc.text().replace(Regex("\\s+"), " ").trim()
                    if (text.isNotBlank() && text !in defs) defs += text
                    if (defs.size >= 4) break
                }
                if (defs.isEmpty()) continue
                result += DictionarySense(pos, defs + refs.take(2).map { "See $it" }, code)
                if (result.size >= 6) return result
            }
        }
        return result
    }

    private fun parseHtmlDefinition(body: String, languages: List<String>, editionCode: String?): List<DictionarySense> {
        val doc = Jsoup.parse(body)
        val result = mutableListOf<DictionarySense>()
        val sections = doc.select("section:has(> h2)")
        val roots = if (sections.isEmpty()) listOf(doc.body()) else sections
        for (section in roots) {
            val heading = section.selectFirst("h2")
            val code = languageCode(heading?.text().orEmpty()) ?: editionCode ?: languages.firstOrNull() ?: "en"
            if (code !in languages) continue
            val subheadings = section.select("h3, h4")
            if (subheadings.isEmpty()) {
                val defs = section.select("ol > li, dl > dd").map { it.text().trim() }
                    .filter { it.isNotBlank() }.take(4)
                if (defs.isNotEmpty()) result += DictionarySense("entry", defs, code)
            } else {
                for (sub in subheadings) {
                    val pos = sub.text().replace(Regex("\\s*\\d+$"), "").trim()
                        .ifBlank { "entry" }
                    val defs = mutableListOf<String>()
                    var node = sub.nextElementSibling()
                    while (node != null && node.tagName() !in setOf("h3", "h4", "h2")) {
                        node.select("ol > li, dl > dd").forEach { element ->
                            val text = element.text().replace(Regex("\\s+"), " ").trim()
                            if (text.isNotBlank() && text !in defs) defs += text
                        }
                        if (defs.size >= 4) break
                        node = node.nextElementSibling()
                    }
                    if (defs.isNotEmpty()) result += DictionarySense(pos, defs.take(4), code)
                    if (result.size >= 6) break
                }
            }
            if (result.size >= 6) break
        }
        return result
    }

    private fun resolveReferences(
        base: String,
        senses: List<DictionarySense>,
        languages: List<String>,
        depth: Int,
    ): List<DictionarySense> {
        val refs = senses.asSequence().flatMap { sense -> sense.definitions.asSequence() }
            .map { Regex("^See (.+)$").find(it)?.groupValues?.get(1) }
            .filterNotNull().distinct().take(2).toList()
        if (refs.isEmpty()) return senses
        val additions = mutableListOf<DictionarySense>()
        for (ref in refs) {
            if (ref.equals(senses.firstOrNull()?.partOfSpeech, true)) continue
            val nested = when (
                val outcome = fetchDefinition(
                    DictionaryUrl.definitionApi(base, ref),
                    "application/json",
                    languages,
                    base,
                    ref,
                    depth + 1,
                )
            ) {
                is DefinitionOutcome.Found -> outcome.result.senses.take(1)
                else -> emptyList()
            }
            additions += nested
        }
        return (senses + additions).take(6)
    }

    private fun languageCode(heading: String): String? {
        val lower = heading.trim().lowercase(Locale.ROOT)
        return WiktionaryEditions.all.firstOrNull { it.label.lowercase(Locale.ROOT) == lower }?.code
            ?: WiktionaryEditions.all.firstOrNull { it.code == lower }?.code
    }

    private fun get(url: String, accept: String): HttpResponse? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", accept)
        connection.setRequestProperty("User-Agent", userAgent)
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            HttpResponse(code, body)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private data class HttpResponse(val code: Int, val body: String)
}
