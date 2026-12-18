package com.citigen.reader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.art.ArtImageCache
import com.citigen.reader.art.ArtWallpaperStore
import com.citigen.reader.recordMemoryBreadcrumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads the current Arkivism artwork for Home & Library backgrounds, capped at
 * 1080x1600 (~3.6 MB in RGB_565). Bitmaps are never manually recycled here.
 */
@Composable
fun rememberArtworkBackdropImage(
    store: ArtWallpaperStore,
    cache: ArtImageCache,
    enabled: Boolean,
): ImageBitmap? {
    val artwork by store.currentArtPieceFlow.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val decodeWidth = metrics.widthPixels.coerceIn(1, 1080)
    val decodeHeight = metrics.heightPixels.coerceIn(1, 1600)

    val cachedBitmap = artwork?.id?.takeIf { enabled }?.let { id ->
        cache.cachedBitmap(id, decodeWidth, decodeHeight)
    }
    val bitmap by produceState<android.graphics.Bitmap?>(
        initialValue = cachedBitmap,
        key1 = enabled,
        key2 = "${artwork?.id}@${decodeWidth}x$decodeHeight",
    ) {
        val piece = artwork
        if (!enabled || piece == null) {
            value = null
            return@produceState
        }
        cache.cachedBitmap(piece.id, decodeWidth, decodeHeight)?.let {
            value = it
            return@produceState
        }
        if (!cache.exists(piece.id)) {
            cache.getOrDownload(piece.id, piece.imageUrl)
        }
        recordMemoryBreadcrumb(context, "ArtworkBackdrop.decode ${piece.id}")
        value = cache.decodeSampledBitmap(piece.id, decodeWidth, decodeHeight)
    }
    return bitmap?.asImageBitmap()
}

/** Puts the selected Arkivism artwork behind Home or Library with an off-main-thread adaptive scrim. */
@Composable
fun ArtworkBackdrop(
    store: ArtWallpaperStore,
    cache: ArtImageCache,
    enabled: Boolean,
    scrimColor: Color,
    content: @Composable () -> Unit,
) {
    val artwork by store.currentArtPieceFlow.collectAsStateWithLifecycle(initialValue = null)
    val image = rememberArtworkBackdropImage(store, cache, enabled)
    val adaptiveAlpha = remember(artwork?.id, image) {
        artwork?.id?.let { cache.cachedScrimAlpha(it) }
    }
    val finalScrim = adaptiveAlpha?.let { scrimColor.copy(alpha = it) } ?: scrimColor

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(finalScrim),
            )
        }
        content()
    }
}

/** Translucent scrim that keeps shelf text readable while showing the artwork. */
@Composable
fun shelfArtworkScrim(): Color = MaterialTheme.colorScheme.background.copy(alpha = 0.42f)
