package com.citigen.reader.ui.components

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.citigen.reader.covers.BookCoverFetcher
import com.citigen.reader.data.model.Book
import com.citigen.reader.reader.PageThumbnails
import com.citigen.reader.ui.LocalizedText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Adaptive vertical bookcase view: scales from 4 books/row on phones to
 * 6–7 books/row on tablets, standing on thick emerald-tinted frosted-glass
 * shelves with centered top Title/Author, format badge, and bottom progress pill.
 */
@Composable
fun BookshelfView(
    books: List<Book>,
    onClick: (Book) -> Unit,
    onAi: (Book) -> Unit,
    onDelete: (Book) -> Unit,
    onShare: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val booksPerShelf = when {
            maxWidth >= 900.dp -> 7
            maxWidth >= 640.dp -> 6
            maxWidth >= 480.dp -> 5
            else -> 4
        }
        val isCompact = maxWidth < 480.dp
        val rowSpacing = if (isCompact) 8.dp else 12.dp
        val shelfPadding = if (isCompact) 10.dp else 16.dp
        val shelves = remember(books, booksPerShelf) { books.chunked(booksPerShelf) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .padding(horizontal = shelfPadding, vertical = 10.dp),
        ) {
            item {
                Text(
                    text = "${books.size} books on your shelf",
                    color = Color(0xFFD1D5DB),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
                )
            }
            itemsIndexed(
                items = shelves,
                key = { index, shelf -> "${index}_${shelf.firstOrNull()?.id.orEmpty()}" },
            ) { _, shelf ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(rowSpacing),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    shelf.forEach { book ->
                        Box(modifier = Modifier.weight(1f)) {
                            BookFrontCover(
                                book = book,
                                isCompact = isCompact,
                                onClick = onClick,
                                onAi = onAi,
                                onDelete = onDelete,
                                onShare = onShare,
                            )
                        }
                    }
                    repeat(booksPerShelf - shelf.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                GlassShelfPlank(isCompact = isCompact)
                Spacer(Modifier.height(if (isCompact) 16.dp else 22.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookFrontCover(
    book: Book,
    isCompact: Boolean,
    onClick: (Book) -> Unit,
    onAi: (Book) -> Unit,
    onDelete: (Book) -> Unit,
    onShare: (Book) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val seed = (book.id.hashCode() xor book.title.hashCode()) and Int.MAX_VALUE
    val base = SPINE_COLORS[seed % SPINE_COLORS.size]
    val dark = base.darken(0.38f)
    val cacheKey = "${book.id}|${book.coverPath.orEmpty()}"
    val cached = remember(cacheKey) { ShelfCoverMemoryCache.get(cacheKey) }
    val bitmap by produceState<Bitmap?>(initialValue = cached, cacheKey) {
        if (value != null) return@produceState
        val decoded = withContext(Dispatchers.IO) {
            book.coverPath?.let { BookCoverFetcher.decodeCoverFile(File(it)) }
                ?: PageThumbnails.cover(book).takeIf { book.hasEmbeddedCover() }
        }
        if (decoded != null) {
            ShelfCoverMemoryCache.put(cacheKey, decoded)
            value = decoded
        }
    }

    val shape = RoundedCornerShape(
        topStart = 4.dp,
        topEnd = 6.dp,
        bottomStart = 2.dp,
        bottomEnd = 2.dp,
    )
    val cleanTitle = book.title.takeIf { it.isNotBlank() }
        ?: book.displayFileName().substringBeforeLast('.')
    val cleanAuthor = book.author?.takeIf { it.isNotBlank() }.orEmpty()
    val progress = book.progress.coerceIn(0f, 1f)
    val progressPct = (progress * 100).toInt()
    val emerald = Color(0xFF10B981)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.64f)
            .shadow(elevation = 8.dp, shape = shape)
            .clip(shape)
            .combinedClickable(
                onClick = { onClick(book) },
                onLongClick = { showMenu = true },
            ),
    ) {
        // Subtle physical book spine on the left edge
        Box(
            Modifier
                .fillMaxHeight()
                .width(if (isCompact) 4.dp else 5.dp)
                .background(Brush.horizontalGradient(listOf(dark, base))),
        )

        Box(
            Modifier
                .fillMaxSize()
                .padding(start = if (isCompact) 4.dp else 5.dp),
        ) {
            val cover = bitmap
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                // Rich dark-tinted typographic fallback (never a flat grey box)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(base.lighten(0.08f), base.darken(0.45f), Color(0xFF0B0F14)),
                            ),
                        )
                        .padding(6.dp)
                        .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(3.dp)),
                )
            }

            // Top-center overlay: Title + Author
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.86f),
                                Color.Black.copy(alpha = 0.56f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .padding(
                        horizontal = if (isCompact) 4.dp else 6.dp,
                        vertical = if (isCompact) 5.dp else 7.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = cleanTitle,
                    color = Color(0xFFF9FAFB),
                    fontSize = if (isCompact) 9.5.sp else 11.sp,
                    lineHeight = if (isCompact) 11.5.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (cleanAuthor.isNotBlank()) {
                    Spacer(Modifier.height(1.5.dp))
                    Text(
                        text = cleanAuthor,
                        color = Color(0xFFD1D5DB),
                        fontSize = if (isCompact) 7.5.sp else 9.sp,
                        lineHeight = if (isCompact) 9.5.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Bottom overlay: Format badge (bottom-right) + Progress bar & pill (bottom-center)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.68f),
                                Color.Black.copy(alpha = 0.90f),
                            ),
                        ),
                    )
                    .padding(horizontal = 4.dp, vertical = 5.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Format badge aligned bottom-end above the progress bar
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .border(
                                    0.5.dp,
                                    Color.White.copy(alpha = 0.18f),
                                    RoundedCornerShape(4.dp),
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = book.format.displayName.uppercase(),
                                color = Color(0xFFE5E7EB),
                                fontSize = if (isCompact) 6.5.sp else 7.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }

                    Spacer(Modifier.height(3.dp))

                    // Progress track + centered percentage pill
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progress)
                                    .background(emerald),
                            )
                        }
                        val pillLabel = if (progressPct >= 100 && !isCompact) {
                            "100% Completed"
                        } else {
                            "$progressPct%"
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (progressPct > 0) emerald else Color(0xFF1F2937),
                                )
                                .padding(
                                    horizontal = if (isCompact) 5.dp else 7.dp,
                                    vertical = 1.5.dp,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = pillLabel,
                                color = if (progressPct > 0) Color.Black else Color(0xFFD1D5DB),
                                fontSize = if (isCompact) 7.5.sp else 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Box(
                Modifier
                    .matchParentSize()
                    .border(1.dp, Color.White.copy(alpha = 0.14f), shape),
            )
        }
    }

    if (showMenu) {
        BookActionsDialog(
            book = book,
            onDismiss = { showMenu = false },
            onOpen = { onClick(book) },
            onShare = { onShare(book) },
            onAi = { onAi(book) },
            onDelete = { onDelete(book) },
        )
    }
}

