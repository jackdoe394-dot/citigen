@file:OptIn(ExperimentalPageCurlApi::class)

package com.citigen.reader.ui.components

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.reader.DjvuBitmapRenderer
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.viewmodel.ReaderViewModel
import eu.wewox.pagecurl.ExperimentalPageCurlApi
import eu.wewox.pagecurl.config.rememberPageCurlConfig
import eu.wewox.pagecurl.page.PageCurl
import eu.wewox.pagecurl.page.PageCurlState
import eu.wewox.pagecurl.page.rememberPageCurlState
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * PageCurl recomposes its page content on every animation frame, so heavy
 * AndroidViews cannot be hosted directly. PDF and DjVu pages are rendered
 * once into bitmaps sized for the current viewport and drawn with a cheap
 * Compose Image instead.
 */
object PageCurlBitmapCache {
    private const val MAX_ENTRIES = 3
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Bitmap>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            if (size <= MAX_ENTRIES || eldest == null) return false
            if (!eldest.value.isRecycled) eldest.value.recycle()
            return true
        }
    }
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "citigen-pagecurl").apply { isDaemon = true }
    }

    fun get(key: String): Bitmap? = synchronized(lock) { cache[key] }

    fun ensure(key: String, loader: () -> Bitmap?) {
        if (synchronized(lock) { cache.containsKey(key) }) return
        if (!inFlight.add(key)) return
        executor.execute {
            try {
                val bitmap = loader()
                if (bitmap != null) synchronized(lock) { cache[key] = bitmap }
            } catch (t: Throwable) {
                Log.e("PageCurlBitmapCache", "Failed to render page", t)
            } finally {
                inFlight.remove(key)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            cache.clear()
        }
        inFlight.clear()
    }
}

/** Keeps the curl state and the reader view model in sync without feedback loops. */
@Composable
private fun CurlPageSync(
    state: PageCurlState,
    externalValue: Int,
    onCurlChange: (Int) -> Unit,
) {
    var lastExternal by remember { mutableStateOf(externalValue) }
    LaunchedEffect(externalValue) {
        if (externalValue != lastExternal) {
            lastExternal = externalValue
            if (state.current != externalValue) state.snapTo(externalValue)
        }
    }
    LaunchedEffect(state.current) {
        val current = state.current
        if (current != lastExternal) {
            lastExternal = current
            onCurlChange(current)
        }
    }
}

private fun curlPalette(theme: ReaderTheme): ReaderTheme =
    if (theme == ReaderTheme.SYSTEM) ReaderTheme.LIGHT else theme

private fun curlBackground(theme: ReaderTheme): Color = Color(curlPalette(theme).pageBackground)

private fun curlForeground(theme: ReaderTheme): Color = Color(curlPalette(theme).pageForeground)

private fun curlColorFilter(theme: ReaderTheme): ColorFilter? = when (curlPalette(theme)) {
    ReaderTheme.DARK, ReaderTheme.BLACK -> ColorFilter.colorMatrix(
        ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ))
    )
    ReaderTheme.SEPIA -> ColorFilter.colorMatrix(
        ColorMatrix(floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ))
    )
    else -> null
}

/**
 * Keep the back of a turning page translucent so the text underneath stays
 * readable instead of being covered by an almost solid white overlay.
 */
@Composable
private fun rememberReaderCurlConfig(background: Color) = rememberPageCurlConfig(
    backPageColor = background,
    backPageContentAlpha = 0.7f,
    shadowAlpha = 0.16f,
    dragForwardEnabled = true,
    dragBackwardEnabled = true,
    tapForwardEnabled = true,
    tapBackwardEnabled = true,
)

private fun curlRenderDimension(pixels: Int, min: Int, max: Int): Int =
    (pixels * CURL_RENDER_SCALE).toInt().coerceIn(min, max).coerceAtLeast(1)

@Composable
private fun CurlBitmapPage(bitmap: Bitmap?, theme: ReaderTheme, label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(curlBackground(theme)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                colorFilter = curlColorFilter(theme),
            )
        }
    }
}

