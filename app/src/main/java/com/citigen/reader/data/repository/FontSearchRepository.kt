package com.citigen.reader.data.repository

import com.citigen.reader.data.publicbooks.PublicBookHttp
import org.json.JSONArray

/**
 * Searches the two font sources requested for CITIGEN:
 *
 * - `brabadu/awesome-fonts` supplies the curated font-family names.
 * - `google/fonts` supplies the actual TTF/OTF files that can be downloaded.
 *
 * The GitHub contents API is used instead of code search (which requires a
 * token), and directory listings are cached for the lifetime of the process.
 */
object FontSearchRepository {
    private const val GOOGLE_API = "https://api.github.com/repos/google/fonts/contents"
    private const val AWESOME_README =
        "https://raw.githubusercontent.com/brabadu/awesome-fonts/master/README.md"
    private val collections = listOf("ofl", "apache", "ufl")
    private val markdownLink = Regex("""\[([^\]]{2,60})\]\(([^)]+)\)""")

    private data class Directory(val collection: String, val name: String, val apiUrl: String)
    private data class Candidate(val value: String, val fromAwesomeFonts: Boolean)

    private var cachedDirectories: List<Directory>? = null
    private var cachedAwesomeNames: List<String>? = null
    private val queryCache = mutableMapOf<String, List<FontCatalogEntry>>()

    suspend fun search(query: String): Result<List<FontCatalogEntry>> = runCatching {
        val trimmed = query.trim()
        queryCache[trimmed]?.let { return@runCatching it }
        val needle = normalize(query)
        val local = FontCatalog.entries.filter { entry ->
            needle.isEmpty() || listOf(entry.label, entry.fileName, entry.source)
                .any { normalize(it).contains(needle) }
        }
        if (needle.isEmpty()) return@runCatching local

        val candidates = buildList {
            add(Candidate(needle, fromAwesomeFonts = false))
            awesomeNames()
                .filter { normalize(it).contains(needle) || needle.contains(normalize(it)) }
                .take(12)
                .forEach { add(Candidate(normalize(it), fromAwesomeFonts = true)) }
        }
        val matched = directories().mapNotNull { directory ->
            val candidate = candidates.firstOrNull { directory.matches(it.value) } ?: return@mapNotNull null
            directory to candidate.fromAwesomeFonts
        }
        // Multiple candidates can match the same family; prefer the curated source label.
        val unique = linkedMapOf<String, Boolean>()
        matched.forEach { (directory, fromAwesomeFonts) ->
            val key = "${directory.collection}/${directory.name}"
            unique[key] = (unique[key] ?: false) || fromAwesomeFonts
        }

        val remote = unique.entries.take(12).flatMap { (path, fromAwesomeFonts) ->
            val collection = path.substringBefore('/')
            val family = path.substringAfter('/')
            fontFiles(collection, family, fromAwesomeFonts)
        }.take(36)
        val results = (local + remote).distinctBy { it.url.lowercase() }
        queryCache[trimmed] = results
        results
    }

    private suspend fun awesomeNames(): List<String> {
        cachedAwesomeNames?.let { return it }
        val text = PublicBookHttp.get(AWESOME_README)
        val names = text.lineSequence()
            .flatMap { line -> markdownLink.findAll(line).map { it.groupValues[1] } }
            .map { it.trim() }
            .filter { it.length >= 3 && !it.contains("font-contrast", ignoreCase = true) }
            .distinctBy { normalize(it) }
            .toList()
        cachedAwesomeNames = names
        return names
    }

    private suspend fun directories(): List<Directory> {
        cachedDirectories?.let { return it }
        val result = mutableListOf<Directory>()
        collections.forEach { collection ->
            val payload = PublicBookHttp.get(
                "$GOOGLE_API/$collection",
                mapOf("Accept" to "application/vnd.github+json"),
            )
            val items = JSONArray(payload)
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                if (item.optString("type") != "dir") continue
                val name = item.optString("name")
                val url = item.optString("url")
                if (name.isNotBlank() && url.isNotBlank()) {
                    result += Directory(collection, name, url)
                }
            }
        }
        cachedDirectories = result
        return result
    }

    private suspend fun fontFiles(
        collection: String,
        family: String,
        fromAwesomeFonts: Boolean,
    ): List<FontCatalogEntry> {
        val apiUrl = directories().first {
            it.collection == collection && it.name == family
        }.apiUrl
        val payload = PublicBookHttp.get(
            apiUrl,
            mapOf("Accept" to "application/vnd.github+json"),
        )
        val items = JSONArray(payload)
        val files = buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val name = item.optString("name")
                val extension = name.substringAfterLast('.', "").lowercase()
                if (extension !in setOf("ttf", "otf")) continue
                val url = item.optString("download_url").ifBlank {
                    "https://raw.githubusercontent.com/google/fonts/main/$collection/$family/$name"
                }
                add(FontCatalogEntry(
                    id = "$collection/$family/$name",
                    label = listOf(family, name.substringBeforeLast('.'))
                        .distinct()
                        .joinToString(" "),
                    fileName = name,
                    url = url,
                    source = if (fromAwesomeFonts) {
                        "brabadu/awesome-fonts + google/fonts"
                    } else {
                        "google/fonts"
                    },
                ))
            }
        }
        return files.sortedWith(
            compareBy<FontCatalogEntry> {
                when {
                    it.fileName.contains("regular", ignoreCase = true) -> 0
                    it.fileName.contains("bold", ignoreCase = true) -> 2
                    else -> 1
                }
            }.thenBy { it.fileName },
        ).take(4)
    }

    private fun Directory.matches(candidate: String): Boolean {
        val name = normalize(name)
        return name.contains(candidate) || (candidate.length >= 4 && candidate.contains(name))
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("""[^a-z0-9]+"""), "")
}
