package com.citigen.reader.news

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.util.Locale

private const val PREFS_NAME = "citigen_pressreader"
private const val KEY_LIBRARY_URL = "library_login_url"
private const val KEY_LIBRARY_CARD = "library_card"
private const val KEY_LIBRARY_PIN = "library_pin"
private const val PRESSREADER_HOME = "https://www.pressreader.com"

private fun isPressReaderHost(url: String?): Boolean {
    val host = runCatching { Uri.parse(url.orEmpty()).host?.lowercase(Locale.ROOT).orEmpty() }
        .getOrDefault("")
    return host == "pressreader.com" || host.endsWith(".pressreader.com")
}

private fun normalizeHttpUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val candidate = if (
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }
    val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    return if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
        candidate
    } else {
        null
    }
}

private val OPEN_LIBRARY_LOGIN_JS = """
(function() {
  if (window.__citigenPrTimer) clearInterval(window.__citigenPrTimer);
  var host = (location.hostname || '').toLowerCase();
  if (!(host === 'pressreader.com' || host.endsWith('.pressreader.com'))) return;
  var tries = 0;
  var clickedSignIn = false;
  function norm(el) {
    return (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
  }
  function visible(el) {
    return !!(el && (el.offsetParent !== null || el.getClientRects().length > 0));
  }
  function findVisible(selector, matcher) {
    var list = document.querySelectorAll(selector);
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (!visible(el)) continue;
      if (matcher(norm(el))) return el;
    }
    return null;
  }
  function hasCardForm() {
    var inputs = document.querySelectorAll('input');
    for (var i = 0; i < inputs.length; i++) {
      var inp = inputs[i];
      if (!visible(inp)) continue;
      var meta = ((inp.name || '') + ' ' + (inp.placeholder || '') + ' ' + (inp.id || '') + ' ' + (inp.getAttribute('aria-label') || '')).toLowerCase();
      if (/card|barcode|pin|patron/.test(meta)) return true;
    }
    return false;
  }
  window.__citigenPrTimer = setInterval(function() {
    tries++;
    var h = (location.hostname || '').toLowerCase();
    if (!(h === 'pressreader.com' || h.endsWith('.pressreader.com')) || tries > 20) {
      clearInterval(window.__citigenPrTimer);
      window.__citigenPrTimer = null;
      return;
    }
    var libBtn = findVisible('button, a, [role="button"], li, span', function(t) {
      return t === 'libraries & groups' ||
        t === 'library or group' ||
        t === 'libraries and groups' ||
        t === 'library card' ||
        t === 'sign in with library' ||
        t === 'sign in with a library card' ||
        /^(libraries?\s*(&|and|or)\s*groups?)$/.test(t) ||
        /^bibliotec[aăi].*(grup|card)|card de bibliotec/.test(t);
    });
    if (libBtn) {
      libBtn.click();
      clearInterval(window.__citigenPrTimer);
      window.__citigenPrTimer = null;
      return;
    }
    if (hasCardForm()) {
      clearInterval(window.__citigenPrTimer);
      window.__citigenPrTimer = null;
      return;
    }
    if (!clickedSignIn) {
      var signBtn = findVisible('button, a, [role="button"]', function(t) {
        return t === 'sign in' || t === 'log in' || t === 'login' || t === 'conectare' || t === 'autentificare';
      });
      if (signBtn) {
        clickedSignIn = true;
        signBtn.click();
      }
    }
  }, 450);
})();
""".trimIndent()

