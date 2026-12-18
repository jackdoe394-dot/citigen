package com.citigen.reader.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.compose.ui.window.Dialog
import com.citigen.reader.covers.BookCoverFetcher
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.reader.PageThumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The name shown on shelves is the real file name, not the metadata title. */
fun Book.displayFileName(): String =
    runCatching { File(filePath).name }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: title.ifBlank { "Untitled" }

/** EPUB and comic books carry real cover art; other formats get a generated card. */
fun Book.hasEmbeddedCover(): Boolean = when (format) {
    BookFormat.EPUB, BookFormat.PDF, BookFormat.DJVU,
    BookFormat.CBZ, BookFormat.CBR, BookFormat.CB7, BookFormat.ZIP, BookFormat.RAR -> true
    else -> false
}

/** Modern typographic cover fallback that always displays Title + Author + Format. */
@Composable
fun GeneratedBookCover(book: Book, color: Color, modifier: Modifier = Modifier) {
    val cleanTitle = book.title.takeIf { it.isNotBlank() }
        ?: book.displayFileName().substringBeforeLast('.')
    val cleanAuthor = book.author?.takeIf { it.isNotBlank() } ?: "Unknown author"

    Box(
        modifier
            .background(
                Brush.verticalGradient(
                    listOf(color.lightenShelf(0.08f), Color(0xFF0E1217)),
                ),
            ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = book.format.displayName.uppercase(),
                    color = Color(0xFFE5E7EB),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Text(
                text = cleanTitle,
                color = Color(0xFFF9FAFB),
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
            )
            Text(
                text = cleanAuthor,
                color = Color(0xFFD1D5DB),
                fontSize = 9.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .border(1.dp, Color.White.copy(alpha = 0.14f)),
        )
    }
}

/** Cover image for a shelf item, with the same fallback on every layout. */
@Composable
fun ShelfCover(book: Book, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, book.id, book.coverPath) {
        value = withContext(Dispatchers.IO) {
            book.coverPath?.let { BookCoverFetcher.decodeCoverFile(File(it)) }
                ?: PageThumbnails.cover(book).takeIf { book.hasEmbeddedCover() }
        }
    }
    val seed = (book.id.hashCode() + book.displayFileName().hashCode()) and Int.MAX_VALUE
    val palette = SHELF_COVER_COLORS
    Box(modifier, contentAlignment = Alignment.Center) {
        val cover = bitmap
        if (cover != null) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        } else {
            // PDF, DjVu and text formats use the same generated cover style as
            // EPUB instead of showing a raw first page.
            GeneratedBookCover(book = book, color = palette[seed % palette.size], modifier = Modifier.fillMaxSize())
        }
    }
}

/** Long-press actions shared by the bookcase, grid and list layouts. */
@Composable
fun BookActionsDialog(
    book: Book,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onAi: () -> Unit,
    onDelete: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = book.displayFileName(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildList {
                        book.author?.takeIf { it.isNotBlank() }?.let(::add)
                        add(book.format.displayName)
                        when {
                            book.pageCount > 0 -> add("${book.pageCount} pages")
                            book.chapterCount > 0 -> add("${book.chapterCount} chapters")
                        }
                    }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                BookActionRow("Open", onDismiss, onOpen)
                BookActionRow("Share", onDismiss, onShare)
                BookActionRow("AI assistant", onDismiss, onAi)
                BookActionRow("Delete", onDismiss, onDelete, destructive = true)
            }
        }
    }
}

@Composable
private fun BookActionRow(
    label: String,
    onDismiss: () -> Unit,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    TextButton(onClick = { onDismiss(); onClick() }, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyLarge,
            color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Shares the actual imported document through the system share sheet. */
object BookShareHelper {
    fun share(context: Context, book: Book) {
        val file = File(book.filePath)
        if (!file.exists()) {
            Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "This file is no longer available."), Toast.LENGTH_SHORT).show()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrElse {
            Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "Could not share this file."), Toast.LENGTH_SHORT).show()
            return
        }
        val extension = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            putExtra(Intent.EXTRA_TEXT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share ${file.name}")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}

private val SHELF_COVER_COLORS = listOf(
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

private fun Color.darkenShelf(factor: Float): Color = Color(
    red * (1f - factor),
    green * (1f - factor),
    blue * (1f - factor),
    alpha,
)

private fun Color.lightenShelf(factor: Float): Color = Color(
    red + (1f - red) * factor,
    green + (1f - green) * factor,
    blue + (1f - blue) * factor,
    alpha,
)
