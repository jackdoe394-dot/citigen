package com.citigen.reader.ui.art

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.citigen.reader.art.ArkivismImporter
import com.citigen.reader.art.ImportedArkivismArtwork
import com.citigen.reader.ui.LocalizedText as Text
import kotlinx.coroutines.launch

private val ARKIVISM_QUICK_TAGS = listOf(
    "Impressionism",
    "Oil Paintings",
    "Vintage Japanese Woodblocks",
    "Mythology",
    "Historical Photography",
    "Sketches",
)

private data class DetectedArtworkCandidate(
    val imageUrl: String,
    val title: String,
    val pageUrl: String,
)

/**
 * In-app Arkivism explorer: search, curated filters, and an embedded WebView.
 * Tapping (or long-pressing) an artwork captures its image URL and opens the
 * import confirmation bar, without leaving Citigen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArkivismExplorerSheet(
    onDismiss: () -> Unit,
    onImported: (ImportedArkivismArtwork) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var pageProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var candidate by remember { mutableStateOf<DetectedArtworkCandidate?>(null) }
    var importing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val emerald = Color(0xFF10B981)
    val cardBg = Color(0xFF12151A)

    fun navigateArkivism(query: String) {
        val trimmed = query.trim()
        val url = if (trimmed.isEmpty()) {
            "https://arkivism.com"
        } else {
            "https://arkivism.com/?q=${Uri.encode(trimmed)}"
        }
        webViewRef?.loadUrl(url)
    }

    // A full-screen dialog instead of a ModalBottomSheet: the sheet's vertical
    // drag handler competes with the WebView for every swipe. Material3 1.4.0
    // has no sheetGesturesEnabled switch, so the sheet is removed entirely and
    // the WebView owns all scroll gestures.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            color = Color(0xFF0B0E12),
            contentColor = Color(0xFFF3F4F6),
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        val webView = webViewRef
                        if (webView != null && webView.canGoBack()) webView.goBack() else onDismiss()
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Explore Art on Arkivism",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Tap any artwork in the viewer below to import it",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9CA3AF),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Search public-domain masterpieces…") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { navigateArkivism(searchQuery) },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { navigateArkivism(searchQuery) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = emerald),
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = "Search",
                            tint = Color.Black,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ARKIVISM_QUICK_TAGS.forEach { tag ->
                        val active = searchQuery.equals(tag, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) emerald.copy(alpha = 0.22f) else cardBg)
                                .border(
                                    1.dp,
                                    if (active) emerald else Color.White.copy(alpha = 0.14f),
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable {
                                    searchQuery = tag
                                    navigateArkivism(tag)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = tag,
                                fontSize = 12.sp,
                                color = if (active) emerald else Color(0xFFD1D5DB),
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            if (pageProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { pageProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = emerald,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                ArkivismWebView(
                    onWebViewReady = { webViewRef = it },
                    onProgressChanged = { pageProgress = it },
                    onArtworkTapped = { imageUrl, title, pageUrl ->
                        candidate = DetectedArtworkCandidate(imageUrl, title, pageUrl)
                        statusMessage = null
                    },
                )
            }

            candidate?.let { selected ->
                Surface(
                    color = cardBg,
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color.White.copy(alpha = 0.12f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selected.title.ifBlank { "Selected Arkivism Artwork" },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Public Domain (CC0) • Verified via Arkivism",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF9CA3AF),
                                )
                            }
                            IconButton(onClick = { candidate = null }) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss")
                            }
                        }

                        statusMessage?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFBBF24),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = !importing,
                                onClick = {
                                    importing = true
                                    statusMessage = null
                                    scope.launch {
                                        val result = ArkivismImporter.importFromUrl(
                                            context = context,
                                            imageUrl = selected.imageUrl,
                                            title = selected.title,
                                            sourcePageUrl = selected.pageUrl,
                                        )
                                        importing = false
                                        result.onSuccess { saved ->
                                            candidate = null
                                            onImported(saved)
                                        }.onFailure { error ->
                                            statusMessage = error.message
                                                ?: "Could not download artwork."
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = emerald),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                if (importing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.Black,
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.Download,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (importing) "Importing…" else "Import & Apply Theme",
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(selected.pageUrl)),
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Open source",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ArkivismWebView(
    onWebViewReady: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onArtworkTapped: (imageUrl: String, title: String, pageUrl: String) -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Let the page use its normal mobile responsive layout. A wide
                // viewport made the content wider than the phone and caused
                // horizontal pan/jitter inside the explorer.
                settings.loadWithOverviewMode = false
                settings.useWideViewPort = false
                isNestedScrollingEnabled = true
                overScrollMode = WebView.OVER_SCROLL_NEVER
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"
                setBackgroundColor(android.graphics.Color.parseColor("#0B0E12"))

                // Keep the WebView's vertical scrolling inside the dialog and
                // stop any parent gesture handler from stealing the drag.
                setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN,
                        android.view.MotionEvent.ACTION_MOVE,
                        -> view.parent?.requestDisallowInterceptTouchEvent(true)
                        android.view.MotionEvent.ACTION_UP,
                        android.view.MotionEvent.ACTION_CANCEL,
                        -> view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onImageSelected(src: String?, alt: String?, href: String?) {
                            val cleanSrc = src?.trim().orEmpty()
                            if (!cleanSrc.startsWith("http")) return
                            post {
                                onArtworkTapped(
                                    cleanSrc,
                                    alt?.trim().orEmpty(),
                                    href?.trim().orEmpty(),
                                )
                            }
                        }
                    },
                    "CitigenArkivism",
                )

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        return !(url.startsWith("https://") || url.startsWith("http://"))
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(
                            """
                            (function() {
                              if (window.__citigenHooked) return;
                              window.__citigenHooked = true;
                              var startX = 0, startY = 0, moved = false;
                              document.addEventListener('touchstart', function(e) {
                                if (e.touches && e.touches.length > 0) {
                                  startX = e.touches[0].clientX;
                                  startY = e.touches[0].clientY;
                                  moved = false;
                                }
                              }, { passive: true });
                              document.addEventListener('touchmove', function(e) {
                                if (e.touches && e.touches.length > 0) {
                                  if (Math.abs(e.touches[0].clientX - startX) > 10 ||
                                      Math.abs(e.touches[0].clientY - startY) > 10) {
                                    moved = true;
                                  }
                                }
                              }, { passive: true });
                              function capture(e) {
                                if (moved) return;
                                var target = e.target;
                                var img = target && target.closest ? target.closest('img') : null;
                                if (img && img.src && img.naturalWidth >= 120) {
                                  var title = img.alt || img.getAttribute('aria-label') || document.title || '';
                                  CitigenArkivism.onImageSelected(
                                    img.currentSrc || img.src,
                                    title,
                                    window.location.href
                                  );
                                }
                              }
                              document.addEventListener('click', capture, false);
                              document.addEventListener('contextmenu', capture, false);
                            })();
                            """.trimIndent(),
                            null,
                        )
                    }
                }

                loadUrl("https://arkivism.com")
                onWebViewReady(this)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.removeJavascriptInterface("CitigenArkivism")
            webView.destroy()
        },
    )
}
