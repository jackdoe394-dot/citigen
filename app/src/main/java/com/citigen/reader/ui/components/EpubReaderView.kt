package com.citigen.reader.ui.components

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.citigen.reader.data.repository.ReaderTheme
import java.io.File

/**
 * WebView that turns a short tap near the left/right edge into a chapter turn.
 * GestureDetector suppresses taps after a drag or a long press, so scrolling
 * and text selection stay intact.
 */
private class EpubTapWebView(context: Context) : WebView(context) {
    var onEdgeTap: ((Boolean) -> Unit)? = null

    private val pageTapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val type = hitTestResult.type
                // Let links, images and editable fields keep their own tap.
                // GestureDetector already suppresses taps after drags/long press.
                if (
                    type == WebView.HitTestResult.ANCHOR_TYPE ||
                    type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                    type == WebView.HitTestResult.IMAGE_TYPE ||
                    type == WebView.HitTestResult.IMAGE_ANCHOR_TYPE ||
                    type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                    type == WebView.HitTestResult.EDIT_TEXT_TYPE
                ) return false

                val width = width.takeIf { it > 0 } ?: return false
                val forward = when {
                    e.x < width * EDGE_ZONE -> false
                    e.x > width * (1f - EDGE_ZONE) -> true
                    else -> return false
                }
                onEdgeTap?.invoke(forward)
                return true
            }
        },
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val detected = pageTapDetector.onTouchEvent(event)
        val handled = super.onTouchEvent(event)
        return detected || handled
    }

    private companion object {
        const val EDGE_ZONE = 0.22f
    }
}

@Composable
fun EpubReaderView(
    extractedDir: String,
    relativePath: String,
    query: String = "",
    theme: ReaderTheme = ReaderTheme.SYSTEM,
    zoom: Float = 1f,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentQuery = rememberUpdatedState(query)
    val webViewState = remember { androidx.compose.runtime.mutableStateOf<EpubTapWebView?>(null) }
    val night = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val resolvedTheme = when (theme) {
        ReaderTheme.SYSTEM -> if (night) ReaderTheme.DARK else ReaderTheme.LIGHT
        else -> theme
    }
    val currentTheme = rememberUpdatedState(resolvedTheme)
    val currentZoom = rememberUpdatedState(zoom)
    val currentPrevious = rememberUpdatedState(onPrevious)
    val currentNext = rememberUpdatedState(onNext)
    val haptic = LocalHapticFeedback.current
    val currentHaptic = rememberUpdatedState(haptic)

    androidx.compose.runtime.LaunchedEffect(zoom) {
        webViewState.value?.let { applyEpubZoom(it, zoom) }
    }

    androidx.compose.runtime.LaunchedEffect(query) {
        val webView = webViewState.value ?: return@LaunchedEffect
        if (query.isBlank()) webView.clearMatches() else webView.findAllAsync(query)
    }

    androidx.compose.runtime.LaunchedEffect(resolvedTheme) {
        webViewState.value?.let { applyEpubTheme(it, resolvedTheme) }
    }

    key(extractedDir, relativePath) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                val rootDir = File(extractedDir).canonicalFile
                val assetLoader = WebViewAssetLoader.Builder()
                    .addPathHandler(
                        "/epub/",
                        WebViewAssetLoader.InternalStoragePathHandler(
                            context.applicationContext,
                            rootDir,
                        ),
                    )
                    .build()
                EpubTapWebView(context).apply {
                    // JavaScript stays on only for the local theme injection and
                    // find-in-page. File/content access is disabled, and the book
                    // is served from a synthetic https origin instead of file://.
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    isVerticalScrollBarEnabled = true
                    onEdgeTap = { forward ->
                        currentHaptic.value.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (forward) currentNext.value() else currentPrevious.value()
                    }
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val uri = request.url
                            val isLocalBook = uri.scheme.equals("https", ignoreCase = true) &&
                                uri.host == EPUB_ASSET_DOMAIN &&
                                uri.path?.startsWith("/epub/") == true
                            return !isLocalBook
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            applyEpubTheme(view, currentTheme.value)
                            applyEpubZoom(view, currentZoom.value)
                            val q = currentQuery.value
                            if (q.isBlank()) view.clearMatches() else view.findAllAsync(q)
                        }
                    }
                }.also { webViewState.value = it }
            },
            update = { webView ->
                applyEpubZoom(webView, zoom)
                val target = epubAssetUrl(relativePath)
                if (target != null && safeEpubFile(extractedDir, relativePath)?.isFile == true &&
                    webView.url != target
                ) {
                    webView.loadUrl(target)
                }
            },
            onRelease = { webView ->
                webView.onEdgeTap = null
                webViewState.value = null
                webView.destroy()
            },
        )
    }
}

private const val EPUB_ASSET_DOMAIN = "appassets.androidplatform.net"

private fun epubAssetUrl(relativePath: String): String? {
    val safePath = safeEpubRelativePath(relativePath) ?: return null
    return "https://$EPUB_ASSET_DOMAIN/epub/" + Uri.encode(safePath, "/")
}

private fun safeEpubFile(extractedDir: String, relativePath: String): File? {
    val root = runCatching { File(extractedDir).canonicalFile }.getOrNull() ?: return null
    val safePath = safeEpubRelativePath(relativePath) ?: return null
    val file = runCatching { File(root, safePath).canonicalFile }.getOrNull() ?: return null
    val insideRoot = file == root || file.path.startsWith(root.path + File.separator)
    return file.takeIf { insideRoot }
}

private fun safeEpubRelativePath(relativePath: String): String? = relativePath
    .replace('\\', '/')
    .trim()
    .removePrefix("/")
    .split('/')
    .filter { it.isNotBlank() && it != "." && it != ".." }
    .joinToString("/")
    .takeIf { it.isNotBlank() }

/** Reflows the EPUB at the chosen scale instead of only magnifying pixels. */
private fun applyEpubZoom(webView: WebView, zoom: Float) {
    val percent = (zoom * 100).toInt().coerceIn(100, 300)
    if (webView.settings.textZoom != percent) webView.settings.textZoom = percent
}

private fun applyEpubTheme(webView: WebView, theme: ReaderTheme) {
    val bg = String.format("#%06X", 0xFFFFFF and theme.pageBackground)
    val fg = String.format("#%06X", 0xFFFFFF and theme.pageForeground)
    val js = """
        (function(){
          var id='citigen-theme';
          var s=document.getElementById(id);
          if(!s){s=document.createElement('style');s.id=id;document.head.appendChild(s);}
          s.textContent='html,body{background:$bg !important;color:$fg !important;} *{color:inherit !important;background-color:transparent !important;border-color:rgba(127,127,127,0.3) !important;} a{color:inherit !important;} img,video{opacity:0.9;}';
        })();
    """.trimIndent()
    webView.evaluateJavascript(js, null)
}