/** Thick, visibly translucent emerald-tinted frosted-glass shelf plank. */
@Composable
private fun GlassShelfPlank(isCompact: Boolean) {
    val shelfShape = RoundedCornerShape(
        topStart = 3.dp,
        topEnd = 3.dp,
        bottomStart = 8.dp,
        bottomEnd = 8.dp,
    )
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isCompact) 14.dp else 18.dp)
                .clip(shelfShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.20f),
                            Color(0xFF10B981).copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.05f),
                        ),
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.45f),
                            Color(0xFF10B981).copy(alpha = 0.22f),
                        ),
                    ),
                    shape = shelfShape,
                ),
        ) {
            // Crisp top specular highlight
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(Color.White.copy(alpha = 0.50f)),
            )
            // Subtle bottom glass thickness bevel
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.Black.copy(alpha = 0.22f)),
            )
        }
        // Soft drop shadow cast below the glass shelf
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .height(8.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF10B981).copy(alpha = 0.10f),
                            Color.Black.copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

private val SPINE_COLORS = listOf(
    Color(0xFF7B2D26),
    Color(0xFF2E4A3D),
    Color(0xFF27405E),
    Color(0xFF6B4A1F),
    Color(0xFF4A3159),
    Color(0xFF1F4E56),
    Color(0xFF7A3B2E),
    Color(0xFF3E4A29),
    Color(0xFF55304A),
    Color(0xFF395064),
)

private fun Color.darken(factor: Float): Color = Color(
    red * (1f - factor),
    green * (1f - factor),
    blue * (1f - factor),
    alpha,
)

private fun Color.lighten(factor: Float): Color = Color(
    red + (1f - red) * factor,
    green + (1f - green) * factor,
    blue + (1f - blue) * factor,
    alpha,
)

/**
 * Bounded in-memory cover cache (capped at 24 MB) so scrolling through
 * thousands of books never re-decodes JPEGs or PDF pages from disk.
 */
private object ShelfCoverMemoryCache {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L)
        .toInt()
        .coerceIn(8 * 1024, 24 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) cache.put(key, bitmap)
    }
}
