package com.citigen.reader.news

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI
import java.util.Locale

private val DROP_Q = setOf(
    "utm_source","utm_medium","utm_campaign","utm_term","utm_content","utm_id",
    "fbclid","gclid","gbraid","wbraid","mc_cid","mc_eid","smid","smtyp","taid","guccounter",
)

fun cleanArticleUrl(raw: String): String = runCatching {
    val u = URI(raw.trim()); val q = u.rawQuery ?: return raw.trim()
    val kept = q.split("&").filter { it.isNotBlank() && it.substringBefore('=').lowercase(Locale.ROOT) !in DROP_Q }
    URI(u.scheme, u.rawAuthority, u.rawPath, kept.joinToString("&").ifBlank { null }, null).toASCIIString()
}.getOrDefault(raw.trim())

fun openNewsArchive(ctx: Context, rawUrl: String) {
    val clean = cleanArticleUrl(rawUrl)
    if (clean.isBlank()) return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://archive.ph/newest/$clean"))) }
}

@Composable
fun NewsJsOffWebView(url: String, modifier: Modifier = Modifier) {
    val target = cleanArticleUrl(url)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                CookieManager.getInstance().apply { removeAllCookies(null); setAcceptThirdPartyCookies(this@apply, false) }
                settings.apply {
                    javaScriptEnabled = false; domStorageEnabled = false; loadsImagesAutomatically = true
                    useWideViewPort = true; loadWithOverviewMode = true; builtInZoomControls = true
                    displayZoomControls = false; cacheMode = WebSettings.LOAD_NO_CACHE
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?) = false
                }
                tag = target; loadUrl(target)
            }
        },
        update = { wv -> if (wv.tag != target) { wv.tag = target; wv.loadUrl(target) } },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}

@Composable
fun NewsFallbackBanner(articleUrl: String, onOpenJsOff: () -> Unit, onOpenBrowser: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            text = "Reader extraction was incomplete (feed summary).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (articleUrl.isNotBlank()) {
                TextButton(onClick = onOpenJsOff) { Text("JS-Off Web") }
                TextButton(onClick = { openNewsArchive(ctx, articleUrl) }) { Text("Archive") }
            }
            TextButton(onClick = onOpenBrowser) { Text("Browser") }
        }
    }
}
