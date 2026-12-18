package com.citigen.reader.data.publicbooks

import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder

/** One Project Gutenberg book resolved from OPDS with Gutendex JSON fallback. */
data class GutenbergBook(
    val id: String,
    val title: String,
    val author: String?,
    val subjects: List<String>,
    val language: String?,
    val year: Int?,
    val coverUrl: String?,
    val detailUrl: String,
    val downloadUrl: String,
    val format: PublicBookFormat,
)

object GutenbergCatalog {
    private const val BASE = "https://www.gutenberg.org"
    private const val SEARCH_URL = "$BASE/ebooks/search.opds/"
    private const val GUTENDEX_URL = "https://gutendex.com/books"

    private val ACCEPT = mapOf(
        "Accept" to "application/atom+xml,application/xml;q=0.9,*/*;q=0.8",
    )

    private val EBOOK_ID = Regex("/ebooks/(\\d+)\\.opds")

    suspend fun search(query: String, limit: Int): List<GutenbergBook> {
        val wanted = limit.coerceIn(1, 25)
        val opdsResults = runCatching { searchOpds(query, wanted) }.getOrDefault(emptyList())
        if (opdsResults.isNotEmpty()) return opdsResults
        return runCatching { searchGutendex(query, wanted) }.getOrDefault(emptyList())
    }

    private suspend fun searchOpds(query: String, wanted: Int): List<GutenbergBook> {
        val url = "$SEARCH_URL?query=${URLEncoder.encode(query, "UTF-8")}"
        val xml = PublicBookHttp.get(url, ACCEPT)
        val document = Jsoup.parse(xml, url, Parser.xmlParser())

        return document.select("entry").mapNotNull { entry ->
            val title = entry.getElementsByTag("title").firstOrNull()
                ?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val subsection = entry.getElementsByTag("link").firstOrNull { link ->
                link.attr("rel").equals("subsection", ignoreCase = true)
            }?.attr("href").orEmpty()
            val id = EBOOK_ID.find(subsection)?.groupValues?.get(1)
                ?: return@mapNotNull null
            val author = entry.getElementsByTag("content").firstOrNull()
                ?.text()?.trim()?.takeIf { it.isNotBlank() }

            GutenbergBook(
                id = id,
                title = title,
                author = author,
                subjects = emptyList(),
                language = null,
                year = null,
                coverUrl = "$BASE/cache/epub/$id/pg$id.cover.medium.jpg",
                detailUrl = "$BASE/ebooks/$id",
                downloadUrl = "$BASE/ebooks/$id.epub.noimages",
                format = PublicBookFormat.EPUB,
            )
        }.distinctBy { it.id }.take(wanted)
    }

    private suspend fun searchGutendex(query: String, wanted: Int): List<GutenbergBook> {
        val url = "$GUTENDEX_URL?search=${URLEncoder.encode(query, "UTF-8")}"
        val raw = PublicBookHttp.get(url, mapOf("Accept" to "application/json"))
        val results = JSONObject(raw).optJSONArray("results") ?: return emptyList()

        return buildList {
            for (i in 0 until results.length()) {
                if (size >= wanted) break
                val item = results.optJSONObject(i) ?: continue
                val id = item.optInt("id", -1).takeIf { it > 0 }?.toString() ?: continue
                val title = item.optString("title").trim().takeIf { it.isNotBlank() } ?: continue

                val authorsArr = item.optJSONArray("authors")
                val author = authorsArr?.optJSONObject(0)?.optString("name")
                    ?.trim()?.takeIf { it.isNotBlank() }

                val subjectsArr = item.optJSONArray("subjects")
                val subjects = buildList {
                    if (subjectsArr != null) {
                        for (j in 0 until subjectsArr.length()) {
                            subjectsArr.optString(j).trim().takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }

                val languagesArr = item.optJSONArray("languages")
                val language = languagesArr?.optString(0)?.trim()?.takeIf { it.isNotBlank() }

                val formats = item.optJSONObject("formats")
                val (format, downloadUrl) = pickFormat(id, formats)
                val coverUrl = formats?.optString("image/jpeg")?.takeIf { it.startsWith("http") }
                    ?: "$BASE/cache/epub/$id/pg$id.cover.medium.jpg"

                add(
                    GutenbergBook(
                        id = id,
                        title = title,
                        author = author,
                        subjects = subjects,
                        language = language,
                        year = null,
                        coverUrl = coverUrl,
                        detailUrl = "$BASE/ebooks/$id",
                        downloadUrl = downloadUrl,
                        format = format,
                    )
                )
            }
        }
    }

    private fun pickFormat(id: String, formats: JSONObject?): Pair<PublicBookFormat, String> {
        if (formats != null) {
            val keys = formats.keys().asSequence().toList()
            keys.firstOrNull { it.startsWith("application/epub") }?.let { k ->
                val u = formats.optString(k)
                if (u.startsWith("http")) return PublicBookFormat.EPUB to u
            }
            keys.firstOrNull { it.startsWith("text/plain") && !formats.optString(it).endsWith(".zip") }?.let { k ->
                val u = formats.optString(k)
                if (u.startsWith("http")) return PublicBookFormat.TXT to u
            }
            keys.firstOrNull { it.startsWith("application/pdf") }?.let { k ->
                val u = formats.optString(k)
                if (u.startsWith("http")) return PublicBookFormat.PDF to u
            }
        }
        return PublicBookFormat.EPUB to "$BASE/ebooks/$id.epub.noimages"
    }
}
