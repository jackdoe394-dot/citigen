package com.citigen.reader.data.opds

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class RemoteAddonsManifest(val version: Int = 1, val workers: List<RemoteWorkerEntry> = emptyList())

@Serializable
private data class RemoteWorkerEntry(
    val id: String,
    val name: String,
    val url: String,
    val searchTemplate: String? = null,
    val description: String = "Remote OPDS 2.0 book worker.",
    val enabled: Boolean = true,
)

object RemoteAddonSync {
    const val ADDONS_URL = "https://gist.githubusercontent.com/jackdoe394-dot/9d5b244147dd87c046b3bca7b85144ad/raw/addons.json"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun sync(httpClient: CatalogHttpClient, store: CatalogStore, url: String = ADDONS_URL): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val res = httpClient.get(url, accept = "application/json, text/plain, */*") as? CatalogFetchResult.Success
                    ?: return@withContext false
                val manifest = json.decodeFromString<RemoteAddonsManifest>(res.bodyText())
                val list = manifest.workers.filter { it.enabled && it.id.isNotBlank() && it.url.isNotBlank() }.map { w ->
                    CatalogSourceConfig(
                        id = w.id.trim(),
                        name = w.name.trim().ifBlank { w.id.trim() },
                        rootUrl = w.url.trim(),
                        kind = CatalogKind.OPDS_20,
                        description = w.description.trim(),
                        searchUrlTemplate = w.searchTemplate?.trim()?.takeIf { it.isNotBlank() },
                    )
                }
                store.setRemoteCatalogs(list)
                true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                false
            }
        }
}