/** Translucent page counter that works on top of every curl implementation. */
@Composable
private fun BoxScope.CurlPageNumber(page: Int, total: Int) {
    Text(
        text = "Page ${(page + 1).coerceAtLeast(1)} / ${total.coerceAtLeast(1)}",
        color = Color.White,
        fontSize = 11.sp,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 8.dp)
            .background(Color(0x99000000))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Page-curl reader for PDF documents. */
@Composable
fun PageCurlPdfReader(
    document: ReaderDocument.Pdf,
    currentPage: Int,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val renderWidth = curlRenderDimension(constraints.maxWidth, 480, CURL_MAX_WIDTH)
        val renderHeight = curlRenderDimension(constraints.maxHeight, 640, CURL_MAX_HEIGHT)
        val curlState = rememberPageCurlState(initialCurrent = currentPage)
        val path = document.filePath
        val config = rememberReaderCurlConfig(curlBackground(theme))
        val haptic = LocalHapticFeedback.current

        LaunchedEffect(path) {
            PageCurlBitmapCache.clear()
        }
        CurlPageSync(curlState, currentPage) { page ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.setPage(page)
        }

        LaunchedEffect(path, curlState.current, renderWidth, renderHeight) {
            val center = curlState.current
            for (page in (center - 1)..(center + 1)) {
                if (page !in 0 until document.pageCount) continue
                val key = "pdf|$path|$page|$renderWidth|$renderHeight"
                PageCurlBitmapCache.ensure(key) {
                    PdfKiteRuntime.renderBitmap(path, page, renderWidth, renderHeight)
                }
            }
        }

        PageCurl(
            count = document.pageCount,
            state = curlState,
            config = config,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val key = "pdf|$path|$page|$renderWidth|$renderHeight"
            CurlBitmapPage(PageCurlBitmapCache.get(key), theme, "Page ${page + 1}")
        }
        CurlPageNumber(curlState.current, document.pageCount)
    }
}

/** Page-curl reader for DjVu documents. */
@Composable
fun PageCurlDjvuReader(
    document: ReaderDocument.Djvu,
    currentPage: Int,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val renderWidth = curlRenderDimension(constraints.maxWidth, 480, CURL_MAX_WIDTH)
        val renderHeight = curlRenderDimension(constraints.maxHeight, 640, CURL_MAX_HEIGHT)
        val maxDimension = maxOf(renderWidth, renderHeight)
        val curlState = rememberPageCurlState(initialCurrent = currentPage)
        val path = document.filePath
        val config = rememberReaderCurlConfig(curlBackground(theme))
        val haptic = LocalHapticFeedback.current

        LaunchedEffect(path) {
            PageCurlBitmapCache.clear()
            DjvuBitmapRenderer.invalidate()
        }
        CurlPageSync(curlState, currentPage) { page ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.setPage(page)
        }

        LaunchedEffect(path, curlState.current, maxDimension) {
            val center = curlState.current
            for (page in (center - 1)..(center + 1)) {
                if (page !in 0 until document.pageCount) continue
                val key = "djvu|$path|$page|$maxDimension"
                PageCurlBitmapCache.ensure(key) {
                    DjvuBitmapRenderer.render(File(path), page, maxDimension)
                }
            }
        }

        PageCurl(
            count = document.pageCount,
            state = curlState,
            config = config,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val key = "djvu|$path|$page|$maxDimension"
            CurlBitmapPage(PageCurlBitmapCache.get(key), theme, "Page ${page + 1}")
        }
        CurlPageNumber(curlState.current, document.pageCount)
    }
}

private data class EpubCurlPage(val chapter: Int, val text: String, val style: TextStyle)

/**
 * Small LRU of paginated EPUB text. Rebuilding pages is the expensive part of
 * curl zoom, so a cached level is returned instantly instead of being measured
 * again. Entries hold only text chunks and the style they were built with.
 */
private object EpubCurlPagesCache {
    private data class Key(
        val dir: String,
        val spineHash: Int,
        val width: Int,
        val height: Int,
        val scaleStep: Int,
    )

    private val cache = object : LinkedHashMap<Key, List<EpubCurlPage>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, List<EpubCurlPage>>?): Boolean =
            size > 8
    }

    fun get(dir: String, spineHash: Int, width: Int, height: Int, scaleStep: Int): List<EpubCurlPage>? =
        synchronized(this) { cache[Key(dir, spineHash, width, height, scaleStep)] }

    fun put(
        dir: String,
        spineHash: Int,
        width: Int,
        height: Int,
        scaleStep: Int,
        pages: List<EpubCurlPage>,
    ) {
        synchronized(this) { cache[Key(dir, spineHash, width, height, scaleStep)] = pages }
    }
}

