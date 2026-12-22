package com.citigen.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.art.ArtAccentStyle
import com.citigen.reader.art.ArtImageCache
import com.citigen.reader.art.ArtPiece
import com.citigen.reader.art.ArtWallpaperStore
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.theme.artworkAccentScheme
import com.citigen.reader.ui.theme.rememberArtworkAccentConfig
import com.citigen.reader.viewmodel.ArtWallpaperViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ArtWallpaperSection(viewModel: ArtWallpaperViewModel) {
    val artwork by viewModel.currentArtwork.collectAsStateWithLifecycle()
    val artworks by viewModel.artworks.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoadingCollection.collectAsStateWithLifecycle()
    val dailyEnabled by viewModel.dailyRotationEnabled.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val accentEnabled by viewModel.accentEnabled.collectAsStateWithLifecycle()
    val backgroundEnabled by viewModel.backgroundEnabled.collectAsStateWithLifecycle()
    val accentStyle by viewModel.accentStyle.collectAsStateWithLifecycle()
    val message by viewModel.messages.collectAsStateWithLifecycle(initialValue = null)

    val accentConfig = rememberArtworkAccentConfig(
        enabled = accentEnabled,
        store = viewModel.store,
        cache = viewModel.imageCache,
    )
    var showDetails by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }

    Text(
        "Rotate up to 20 public-domain Arkivism artworks every 6 hours (silent — no notifications). " +
            "Artwork themes apply to Home and Library only; reading themes stay inside PDF, DjVu, and EPUB readers.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    artwork?.let { piece ->
        ActiveArtworkCard(
            piece = piece,
            imageCache = viewModel.imageCache,
            isFavorite = piece.id in favoriteIds,
            isBusy = isBusy,
            onNext = viewModel::applyNext,
            onPrevious = viewModel::applyPrevious,
            onApplyBackground = { viewModel.applyArtworkAsTheme(piece) },
            onToggleFavorite = { viewModel.toggleFavorite(piece) },
            onDetails = { showDetails = true },
            onGallery = { showGallery = true },
        )
    } ?: Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("No Arkivism artworks loaded yet", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Tap Explore Arkivism above to pick paintings or load 20 public-domain artworks below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Arkivism rotation (${artworks.size}/${ArtWallpaperStore.MAX_ROTATION_COUNT})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Tap any painting to apply it to Home & Library immediately.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = { viewModel.syncArkivism() },
            enabled = !isLoading,
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sync Arkivism", maxLines = 1, softWrap = false)
        }
        OutlinedButton(
            onClick = { viewModel.shuffleRotation() },
            enabled = !isBusy && artworks.size > 1,
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Shuffle")
        }
    }

    if (isLoading || isBusy) {
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    if (artworks.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        val columns = LocalAdaptiveMetrics.current.columnsForMinCardWidth(110f, maxColumns = 5)
            .coerceIn(3, 5)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            artworks.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { piece ->
                        val isActive = piece.id == artwork?.id
                        Surface(
                            onClick = { viewModel.applyArtworkAsTheme(piece) },
                            shape = RoundedCornerShape(10.dp),
                            border = if (isActive) {
                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(0.82f),
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                CachedArtPreview(
                                    piece = piece,
                                    imageCache = viewModel.imageCache,
                                    modifier = Modifier.fillMaxSize(),
                                    decodeWidth = 320,
                                    decodeHeight = 320,
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .background(Color(0x99000000))
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = piece.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(6.dp))
    TextButton(onClick = { viewModel.prefetchNext() }) {
        Text("Cache next artwork")
    }

    message?.let { raw ->
        Spacer(Modifier.height(8.dp))
        val language = LocalAppLanguage.current
        Text(AppStrings.translate(raw, language), style = MaterialTheme.typography.bodySmall)
    }

    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtSettingPill(
            label = "Auto-rotate (6h)",
            checked = dailyEnabled,
            onCheckedChange = viewModel::setDailyRotationEnabled,
        )
        ArtSettingPill(
            label = "Wi-Fi only",
            checked = wifiOnly,
            onCheckedChange = viewModel::setWifiOnly,
        )
        ArtSettingPill(
            label = "Backdrop",
            checked = backgroundEnabled,
            onCheckedChange = viewModel::setBackgroundEnabled,
        )
        ArtSettingPill(
            label = "Accent colors",
            checked = accentEnabled,
            onCheckedChange = viewModel::setAccentEnabled,
        )
    }

    if (accentEnabled) {
        Spacer(Modifier.height(12.dp))
        Text("Accent style", style = MaterialTheme.typography.titleSmall)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ArtAccentStyle.entries.forEach { style ->
                FilterChip(
                    selected = accentStyle == style,
                    onClick = { viewModel.setAccentStyle(style) },
                    label = { Text(style.label) },
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        val colors = MaterialTheme.colorScheme
        val config = accentConfig
        if (config != null) {
            val scheme = remember(config, accentStyle, colors) {
                artworkAccentScheme(colors, config, dark = true)
            }
            Spacer(Modifier.height(8.dp))
            Text("Colours from this artwork", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Row {
                listOf(
                    "Primary" to scheme.primary,
                    "Secondary" to scheme.secondary,
                    "Tertiary" to scheme.tertiary,
                    "Container" to scheme.primaryContainer,
                ).forEach { (label, color) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            color = color,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        ) {}
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    }

    if (showDetails && artwork != null) {
        val piece = artwork!!
        ArtworkDetailsSheet(
            piece = piece,
            imageCache = viewModel.imageCache,
            isBusy = isBusy,
            isFavorite = piece.id in favoriteIds,
            onDismiss = { showDetails = false },
            onApplyBackground = { viewModel.applyArtworkAsTheme(piece) },
            onToggleSave = { viewModel.toggleFavorite(piece) },
            onOpenGallery = {
                showDetails = false
                showGallery = true
            },
            onPrevious = viewModel::applyPrevious,
            onNext = viewModel::applyNext,
        )
    }

    if (showGallery) {
        ArtworkGallerySheet(
            favorites = favorites,
            imageCache = viewModel.imageCache,
            isBusy = isBusy,
            onDismiss = { showGallery = false },
            onApply = { piece ->
                viewModel.applyArtworkAsTheme(piece)
                showGallery = false
            },
            onRemove = viewModel::toggleFavorite,
        )
    }
}

@Composable
private fun ArtSettingPill(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.scale(0.75f),
            )
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ActiveArtworkCard(
    piece: ArtPiece,
    imageCache: ArtImageCache,
    isFavorite: Boolean,
    isBusy: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onApplyBackground: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDetails: () -> Unit,
    onGallery: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            CachedArtPreview(
                piece = piece,
                imageCache = imageCache,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clickable(onClick = onDetails),
                decodeWidth = 900,
                decodeHeight = 675,
            )
            Spacer(Modifier.height(10.dp))
            Text(piece.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            piece.artist?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            piece.cultureOrEra?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall)
            }
            piece.source?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDetails, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    Text("Details", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onToggleFavorite,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isFavorite) "Saved" else "Save", maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = onGallery, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    Text("Gallery", maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPrevious, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Text("Previous")
                }
                OutlinedButton(onClick = onNext, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Text("Next")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onApplyBackground, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) {
                Text("Apply Theme (Home & Library)")
            }
        }
    }
}

@Composable
private fun CachedArtPreview(
    piece: ArtPiece,
    imageCache: ArtImageCache,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    decodeWidth: Int = 900,
    decodeHeight: Int = 675,
) {
    val cached = imageCache.cachedBitmap(piece.id, decodeWidth, decodeHeight)
    val bitmap by produceState<android.graphics.Bitmap?>(
        initialValue = cached,
        key1 = piece.id,
        key2 = "${piece.imageUrl}:${decodeWidth}x$decodeHeight",
    ) {
        value = withContext(Dispatchers.IO) {
            imageCache.cachedBitmap(piece.id, decodeWidth, decodeHeight)?.let { return@withContext it }
            if (!imageCache.exists(piece.id)) {
                imageCache.getOrDownload(piece.id, piece.imageUrl)
            }
            imageCache.decodeSampledBitmap(piece.id, decodeWidth, decodeHeight)
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = piece.title,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = piece.source ?: "Arkivism",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtworkDetailsSheet(
    piece: ArtPiece,
    imageCache: ArtImageCache,
    isBusy: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onApplyBackground: () -> Unit,
    onToggleSave: () -> Unit,
    onOpenGallery: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uriHandler = LocalUriHandler.current
    var dragDelta by remember(piece.id) { mutableStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            CachedArtPreview(
                piece = piece,
                imageCache = imageCache,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 460.dp)
                    .pointerInput(piece.id, isBusy) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragDelta = 0f },
                            onHorizontalDrag = { _, amount -> dragDelta += amount },
                            onDragEnd = {
                                if (!isBusy) {
                                    when {
                                        dragDelta < -90f -> onNext()
                                        dragDelta > 90f -> onPrevious()
                                    }
                                }
                                dragDelta = 0f
                            },
                        )
                    },
                contentScale = ContentScale.Fit,
                decodeWidth = 960,
                decodeHeight = 960,
            )
            Spacer(Modifier.height(14.dp))
            Text(piece.title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            DetailRow("Artist", piece.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist")
            DetailRow("Culture / Era", piece.cultureOrEra?.takeIf { it.isNotBlank() } ?: "Public Domain")
            DetailRow("Source", piece.source?.takeIf { it.isNotBlank() } ?: "Arkivism")

            piece.story?.takeIf { it.isNotBlank() }?.let { story ->
                Spacer(Modifier.height(14.dp))
                Text("About the artwork", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Text(story, style = MaterialTheme.typography.bodyMedium)
            }
            piece.imageCredit?.takeIf { it.isNotBlank() }?.let { credit ->
                Spacer(Modifier.height(12.dp))
                Text("Credit", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Text(credit, style = MaterialTheme.typography.bodySmall)
            }
            piece.sourceUrl?.takeIf { it.isNotBlank() }?.let { sourceUrl ->
                Spacer(Modifier.height(10.dp))
                Text(
                    "View on Arkivism",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        runCatching { uriHandler.openUri(sourceUrl) }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            Button(onClick = onApplyBackground, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) {
                if (isBusy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                else Text("Apply Theme (Home & Library)")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onToggleSave, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isFavorite) "Saved" else "Save", maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = onOpenGallery, modifier = Modifier.weight(1f)) {
                    Text("Gallery", maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPrevious, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Text("Previous")
                }
                Button(onClick = onNext, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Text("Next")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtworkGallerySheet(
    favorites: List<ArtPiece>,
    imageCache: ArtImageCache,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onApply: (ArtPiece) -> Unit,
    onRemove: (ArtPiece) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("Gallery", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                if (favorites.isEmpty()) {
                    "Nothing saved yet. Tap Save on an Arkivism artwork and it will appear here."
                } else {
                    "${favorites.size} saved artwork${if (favorites.size == 1) "" else "s"}. Pick one to apply to Home & Library."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            favorites.forEach { piece ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CachedArtPreview(
                                piece = piece,
                                imageCache = imageCache,
                                modifier = Modifier.size(76.dp),
                                decodeWidth = 320,
                                decodeHeight = 320,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(piece.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                piece.artist?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                                piece.source?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { onRemove(piece) }, enabled = !isBusy) {
                                Text("Remove")
                            }
                            Spacer(Modifier.width(4.dp))
                            Button(onClick = { onApply(piece) }, enabled = !isBusy) {
                                Text("Apply Theme")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("$label: ", style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
    }
}
