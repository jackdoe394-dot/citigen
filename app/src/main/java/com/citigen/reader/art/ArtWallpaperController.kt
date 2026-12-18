package com.citigen.reader.art

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Applies artwork to CITIGEN's own screens only. The device wallpaper is never
 * changed: there are no WallpaperManager calls in this class.
 */
class ArtWallpaperController(
    private val context: Context,
    val store: ArtWallpaperStore = ArtWallpaperStore(context),
    val imageCache: ArtImageCache = ArtImageCache(context),
) {
    suspend fun applyNextArtworkNow(): Result<ArtPiece> =
        withContext(Dispatchers.IO) {
            try {
                val art = store.skipToNextArtwork()
                    ?: return@withContext Result.failure(IllegalStateException("No artworks available"))
                applyArtworkPiece(art, advanceIndex = true)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun applyPreviousArtworkNow(): Result<ArtPiece> =
        withContext(Dispatchers.IO) {
            try {
                val art = store.goToPreviousArtwork()
                    ?: return@withContext Result.failure(IllegalStateException("No artworks available"))
                applyArtworkPiece(art, advanceIndex = true)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /** Applies a specific artwork without changing the daily rotation index. */
    suspend fun applyArtworkNow(piece: ArtPiece): Result<ArtPiece> =
        withContext(Dispatchers.IO) {
            try {
                applyArtworkPiece(piece, advanceIndex = false)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun toggleFavoriteAndCache(piece: ArtPiece): Boolean {
        val saved = store.toggleFavorite(piece)
        if (saved && !imageCache.exists(piece.id)) {
            imageCache.getOrDownload(piece.id, piece.imageUrl)
        }
        return saved
    }

    private suspend fun applyArtworkPiece(
        piece: ArtPiece,
        advanceIndex: Boolean,
    ): Result<ArtPiece> {
        val file = imageCache.getOrDownload(piece.id, piece.imageUrl)
            ?: return Result.failure(IllegalStateException("Failed to load artwork image"))
        if (imageCache.decodeSampledBitmap(piece.id, 256, 256) == null) {
            file.delete()
            return Result.failure(IllegalStateException("Failed to decode artwork bitmap"))
        }

        // Make the chosen artwork the one the Home backdrop and accents read.
        store.setCurrentArtwork(piece)

        val keep = buildSet {
            add(piece.id)
            if (advanceIndex) {
                store.peekNextArtwork()?.id?.let(::add)
                store.peekPreviousArtwork()?.id?.let(::add)
            }
            addAll(store.getFavoriteIds())
        }
        imageCache.pruneExcept(keep)
        if (advanceIndex) enqueueNextArtPrefetch(context, store.wifiOnlyFlow.first())
        return Result.success(piece)
    }
}
