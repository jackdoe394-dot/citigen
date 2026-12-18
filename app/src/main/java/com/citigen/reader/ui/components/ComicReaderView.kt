package com.citigen.reader.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorMatrixColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import coil.compose.AsyncImage
import com.citigen.reader.data.repository.ReaderTheme

@Composable
fun ComicReaderView(
    imagePaths: List<String>,
    currentPage: Int,
    onPageChanged: (Int) -> Unit,
    theme: ReaderTheme = ReaderTheme.SYSTEM,
    modifier: Modifier = Modifier,
) {
    val night = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val resolved = when (theme) {
        ReaderTheme.SYSTEM -> if (night) ReaderTheme.DARK else ReaderTheme.LIGHT
        else -> theme
    }
    val colorFilter: ColorFilter? = when (resolved) {
        ReaderTheme.DARK, ReaderTheme.BLACK -> ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )))
        ReaderTheme.SEPIA -> ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
        else -> null
    }
    val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, (imagePaths.size - 1).coerceAtLeast(0))) {
        imagePaths.size.coerceAtLeast(1)
    }
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != currentPage) onPageChanged(pagerState.currentPage)
    }
    HorizontalPager(state = pagerState, modifier = modifier.fillMaxSize()) { page ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = imagePaths.getOrElse(page) { "" },
                contentDescription = "Page ${page + 1}",
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
