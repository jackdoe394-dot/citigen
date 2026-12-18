package com.citigen.reader.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/** One compact action in the left-edge semicircular menu. */
data class ReaderRadialItem(val label: String, val action: () -> Unit)

/**
 * Buttons arranged in a compact arc next to the left edge ball. No gray
 * backdrop: the page stays visible between the individual buttons.
 */
@Composable
fun ReaderRadialMenu(
    items: List<ReaderRadialItem>,
    onItemSelected: () -> Unit,
    contentColor: Color = Color.White,
    buttonColor: Color = Color(0xD9000000),
    borderColor: Color = Color(0x88FFFFFF),
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val centerY = maxHeight / 2
        // Keep the buttons close to the edge ball instead of spreading them
        // across most of the screen. The radius is capped so dense menus still
        // have room for every button.
        val arcRadius = minOf(185.dp, maxWidth * 0.72f)
        val buttonSize = 34.dp

        items.forEachIndexed { index, item ->
            val spread = (items.size - 1).coerceAtLeast(1)
            // A wide spread gives even a twelve-item menu enough separation
            // while staying inside the compact arc.
            val angle = -80f + (160f * index / spread)
            val radians = Math.toRadians(angle.toDouble())
            val x = (arcRadius.value * cos(radians).toFloat()).dp - buttonSize / 2
            val y = centerY + (arcRadius.value * sin(radians).toFloat()).dp - buttonSize / 2
            Button(
                onClick = {
                    item.action()
                    onItemSelected()
                },
                modifier = Modifier
                    .offset(x = x, y = y)
                    .size(buttonSize)
                    .border(1.5.dp, borderColor, CircleShape),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonColor,
                    contentColor = contentColor,
                ),
                contentPadding = PaddingValues(0.dp),
                elevation = null,
            ) {
                // Longer labels such as Translate still fit the compact arc by
                // using a smaller font and allowing two short lines.
                val longLabel = item.label.length > 4
                Text(
                    text = item.label,
                    fontSize = if (longLabel) 7.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (longLabel) 2 else 1,
                    softWrap = longLabel,
                )
            }
        }
    }
}

/** Small translucent edge handle, matching the EPUB reader's edge balls. */
@Composable
fun ReaderEdgeBall(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ai: Boolean = false,
    contentColor: Color = Color(0xAAFFFFFF),
    ballColor: Color? = null,
    borderColor: Color = Color(0x55FFFFFF),
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .size(45.dp)
            .border(1.5.dp, borderColor, CircleShape),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = ballColor ?: if (ai) Color(0x33111318) else Color(0x55000000),
            contentColor = contentColor,
        ),
        contentPadding = PaddingValues(0.dp),
        elevation = null,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