/** Page-curl reader for EPUB spine documents. */
@Composable
fun PageCurlEpubReader(
    extractedDir: String,
    spine: List<String>,
    currentChapter: Int,
    theme: ReaderTheme,
    textScale: Float = 1f,
    onChapterChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        // maxWidth/maxHeight are in dp here, so text scales with the actual
        // reader pane and stays readable in both portrait and landscape.
        val widthScale = maxWidth.value / 360f
        val heightScale = maxHeight.value / 640f
        val viewportScale = minOf(widthScale, heightScale).coerceIn(0.85f, 1.6f)

        // Zoom snaps to tenths. This coalesces rapid −/+ taps and pinch frames
        // into one pagination pass, and lets us cache each level so returning
        // to a previous zoom is instant instead of a full re-measure.
        val requestedStep = (textScale * 10f).toInt().coerceIn(5, 25)
        val buildScale = remember { mutableStateOf(requestedStep / 10f) }
        LaunchedEffect(requestedStep) {
            if (requestedStep != (buildScale.value * 10f).toInt()) {
                delay(140)
                buildScale.value = requestedStep / 10f
            }
        }

        val effectiveScale = viewportScale * buildScale.value
        val fontSize = (18f * effectiveScale).sp
        val lineHeight = (28f * effectiveScale).sp

        val density = LocalDensity.current
        val contentWidthPx = with(density) {
            (maxWidth - 40.dp).toPx()
        }.toInt().coerceAtLeast(1)
        val contentHeightPx = with(density) {
            (maxHeight - 40.dp).toPx()
        }.coerceAtLeast(1f)

        // Compose Text performs its own line breaking and font-padding math.
        // Measuring with the exact same TextStyle and width is what keeps each
        // curl page full instead of leaving half the viewport empty.
        val typography = MaterialTheme.typography
        val textStyle = remember(typography, fontSize, lineHeight) {
            typography.bodyLarge.copy(
                fontSize = fontSize,
                lineHeight = lineHeight,
                textAlign = TextAlign.Justify,
            )
        }
        val contentConstraints = remember(contentWidthPx) {
            Constraints(maxWidth = contentWidthPx)
        }
        val textMeasurer = rememberTextMeasurer()

        val pageState = remember { mutableStateOf<List<EpubCurlPage>>(emptyList()) }
        var isPreparing by remember { mutableStateOf(true) }
        val buildMutex = remember { Mutex() }
        val spineKey = remember(spine) { spine.joinToString("|").hashCode() }
        val scaleStep = (buildScale.value * 10f).toInt()

        // Cached levels appear instantly; new levels are measured off the UI
        // thread while the previous pages stay visible (no blocking flash).
        LaunchedEffect(
            extractedDir,
            spineKey,
            scaleStep,
            textMeasurer,
            textStyle,
            contentConstraints,
            contentHeightPx,
        ) {
            val cached = EpubCurlPagesCache.get(
                extractedDir,
                spineKey,
                contentWidthPx,
                contentHeightPx.toInt(),
                scaleStep,
            )
            if (cached != null) {
                pageState.value = cached
                isPreparing = false
                return@LaunchedEffect
            }
            isPreparing = pageState.value.isEmpty()
            buildMutex.withLock {
                val built = withContext(Dispatchers.Default) {
                    buildEpubCurlPages(
                        extractedDir = extractedDir,
                        spine = spine,
                        measurer = textMeasurer,
                        textStyle = textStyle,
                        constraints = contentConstraints,
                        maxHeightPx = contentHeightPx,
                    )
                }
                pageState.value = built
                EpubCurlPagesCache.put(
                    extractedDir,
                    spineKey,
                    contentWidthPx,
                    contentHeightPx.toInt(),
                    scaleStep,
                    built,
                )
            }
            isPreparing = false
        }

        if (isPreparing) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Preparing pages…", style = MaterialTheme.typography.bodyMedium)
            }
            return@BoxWithConstraints
        }
        val pages = pageState.value
        if (pages.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No text to display", style = MaterialTheme.typography.bodyMedium)
            }
            return@BoxWithConstraints
        }

        val background = curlBackground(theme)
        val foreground = curlForeground(theme)
        val config = rememberReaderCurlConfig(background)
        val haptic = LocalHapticFeedback.current

        val initial = remember(pages, currentChapter) {
            pages.indexOfFirst { it.chapter == currentChapter }
                .coerceAtLeast(0)
                .coerceAtMost(pages.lastIndex)
        }
        val curlState = rememberPageCurlState(initialCurrent = initial)
        var lastChapter by remember { mutableStateOf(currentChapter) }
        var lastCurlIndex by remember(curlState) { mutableStateOf(curlState.current) }

        // After a rebuild, land on the same chapter instead of a raw index,
        // so zooming never throws the reader to an unrelated part of the book.
        LaunchedEffect(pages) {
            val target = pages.indexOfFirst { it.chapter == lastChapter }
                .takeIf { it >= 0 }
                ?.coerceAtMost(pages.lastIndex)
            if (target != null && curlState.current != target) {
                lastCurlIndex = target
                curlState.snapTo(target)
            }
        }
        LaunchedEffect(currentChapter) {
            if (currentChapter != lastChapter) {
                lastChapter = currentChapter
                val target = pages.indexOfFirst { it.chapter == currentChapter }
                    .coerceAtLeast(0)
                    .coerceAtMost(pages.lastIndex)
                if (curlState.current != target) {
                    lastCurlIndex = target
                    curlState.snapTo(target)
                }
            }
        }
        LaunchedEffect(curlState.current) {
            val index = curlState.current
            if (index != lastCurlIndex) {
                lastCurlIndex = index
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            val chapter = pages.getOrNull(index)?.chapter ?: return@LaunchedEffect
            if (chapter != lastChapter) {
                lastChapter = chapter
                onChapterChange(chapter)
            }
        }

        PageCurl(
            count = pages.size,
            state = curlState,
            config = config,
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            val page = pages.getOrNull(index)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(background)
                    .padding(20.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                if (page != null) {
                    MaterialText(
                        text = page.text,
                        color = foreground,
                        style = page.style,
                    )
                }
            }
        }
        CurlPageNumber(curlState.current, pages.size)
    }
}