private fun buildAutofillJs(card: String, pin: String): String {
    val c = JSONObject.quote(card); val pn = JSONObject.quote(pin)
    return "(function(){var c=$c,p=$pn;if(!c&&!p)return;if(window.__cPrF)clearInterval(window.__cPrF);var t=0;" +
        "function sv(e,v){if(!e||!v||e.value===v)return;var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');" +
        "if(d&&d.set)d.set.call(e,v);else e.value=v;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}" +
        "window.__cPrF=setInterval(function(){t++;var ins=document.querySelectorAll('input'),ce=null,pe=null;" +
        "for(var i=0;i<ins.length;i++){var x=ins[i];if(!x.offsetParent&&!x.getClientRects().length)continue;" +
        "var ty=(x.type||'').toLowerCase(),m=((x.name||'')+' '+(x.placeholder||'')+' '+(x.id||'')+' '+(x.getAttribute('aria-label')||'')).toLowerCase();" +
        "if(!pe&&(ty==='password'||/pin|passcode|password|cod/.test(m)))pe=x;" +
        "else if(!ce&&(ty==='text'||ty==='tel'||ty==='number'||ty==='')&&/card|barcode|patron|user|login|num/.test(m))ce=x;}" +
        "if(ce&&c)sv(ce,c);if(pe&&p)sv(pe,p);if(ce||pe||t>20){clearInterval(window.__cPrF);window.__cPrF=null;}},450);})();"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PressReaderWebView(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var savedLibraryUrl by remember {
        mutableStateOf(prefs.getString(KEY_LIBRARY_URL, "").orEmpty())
    }
    var showUrlDialog by remember { mutableStateOf(false) }
    var savedCard by remember { mutableStateOf(prefs.getString(KEY_LIBRARY_CARD, "").orEmpty()) }
    var savedPin by remember { mutableStateOf(prefs.getString(KEY_LIBRARY_PIN, "").orEmpty()) }
    var urlDraft by remember { mutableStateOf("") }
    var cardDraft by remember { mutableStateOf("") }
    var pinDraft by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var pendingAutoOpen by remember { mutableStateOf(savedLibraryUrl.isBlank()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) { webViewRef?.goBack() }

    fun triggerLibraryLogin() {
        val wv = webViewRef ?: return
        val direct = savedLibraryUrl.takeIf { it.isNotBlank() }
        if (direct != null) {
            pendingAutoOpen = false
            wv.loadUrl(direct)
        } else if (isPressReaderHost(wv.url)) {
            pendingAutoOpen = false
            wv.evaluateJavascript(OPEN_LIBRARY_LOGIN_JS, null)
        } else {
            pendingAutoOpen = true
            wv.loadUrl(PRESSREADER_HOME)
        }
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Direct library login URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste your library's card + PIN login URL if it opens PressReader via a portal or SSO link. Leave empty to use PressReader's built-in library picker.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = {
                            urlDraft = it
                            urlError = null
                        },
                        label = { Text("Library login URL") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        isError = urlError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(value = cardDraft, onValueChange = { cardDraft = it }, label = { Text("Library card number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pinDraft, onValueChange = { pinDraft = it }, label = { Text("Library PIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (urlError != null) {
                        Text(
                            text = urlError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (urlDraft.isBlank()) {
                            prefs.edit().remove(KEY_LIBRARY_URL).apply()
                            savedLibraryUrl = ""
                            showUrlDialog = false
                            pendingAutoOpen = true
                            webViewRef?.loadUrl(PRESSREADER_HOME)
                        } else {
                            val normalized = normalizeHttpUrl(urlDraft)
                            if (normalized == null) {
                                urlError = "Enter a valid http:// or https:// URL"
                            } else {
                                val ed = prefs.edit().putString(KEY_LIBRARY_URL, normalized)
                                val c = cardDraft.trim(); val pn = pinDraft.trim()
                                if (c.isNotEmpty()) { ed.putString(KEY_LIBRARY_CARD, c); savedCard = c }
                                if (pn.isNotEmpty()) { ed.putString(KEY_LIBRARY_PIN, pn); savedPin = pn }
                                ed.apply(); savedLibraryUrl = normalized
                                showUrlDialog = false
                                pendingAutoOpen = false
                                webViewRef?.loadUrl(normalized)
                            }
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (savedLibraryUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                prefs.edit().remove(KEY_LIBRARY_URL).remove(KEY_LIBRARY_CARD).remove(KEY_LIBRARY_PIN).apply()
                                savedLibraryUrl = ""; savedCard = ""; savedPin = ""
                                urlDraft = ""; cardDraft = ""; pinDraft = ""
                                showUrlDialog = false
                                pendingAutoOpen = true
                                webViewRef?.loadUrl(PRESSREADER_HOME)
                            },
                        ) { Text("Clear") }
                    }
                    TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") }
                }
            },
        )
    }

    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = { triggerLibraryLogin() },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
            ) {
                Text(
                    text = if (savedLibraryUrl.isBlank()) "Library Card Login" else "Library Login",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    urlDraft = savedLibraryUrl
                    cardDraft = savedCard
                    pinDraft = savedPin
                    urlError = null
                    showUrlDialog = true
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Link,
                    contentDescription = "Set library login URL",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = {
                    pendingAutoOpen = false
                    webViewRef?.loadUrl(PRESSREADER_HOME)
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Home,
                    contentDescription = "PressReader home",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { webViewRef?.reload() },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reload",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (isLoading) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    val wv = this
                    val cleanUa = settings.userAgentString
                        .replace("; wv", "")
                        .replace("Version/4.0 ", "")
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(wv, true)
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadsImagesAutomatically = true
                        javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(true)
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        userAgentString = cleanUa
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            isLoading = newProgress in 1..99
                        }

                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: Message?,
                        ): Boolean {
                            val temp = WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.userAgentString = cleanUa
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        v: WebView?,
                                        req: WebResourceRequest?,
                                    ): Boolean {
                                        req?.url?.toString()?.let { wv.loadUrl(it) }
                                        v?.post { v.destroy() }
                                        return true
                                    }
                                }
                            }
                            (resultMsg?.obj as? WebView.WebViewTransport)?.webView = temp
                            resultMsg?.sendToTarget()
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            req: WebResourceRequest?,
                        ) = false

                        override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: Bitmap?,
                        ) {
                            isLoading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoading = false
                            CookieManager.getInstance().flush()
                            if (pendingAutoOpen && isPressReaderHost(url)) {
                                pendingAutoOpen = false
                                view?.evaluateJavascript(OPEN_LIBRARY_LOGIN_JS, null)
                            }
                            if (savedCard.isNotBlank() || savedPin.isNotBlank()) {
                                view?.evaluateJavascript(buildAutofillJs(savedCard, savedPin), null)
                            }
                        }

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean,
                        ) {
                            canGoBack = view?.canGoBack() == true
                        }
                    }
                    val startUrl = savedLibraryUrl.ifBlank { PRESSREADER_HOME }
                    loadUrl(startUrl)
                    webViewRef = wv
                }
            },
            onRelease = {
                CookieManager.getInstance().flush()
                it.stopLoading()
                it.destroy()
                webViewRef = null
            },
        )
    }
}
