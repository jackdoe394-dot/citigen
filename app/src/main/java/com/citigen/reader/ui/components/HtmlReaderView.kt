package com.citigen.reader.ui.components

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.citigen.reader.data.repository.ReaderFont
import com.citigen.reader.data.repository.ReaderSettings
import com.citigen.reader.reader.HtmlSupport
import java.io.File

@Composable
fun HtmlReaderView(
    html: String,
    readerSettings: ReaderSettings,
    targetAnchor: String? = null,
    query: String = "",
    textScale: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val webViewState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<android.webkit.WebView?>(null)
    }
    val currentQuery = androidx.compose.runtime.rememberUpdatedState(query)
    val customFontDataUrl = androidx.compose.runtime.remember(readerSettings.customFontPath, readerSettings.fontFamily) {
        if (readerSettings.fontFamily == ReaderFont.CUSTOM && !readerSettings.customFontPath.isNullOrBlank()) {
            runCatching {
                val file = File(readerSettings.customFontPath!!)
                val mime = if (file.extension.equals("otf", true)) "font/otf" else "font/ttf"
                "data:$mime;base64," + android.util.Base64.encodeToString(
                    file.readBytes(),
                    android.util.Base64.NO_WRAP,
                )
            }.getOrNull()
        } else null
    }

    androidx.compose.runtime.LaunchedEffect(targetAnchor) {
        targetAnchor?.let { anchor ->
            webViewState.value?.evaluateJavascript(
                "document.getElementById('$anchor')?.scrollIntoView();",
                null,
            )
        }
    }

    androidx.compose.runtime.LaunchedEffect(query) {
        val webView = webViewState.value ?: return@LaunchedEffect
        if (query.isBlank()) webView.clearMatches() else webView.findAllAsync(query)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                isVerticalScrollBarEnabled = true
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        targetAnchor?.let { anchor ->
                            view.evaluateJavascript("document.getElementById('$anchor')?.scrollIntoView();", null)
                        }
                        val q = currentQuery.value
                        if (q.isBlank()) view.clearMatches() else view.findAllAsync(q)
                    }
                }
            }.also { webViewState.value = it }
        },
        onRelease = { webView -> webView.destroy() },
        update = { webView ->
            val scaleCss = if (textScale != 1f) {
                // Applied after the shared reader stylesheet so only the caller
                // asking for a smaller body (for example the News reader) is
                // affected; book pages keep the user's font size.
                "body { font-size: ${readerSettings.fontSizeSp * textScale}pt !important; }"
            } else {
                ""
            }
            val styled = buildString {
                append("<html><head><meta charset=\"UTF-8\"><style>")
                append(HtmlSupport.stylesheet(readerSettings, customFontDataUrl))
                append(scaleCss)
                append("</style></head><body>")
                append(html)
                append("</body></html>")
            }
            val encoded = android.util.Base64.encodeToString(
                styled.toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP,
            )
            webView.loadData(encoded, "text/html", "base64")
        },
    )
}
