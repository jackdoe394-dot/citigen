package com.citigen.reader.art

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.net.URI
import java.util.UUID

private const val ARKIVISM_HOME_URL = "https://arkivism.com/"
private const val MAX_HTML_BYTES = 2 * 1024 * 1024

/**
 * Builds an Arkivism-only rotation collection of up to [maxResults] (default 20) artworks:
 * 1. Prioritizes locally imported Arkivism artworks (always works offline).
 * 2. Fills remaining slots (up to 20) from Arkivism's public-domain feed.
 * 3. Never queries external museum APIs (MET, Smithsonian, Rijksmuseum, etc.).
 */
suspend fun syncArkivismCollection(
    context: Context,
    maxResults: Int = ArtWallpaperStore.MAX_ROTATION_COUNT,
    resetRotation: Boolean = false,
): Result<List<ArtPiece>> = withContext(Dispatchers.IO) {
    val limit = maxResults.coerceIn(1, ArtWallpaperStore.MAX_ROTATION_COUNT)
    val app = context.applicationContext as? com.citigen.reader.CitigenApp
    val store = app?.artWallpaperStore ?: ArtWallpaperStore(context.applicationContext)
    val cache = app?.artImageCache ?: ArtImageCache(context.applicationContext)

    store.purgeLegacyMuseumArtworks()

    val importedPieces = ArkivismImporter.load(context).map { imported ->
        val piece = ArtPiece(
            id = "arkivism-${imported.id}",
            title = imported.title.ifBlank { "Arkivism Artwork" },
            artist = imported.artist.takeIf { it.isNotBlank() },
            source = "Arkivism",
            imageUrl = imported.imageUrl.ifBlank { "file://${imported.localFilePath}" },
            sourceUrl = imported.sourcePageUrl.ifBlank { ARKIVISM_HOME_URL },
            imageCredit = "Arkivism • Public Domain",
        )
        // Ensure the local Arkivism import is mirrored into ArtImageCache for instant offline rotation.
        val cached = cache.fileFor(piece.id)
        if (!cached.exists() || cached.length() == 0L) {
            val localFile = File(imported.localFilePath)
            if (localFile.isFile && localFile.length() > 0L) {
                cache.getOrDownload(piece.id, android.net.Uri.fromFile(localFile).toString())
            }
        }
        piece
    }

    val existingArkivism = store.getArtworks().filter { it.isArkivismPiece() }
    val remoteResult = if (importedPieces.size < limit) {
        fetchArkivismFeedArtworks(limit = limit)
    } else {
        Result.success(emptyList())
    }
    val remotePieces = remoteResult.getOrDefault(emptyList())

    val merged = buildList {
        addAll(importedPieces)
        addAll(remotePieces)
        addAll(existingArkivism)
    }.distinctBy { it.id }
        .take(limit)

    if (merged.isEmpty()) {
        val failure = remoteResult.exceptionOrNull()
        return@withContext if (failure != null) Result.failure(failure) else Result.success(emptyList())
    }

    store.saveArtworks(merged, resetIndex = resetRotation)
    val keep = merged.map { it.id }.toSet() + store.getFavoriteIds()
    cache.pruneExcept(keep)
    enqueueNextArtPrefetch(context, store.wifiOnlyFlow.first())
    Result.success(merged)
}

/**
 * Fetches public-domain artwork entries from Arkivism (no external museum APIs).
 */
private fun fetchArkivismFeedArtworks(limit: Int): Result<List<ArtPiece>> = runCatching {
    val html = downloadArkivismPage(ARKIVISM_HOME_URL)
        ?: error("Could not reach Arkivism right now.")

    val doc = Jsoup.parse(html, ARKIVISM_HOME_URL)
    val discovered = LinkedHashMap<String, ArtPiece>()

    fun recordArtwork(rawUrl: String, title: String?, pageUrl: String?) {
        if (discovered.size >= limit) return
        val absolute = resolveUrl(rawUrl) ?: return
        if (!isLikelyArtworkImageUrl(absolute)) return
        val id = "arkivism-" + UUID.nameUUIDFromBytes(absolute.toByteArray()).toString()
        if (discovered.containsKey(id)) return

        val cleanTitle = title?.trim()
            ?.takeIf { it.length >= 2 && !it.equals("arkivism", ignoreCase = true) }
            ?: "Arkivism Artwork #${discovered.size + 1}"

        discovered[id] = ArtPiece(
            id = id,
            title = cleanTitle,
            artist = "Public Domain • Arkivism",
            source = "Arkivism",
            imageUrl = absolute,
            sourceUrl = pageUrl?.takeIf { it.startsWith("https://") } ?: ARKIVISM_HOME_URL,
            imageCredit = "Arkivism • Public Domain",
        )
    }

    // 1. Parse <img> tags inside artwork cards/links.
    for (img in doc.select("img")) {
        if (discovered.size >= limit) break
        val candidate = listOf(
            img.attr("data-src"),
            img.attr("data-original"),
            img.attr("src"),
            img.attr("srcset").substringBefore(",").trim().substringBefore(" "),
        ).firstOrNull { it.isNotBlank() } ?: continue

        val parentLink = img.closest("a")?.absUrl("href")
        val caption = img.attr("alt")
            .ifBlank { img.attr("title") }
            .ifBlank { img.closest("figure")?.selectFirst("figcaption")?.text().orEmpty() }
        recordArtwork(candidate, caption, parentLink)
    }

    // 2. Fallback: extract embedded JSON / script image URLs if Arkivism hydrates client-side.
    if (discovered.size < limit) {
        val urlRegex = Regex("""https://[^\s"'<>\\]+\.(?:jpg|jpeg|png|webp)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        for (match in urlRegex.findAll(html)) {
            if (discovered.size >= limit) break
            recordArtwork(match.value.replace("\\/", "/"), null, ARKIVISM_HOME_URL)
        }
    }

    discovered.values.toList()
}.onFailure { error ->
    if (error is CancellationException) throw error
}

private fun downloadArkivismPage(url: String): String? {
    val request = Request.Builder()
        .url(url)
        .header(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14; CITIGEN) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
        )
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .build()

    return ArkivismImporter.httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return null
        val body = response.body ?: return null
        val stream = body.byteStream()
        val buffer = ByteArray(16 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_HTML_BYTES) break
            out.write(buffer, 0, read)
        }
        out.toString(Charsets.UTF_8.name())
    }
}

private fun resolveUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank() || trimmed.startsWith("data:", ignoreCase = true)) return null
    return runCatching {
        URI(ARKIVISM_HOME_URL).resolve(trimmed).toString()
    }.getOrNull()?.takeIf { it.startsWith("https://", ignoreCase = true) }
}

private fun isLikelyArtworkImageUrl(url: String): Boolean {
    val lower = url.lowercase()
    if (lower.endsWith(".svg") || lower.endsWith(".ico") || lower.endsWith(".gif")) return false
    val blockedTokens = listOf("favicon", "logo", "icon", "avatar", "sprite", "badge", "pixel", "spinner")
    if (blockedTokens.any { it in lower }) return false
    return lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".png") || lower.contains(".webp")
}
