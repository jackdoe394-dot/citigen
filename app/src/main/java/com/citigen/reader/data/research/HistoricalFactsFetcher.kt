package com.citigen.reader.data.research

import android.net.Uri
import com.citigen.reader.data.db.CivilizationFactsDao
import com.citigen.reader.data.model.CivilizationFacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One real museum object returned by the Met Open Access API. */
data class ArtifactFact(
    val id: Int,
    val title: String,
    val date: String,
    val medium: String,
    val imageUrl: String?,
)

/** The three native panels shown for a civilization. */
data class CivilizationFactsBundle(
    val historySummary: String,
    val mythologyAndReligion: String,
    val artifacts: List<ArtifactFact>,
    val isFromCache: Boolean = false,
)

/**
 * Fetches historical summaries, mythology/religion overviews and archaeological
 * objects without leaving the app. Wikipedia supplies the text and the Met
 * Museum Open Access API supplies photographed artifacts; both are free and
 * need no API key. Results are cached in Room by the caller's DAO, so opening
 * a civilization once makes its facts readable offline.
 */
object HistoricalFactsFetcher {

    suspend fun getOrFetchFacts(
        dao: CivilizationFactsDao,
        civilizationId: String,
        civilizationName: String,
        forceRefresh: Boolean = false,
    ): Result<CivilizationFactsBundle> = withContext(Dispatchers.IO) {
        val cached = runCatching { dao.getById(civilizationId) }.getOrNull()

        if (cached != null && !forceRefresh) {
            return@withContext Result.success(cached.toBundle())
        }

        loadFromNetwork(civilizationName).fold(
            onSuccess = { fresh ->
                runCatching {
                    dao.upsert(
                        CivilizationFacts(
                            civilizationId = civilizationId,
                            historySummary = fresh.historySummary,
                            mythologyAndReligion = fresh.mythologyAndReligion,
                            artifactsJson = serializeArtifacts(fresh.artifacts),
                            cachedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                Result.success(fresh)
            },
            onFailure = { error ->
                // Offline refresh: keep showing the last good snapshot instead
                // of replacing readable facts with an error screen.
                if (cached != null) {
                    Result.success(cached.toBundle())
                } else {
                    Result.failure(error)
                }
            },
        )
    }

    private suspend fun loadFromNetwork(civilizationName: String): Result<CivilizationFactsBundle> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanName = civilizationName.substringBefore("(").trim()
                if (cleanName.isBlank()) error("This civilization has no usable name")

                val historyDeferred = async { fetchWikipediaExtract(cleanName) }
                val mythologyDeferred = async {
                    fetchWikipediaExtract("$cleanName mythology")
                        ?: fetchWikipediaExtract("$cleanName religion")
                }
                val artifactsDeferred = async { fetchMetArtifacts(cleanName, limit = 5) }

                CivilizationFactsBundle(
                    historySummary = historyDeferred.await()
                        ?: "No historical summary was found for this civilization.",
                    mythologyAndReligion = mythologyDeferred.await()
                        ?: "No mythology or religion overview was found for this civilization.",
                    artifacts = artifactsDeferred.await(),
                )
            }
        }

    private fun CivilizationFacts.toBundle() = CivilizationFactsBundle(
        historySummary = historySummary.ifBlank { "No historical summary was found for this civilization." },
        mythologyAndReligion = mythologyAndReligion
            .ifBlank { "No mythology or religion overview was found for this civilization." },
        artifacts = deserializeArtifacts(artifactsJson),
        isFromCache = true,
    )

    /** Up to 2,500 characters of clean plain-text extract, in one request. */
    private fun fetchWikipediaExtract(query: String): String? {
        val encoded = Uri.encode(query)
        val url = "https://en.wikipedia.org/w/api.php" +
            "?action=query&generator=search&gsrsearch=$encoded&gsrlimit=1" +
            "&prop=extracts&explaintext=1&exchars=2500&redirects=1&format=json"

        val json = JSONObject(httpGet(url))
        val pages = json.optJSONObject("query")?.optJSONObject("pages") ?: return null
        val firstKey = pages.keys().asSequence().firstOrNull() ?: return null
        return pages.getJSONObject(firstKey)
            .optString("extract")
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private suspend fun fetchMetArtifacts(query: String, limit: Int): List<ArtifactFact> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = Uri.encode(query)
                val searchUrl = "https://collectionapi.metmuseum.org/public/collection/v1/search" +
                    "?hasImages=true&q=$encoded"
                val searchJson = JSONObject(httpGet(searchUrl))
                val idsArray = searchJson.optJSONArray("objectIDs")
                    ?: return@runCatching emptyList()

                val ids = (0 until minOf(limit, idsArray.length())).map { idsArray.getInt(it) }
                ids.map { id ->
                    async {
                        runCatching {
                            val obj = JSONObject(
                                httpGet(
                                    "https://collectionapi.metmuseum.org/public/collection/v1/objects/$id",
                                ),
                            )
                            ArtifactFact(
                                id = id,
                                title = obj.optString("title", "Unknown artifact"),
                                date = obj.optString("objectDate", ""),
                                medium = obj.optString("medium", ""),
                                imageUrl = if (obj.isNull("primaryImageSmall")) {
                                    null
                                } else {
                                    obj.optString("primaryImageSmall")
                                        .trim()
                                        .takeIf { it.startsWith("http") }
                                },
                            )
                        }.getOrNull()
                    }
                }.awaitAll().filterNotNull()
            }.getOrDefault(emptyList())
        }

    private fun serializeArtifacts(artifacts: List<ArtifactFact>): String {
        val array = JSONArray()
        artifacts.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("date", item.date)
                    put("medium", item.medium)
                    put("imageUrl", item.imageUrl ?: JSONObject.NULL)
                },
            )
        }
        return array.toString()
    }

    private fun deserializeArtifacts(json: String): List<ArtifactFact> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            ArtifactFact(
                id = obj.optInt("id"),
                title = obj.optString("title", "Unknown artifact"),
                date = obj.optString("date", ""),
                medium = obj.optString("medium", ""),
                imageUrl = if (obj.isNull("imageUrl")) {
                    null
                } else {
                    obj.optString("imageUrl").takeIf { it.startsWith("http") }
                },
            )
        }
    }.getOrDefault(emptyList())

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty(
                "User-Agent",
                "Citigen-Android/1.0 (offline research directory; contact: app owner)",
            )
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        return try {
            if (connection.responseCode !in 200..299) {
                error("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
