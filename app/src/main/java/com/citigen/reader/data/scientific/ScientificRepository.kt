package com.citigen.reader.data.scientific

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

data class ScientificPaper(
    val id: String,
    val title: String,
    val authors: List<String>,
    val abstractText: String?,
    val pdfUrl: String?,
    val landingUrl: String?,
    val source: String,
    val year: Int?
)

class ScientificRepository(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun searchAll(query: String): List<ScientificPaper> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ScientificPaper>()
        val encoded = URLEncoder.encode(query, "UTF-8")

        // 1. OpenAlex
        try {
            val req = Request.Builder()
                .url("https://api.openalex.org/works?search=$encoded&per-page=10")
                .header("User-Agent", "CitigenReader/1.0 (mailto:support@citigen.reader)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string() ?: "")
                    val array = json.optJSONArray("results") ?: org.json.JSONArray()
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val title = item.optString("title")
                        val doi = item.optString("doi")
                        val landingUrl = item.optString("id").let { if (it.startsWith("http")) it else doi }
                        
                        val authorships = item.optJSONArray("authorships") ?: org.json.JSONArray()
                        val authors = mutableListOf<String>()
                        for (a in 0 until authorships.length()) {
                            val authorObj = authorships.optJSONObject(a)?.optJSONObject("author")
                            authorObj?.optString("display_name")?.let { authors.add(it) }
                        }

                        val bestOa = item.optJSONObject("open_access")
                        var pdfUrl = bestOa?.optString("oa_url")

                        if (pdfUrl.isNullOrEmpty()) {
                            val locations = item.optJSONArray("locations") ?: org.json.JSONArray()
                            for (l in 0 until locations.length()) {
                                val loc = locations.optJSONObject(l)
                                val url = loc?.optString("pdf_url") ?: loc?.optString("landing_url")
                                if (!url.isNullOrEmpty()) {
                                    pdfUrl = url
                                    break
                                }
                            }
                        }

                        results.add(
                            ScientificPaper(
                                id = id,
                                title = title.ifEmpty { "Untitled" },
                                authors = authors,
                                abstractText = item.optJSONObject("abstract_inverted_index")?.toString(),
                                pdfUrl = pdfUrl,
                                landingUrl = landingUrl.ifEmpty { pdfUrl },
                                source = "OpenAlex",
                                year = item.optInt("publication_year").let { if (it > 0) it else null }
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. arXiv
        try {
            val req = Request.Builder()
                .url("https://export.arxiv.org/api/query?search_query=all:$encoded&max_results=10")
                .header("User-Agent", "CitigenReader/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val xml = resp.body?.string() ?: ""
                    // Simple regex/parsing for arXiv entries
                    val entryRegex = "<entry>([\\s\\S]*?)</entry>".toRegex()
                    val titleRegex = "<title>([\\s\\S]*?)</title>".toRegex()
                    val authorRegex = "<name>([\\s\\S]*?)</name>".toRegex()
                    val idRegex = "<id>([\\s\\S]*?)</id>".toRegex()

                    for (match in entryRegex.findAll(xml)) {
                        val content = match.value
                        val title = titleRegex.find(content)?.groupValues?.get(1)?.trim()?.replace("\n", " ") ?: "Untitled"
                        val id = idRegex.find(content)?.groupValues?.get(1)?.trim() ?: ""
                        val authors = authorRegex.findAll(content).map { it.groupValues[1].trim() }.toList()
                        val pdfUrl = if (id.isNotEmpty()) id.replace("/abs/", "/pdf/") + ".pdf" else null

                        results.add(
                            ScientificPaper(
                                id = id,
                                title = title,
                                authors = authors,
                                abstractText = null,
                                pdfUrl = pdfUrl,
                                landingUrl = id,
                                source = "arXiv",
                                year = null
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        results.distinctBy { it.title.lowercase() }
    }

    suspend fun downloadPdf(paper: ScientificPaper, outputFile: File): Boolean = withContext(Dispatchers.IO) {
        val urlsToTry = mutableListOf<String?>()
        paper.pdfUrl?.let { urlsToTry.add(it) }
        paper.landingUrl?.let { urlsToTry.add(it) }

        for (url in urlsToTry) {
            if (url.isNullOrEmpty()) continue
            try {
                val uri = Uri.parse(url)
                val origin = "${uri.scheme}://${uri.authority}"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .header("Accept", "application/pdf,application/xhtml+xml,text/html;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.5")
                    .header("Referer", origin)
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bodyBytes = resp.body?.bytes() ?: byteArrayOf()
                        val isPdf = bodyBytes.size > 5 &&
                                bodyBytes[0] == '%'.code.toByte() &&
                                bodyBytes[1] == 'P'.code.toByte() &&
                                bodyBytes[2] == 'D'.code.toByte() &&
                                bodyBytes[3] == 'F'.code.toByte()

                        if (isPdf) {
                            outputFile.writeBytes(bodyBytes)
                            return@withContext true
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        false
    }
}
