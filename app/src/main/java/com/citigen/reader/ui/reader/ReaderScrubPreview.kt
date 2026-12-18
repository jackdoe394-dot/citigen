package com.citigen.reader.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.model.Book
import com.citigen.reader.reader.PageThumbnails
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernTokens

@Composable
fun ReaderScrubPreviewCard(
    book: Book,
    pageIndex: Int,
    totalPages: Int,
    accent: Color = ModernTokens.AccentEmerald,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, book.id, pageIndex) {
        value = PageThumbnails.page(book, pageIndex)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ModernTokens.CardSurface,
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.75f)),
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 132.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1F242D)),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Page ${pageIndex + 1} preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = accent,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Page ${pageIndex + 1} / $totalPages",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = ModernTokens.TextPrimary,
            )
        }
    }
}