private fun buildEpubCurlPages(
    extractedDir: String,
    spine: List<String>,
    measurer: TextMeasurer,
    textStyle: TextStyle,
    constraints: Constraints,
    maxHeightPx: Float,
): List<EpubCurlPage> {
    val result = mutableListOf<EpubCurlPage>()
    val dir = File(extractedDir)
    spine.forEachIndexed { chapter, relativePath ->
        val file = resolveEpubFile(dir, relativePath)
        val text = if (file != null) {
            runCatching { Jsoup.parse(file, "UTF-8").body().text().trim() }.getOrDefault("")
        } else {
            ""
        }
        if (text.isBlank()) {
            result += EpubCurlPage(chapter, "No text in this chapter", textStyle)
            return@forEachIndexed
        }

        // Measure each chapter exactly once. The previous implementation
        // re-measured the whole remaining text for every single page (O(n²)),
        // which could take over a minute on a long book. One layout gives us
        // every line boundary, so grouping lines into pages is fast (O(n)).
        val layout = runCatching {
            measurer.measure(text = text, style = textStyle, constraints = constraints)
        }.getOrNull()
        if (layout == null || layout.lineCount == 0) {
            result += EpubCurlPage(chapter, text, textStyle)
            return@forEachIndexed
        }

        val lineCount = layout.lineCount
        var firstLine = 0
        while (firstLine < lineCount) {
            val pageTop = layout.getLineTop(firstLine)
            var lastLine = firstLine
            while (
                lastLine < lineCount &&
                layout.getLineBottom(lastLine) - pageTop <= maxHeightPx
            ) {
                lastLine++
            }
            if (lastLine <= firstLine) lastLine = firstLine + 1

            val charStart = layout.getLineStart(firstLine).coerceAtMost(text.length)
            if (charStart >= text.length) break
            val charEnd = minOf(
                maxOf(layout.getLineEnd(lastLine - 1), charStart + 1),
                text.length,
            )
            val chunk = text.substring(charStart, charEnd)
            if (chunk.isNotBlank()) {
                result += EpubCurlPage(chapter, chunk, textStyle)
            }
            firstLine = lastLine
        }
    }
    return result
}

private fun resolveEpubFile(dir: File, spinePath: String): File? {
    val clean = runCatching { URLDecoder.decode(spinePath, "UTF-8") }
        .getOrDefault(spinePath)
        .substringBefore('#')
        .substringBefore('?')
        .trimStart('/')
    if (clean.isBlank()) return null

    val direct = File(dir, clean)
    if (direct.isFile()) return direct

    val name = clean.substringAfterLast('/')
    if (name.isBlank()) return null
    return runCatching {
        dir.walkTopDown().firstOrNull { it.isFile && it.name == name }
    }.getOrNull()
}

private const val CURL_RENDER_SCALE = 1.0f
private const val CURL_MAX_WIDTH = 960
private const val CURL_MAX_HEIGHT = 1440
