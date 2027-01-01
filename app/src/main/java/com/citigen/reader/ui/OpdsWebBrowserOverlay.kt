package com.citigen.reader.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

internal fun normalizeDirectWebUrl(input: String): String? {
    val t = input.trim()
    if (t.isEmpty() || t.contains(' ')) return null
    val candidate = when {
        t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true) -> t
        t.contains('.') && !t.startsWith(".") && !t.endsWith(".") -> "https://$t"
        else -> return null
    }
    val host = runCatching { Uri.parse(candidate) }.getOrNull()?.host.orEmpty()
    return if (host.contains('.')) candidate else null
}

private class WebBlobDownloadBridge(
    private val onDataUrl: (String, String, String, String) -> Unit,
    private val onError: (String) -> Unit,
) {
    @JavascriptInterface
    fun onBlobData(dataUrl: String?, fileName: String?, mimeType: String?, sourceUrl: String?) {
        if (dataUrl.isNullOrBlank()) { onError("Could not read downloaded file data."); return }
        onDataUrl(dataUrl, fileName.orEmpty(), mimeType.orEmpty(), sourceUrl.orEmpty())
    }

    @JavascriptInterface
    fun onBlobError(message: String?) = onError(message?.ifBlank { null } ?: "Blob download failed.")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OpdsWebBrowserOverlay(
    initialUrl: String,
    onClose: () -> Unit,
    downloadStatus: WebDownloadStatus? = null,
    onDismissDownloadStatus: () -> Unit = {},
    onDownloadHttpUrl: (String, String, String?, String?, String?, String?) -> Unit = { _, _, _, _, _, _ -> },
    onDownloadDataUrl: (String, String?, String?, String) -> Unit = { _, _, _, _ -> },
    onDownloadError: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var isLoading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val fullscreenController = rememberWebViewFullscreenController()

    BackHandler(enabled = !fullscreenController.isFullscreen) {
        if (canGoBack) webViewRef?.goBack() else onClose()
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                IconButton(onClick = { if (canGoBack) webViewRef?.goBack() else onClose() }) { Icon(Icons.Default.ArrowBack, "Back") }
                Text(currentUrl, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                IconButton(onClick = { webViewRef?.reload() }) { Icon(Icons.Default.Refresh, "Reload") }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close browser") }
            }
            if (isLoading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            downloadStatus?.let { st ->
                val bg = when (st) {
                    is WebDownloadStatus.Error -> MaterialTheme.colorScheme.errorContainer
                    is WebDownloadStatus.Success -> MaterialTheme.colorScheme.primaryContainer
                    is WebDownloadStatus.Downloading -> MaterialTheme.colorScheme.secondaryContainer
                }
                Surface(color = bg, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                            val txt = when (st) {
                                is WebDownloadStatus.Downloading -> "Downloading ${st.label}${st.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()}…"
                                is WebDownloadStatus.Success -> st.message
                                is WebDownloadStatus.Error -> st.message
                            }
                            Text(txt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (st !is WebDownloadStatus.Downloading) {
                                IconButton(onClick = onDismissDownloadStatus, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, "Dismiss", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        if (st is WebDownloadStatus.Downloading) {
                            val p = st.progress
                            if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(2.dp))
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                        }
                    }
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val wv = this
                        val cleanUa = configureWebViewForUniversalVideo(wv)
                        settings.apply {
                            builtInZoomControls = true; displayZoomControls = false
                            javaScriptCanOpenWindowsAutomatically = true; setSupportMultipleWindows(true)
                        }
                        addJavascriptInterface(
                            WebBlobDownloadBridge(
                                onDataUrl = { dataUrl, name, mime, src -> onDownloadDataUrl(dataUrl, name, mime, src.ifBlank { currentUrl }) },
                                onError = onDownloadError,
                            ),
                            "CitigenWebDownload",
                        )
                        fun triggerDownload(dlUrl: String, ua: String, cd: String?, mime: String?) {
                            val lower = dlUrl.lowercase()
                            when {
                                lower.startsWith("http://") || lower.startsWith("https://") -> {
                                    CookieManager.getInstance().flush()
                                    val cookies = CookieManager.getInstance().getCookie(dlUrl) ?: CookieManager.getInstance().getCookie(currentUrl)
                                    onDownloadHttpUrl(dlUrl, ua.ifBlank { cleanUa }, cd, mime, cookies, currentUrl)
                                }
                                lower.startsWith("data:") -> {
                                    val guess = WebViewDownloadHelpers.resolveFileName(currentUrl, cd, mime)
                                    onDownloadDataUrl(dlUrl, guess, mime, currentUrl)
                                }
                                lower.startsWith("blob:") -> {
                                    val guess = WebViewDownloadHelpers.resolveFileName(dlUrl, cd, mime)
                                    val js = WebViewDownloadHelpers.buildBlobFetchJs(dlUrl, guess, mime, currentUrl)
                                    wv.post { wv.evaluateJavascript(js, null) }
                                }
                                else -> onDownloadError("Unsupported download link: ${dlUrl.take(40)}")
                            }
                        }
                        setDownloadListener { url, ua, cd, mime, _ -> triggerDownload(url, ua, cd, mime) }
                        webChromeClient = object : FullscreenWebChromeClient(fullscreenController, onProgressChangedCallback = { isLoading = it in 1..99 }) {
                            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                val temp = WebView(ctx).apply {
                                    settings.javaScriptEnabled = true; settings.userAgentString = cleanUa
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                            req?.url?.toString()?.takeIf { it.isNotBlank() }?.let { wv.loadUrl(it) }
                                            v?.post { v.destroy() }; return true
                                        }
                                    }
                                    setDownloadListener { dlUrl, ua, cd, mime, _ -> triggerDownload(dlUrl, ua, cd, mime); post { destroy() } }
                                }
                                transport.webView = temp; resultMsg.sendToTarget(); return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()
                                if (scheme == "http" || scheme == "https" || scheme.isBlank()) { currentUrl = uri.toString(); return false }
                                if (scheme == "intent") {
                                    val fb = runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }.getOrNull()
                                    if (!fb.isNullOrBlank()) { view?.loadUrl(fb); return true }
                                }
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                return true
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false; if (!url.isNullOrBlank()) currentUrl = url
                                canGoBack = view?.canGoBack() == true; CookieManager.getInstance().flush()
                            }
                        }
                        loadUrl(initialUrl)
                        webViewRef = this
                    }
                },
                onRelease = {
                    fullscreenController.exitFullscreen(); CookieManager.getInstance().flush()
                    it.removeJavascriptInterface("CitigenWebDownload"); it.onPause(); it.stopLoading()
                    it.loadUrl("about:blank"); it.destroy(); webViewRef = null
                },
            )
        }
    }
}
