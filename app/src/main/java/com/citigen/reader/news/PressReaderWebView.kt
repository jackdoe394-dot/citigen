package com.citigen.reader.news

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import com.citigen.reader.data.repository.SecretStore
import org.json.JSONObject
import java.util.Locale

private const val PREFS_NAME = "citigen_pressreader"
private const val KEY_LIBRARY_URL = "library_login_url"
private const val KEY_LIBRARY_CARD = "library_card"
private const val KEY_LIBRARY_PIN = "library_pin"
private const val KEY_SESSION_ACTIVE = "session_active"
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
    ) trimmed else "https://$trimmed"
    val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    return if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) candidate else null
}

private fun loadStoredSecret(prefs: SharedPreferences, key: String): String {
    val raw = prefs.getString(key, "").orEmpty()
    if (raw.isEmpty()) return ""
    val decrypted = SecretStore.decryptOrNull(raw) ?: return ""
    if (decrypted.isNotEmpty() && !SecretStore.isStoredSecurely(raw)) {
        val enc = SecretStore.encrypt(decrypted)
        if (enc.isNotEmpty()) prefs.edit().putString(key, enc).apply()
    }
    return decrypted
}

private fun putStoredSecret(editor: SharedPreferences.Editor, key: String, value: String) {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) {
        editor.remove(key)
    } else {
        val encrypted = SecretStore.encrypt(trimmed).ifBlank { trimmed }
        editor.putString(key, encrypted)
    }
}

private class PressReaderCredentialBridge(
    private val onCapture: (card: String, pin: String, pageUrl: String) -> Unit,
) {
    @JavascriptInterface
    fun saveCredentials(card: String?, pin: String?, pageUrl: String?) {
        val c = card?.trim().orEmpty()
        val p = pin?.trim().orEmpty()
        val u = pageUrl?.trim().orEmpty()
        if (c.isNotEmpty() || p.isNotEmpty()) onCapture(c, p, u)
    }
}

private val OPEN_LIBRARY_LOGIN_JS = """
(function() {
  if (window.__citigenPrTimer) clearInterval(window.__citigenPrTimer);
  var host = (location.hostname || '').toLowerCase();
  if (!(host === 'pressreader.com' || host.endsWith('.pressreader.com'))) return;
  var tries = 0, clickedSignIn = false;
  function norm(el) { return (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase(); }
  function visible(el) { return !!(el && (el.offsetParent !== null || el.getClientRects().length > 0)); }
  function findVisible(sel, fn) {
    var list = document.querySelectorAll(sel);
    for (var i = 0; i < list.length; i++) if (visible(list[i]) && fn(norm(list[i]))) return list[i];
    return null;
  }
  function hasCardForm() {
    var ins = document.querySelectorAll('input');
    for (var i = 0; i < ins.length; i++) {
      if (!visible(ins[i])) continue;
      var m = ((ins[i].name || '') + ' ' + (ins[i].placeholder || '') + ' ' + (ins[i].id || '') + ' ' + (ins[i].getAttribute('aria-label') || '')).toLowerCase();
      if (/card|barcode|pin|patron|borrower/.test(m)) return true;
    }
    return false;
  }
  window.__citigenPrTimer = setInterval(function() {
    tries++;
    var h = (location.hostname || '').toLowerCase();
    if (!(h === 'pressreader.com' || h.endsWith('.pressreader.com')) || tries > 20) {
      clearInterval(window.__citigenPrTimer); window.__citigenPrTimer = null; return;
    }
    var libBtn = findVisible('button, a, [role="button"], li, span', function(t) {
      return t === 'libraries & groups' || t === 'library or group' || t === 'libraries and groups' ||
        t === 'library card' || t === 'sign in with library' || t === 'sign in with a library card' ||
        /^(libraries?\s*(&|and|or)\s*groups?)$/.test(t) || /^bibliotec[aăi].*(grup|card)|card de bibliotec/.test(t);
    });
    if (libBtn) { libBtn.click(); clearInterval(window.__citigenPrTimer); window.__citigenPrTimer = null; return; }
    if (hasCardForm()) { clearInterval(window.__citigenPrTimer); window.__citigenPrTimer = null; return; }
    if (!clickedSignIn) {
      var s = findVisible('button, a, [role="button"]', function(t) {
        return t === 'sign in' || t === 'log in' || t === 'login' || t === 'conectare' || t === 'autentificare';
      });
      if (s) { clickedSignIn = true; s.click(); }
    }
  }, 450);
})();
""".trimIndent()

private val CAPTURE_CREDENTIALS_JS = """
(function() {
  if (window.__citigenPrCap || !window.CitigenPR) return;
  window.__citigenPrCap = true;
  function visible(el) { return !!(el && (el.offsetParent !== null || el.getClientRects().length > 0)); }
  function readFields() {
    var ins = document.querySelectorAll('input'), c = '', p = '';
    for (var i = 0; i < ins.length; i++) {
      var x = ins[i];
      if (!visible(x)) continue;
      var ty = (x.type || '').toLowerCase();
      var m = ((x.name || '') + ' ' + (x.placeholder || '') + ' ' + (x.id || '') + ' ' + (x.getAttribute('aria-label') || '')).toLowerCase();
      var val = (x.value || '').trim();
      if (!val) continue;
      if (!p && (ty === 'password' || /pin|passcode|password|cod/.test(m))) p = val;
      else if (!c && (ty === 'text' || ty === 'tel' || ty === 'number' || ty === '') && /card|barcode|patron|library|member|borrower|user|login/.test(m)) c = val;
    }
    if (c || p) { try { window.CitigenPR.saveCredentials(c, p, location.href); } catch (e) {} }
  }
  document.addEventListener('submit', readFields, true);
  document.addEventListener('click', function(ev) {
    var btn = ev.target && ev.target.closest ? ev.target.closest('button, input[type="submit"], a[role="button"]') : null;
    if (btn) readFields();
  }, true);
})();
""".trimIndent()

private fun buildAutofillJs(card: String, pin: String, force: Boolean = false): String {
    val c = JSONObject.quote(card)
    val pn = JSONObject.quote(pin)
    val f = if (force) "true" else "false"
    return "(function(){var c=$c,p=$pn,force=$f;if(!c&&!p)return;" +
        "if(window.__cPrObs){try{window.__cPrObs.disconnect();}catch(e){}window.__cPrObs=null;}" +
        "var doneC=!c,doneP=!p;" +
        "function sv(e,v){if(!e||!v||(!force&&e.value))return false;" +
        "var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');" +
        "if(d&&d.set)d.set.call(e,v);else e.value=v;" +
        "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return true;}" +
        "function scan(){var ins=document.querySelectorAll('input');" +
        "for(var i=0;i<ins.length;i++){var x=ins[i];if(!x.offsetParent&&!x.getClientRects().length)continue;" +
        "var ty=(x.type||'').toLowerCase(),m=((x.name||'')+' '+(x.placeholder||'')+' '+(x.id||'')+' '+(x.getAttribute('aria-label')||'')).toLowerCase();" +
        "if(!doneP&&(ty==='password'||/pin|passcode|password|cod/.test(m))){if(sv(x,p)||x.value)doneP=true;}" +
        "else if(!doneC&&(ty==='text'||ty==='tel'||ty==='number'||ty==='')&&/card|barcode|patron|library|member|borrower|user|login/.test(m)){if(sv(x,c)||x.value)doneC=true;}}" +
        "if(doneC&&doneP&&window.__cPrObs){window.__cPrObs.disconnect();window.__cPrObs=null;}}" +
        "scan();" +
        "if(!(doneC&&doneP)&&typeof MutationObserver!=='undefined'&&document.documentElement){" +
        "window.__cPrObs=new MutationObserver(scan);" +
        "window.__cPrObs.observe(document.documentElement,{childList:true,subtree:true});}" +
        "})();"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PressReaderWebView(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var savedLibraryUrl by remember { mutableStateOf(prefs.getString(KEY_LIBRARY_URL, "").orEmpty()) }
    var savedCard by remember { mutableStateOf(loadStoredSecret(prefs, KEY_LIBRARY_CARD)) }
    var savedPin by remember { mutableStateOf(loadStoredSecret(prefs, KEY_LIBRARY_PIN)) }
    var hasSavedSession by remember { mutableStateOf(prefs.getBoolean(KEY_SESSION_ACTIVE, false)) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var urlDraft by remember { mutableStateOf("") }
    var cardDraft by remember { mutableStateOf("") }
    var pinDraft by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var pendingAutoOpen by remember { mutableStateOf(!hasSavedSession && savedLibraryUrl.isBlank()) }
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
            if (savedCard.isNotBlank() || savedPin.isNotBlank()) {
                wv.evaluateJavascript(buildAutofillJs(savedCard, savedPin), null)
            }
        } else {
            pendingAutoOpen = true
            wv.loadUrl(PRESSREADER_HOME)
        }
    }

    val hasAnySavedCreds = savedLibraryUrl.isNotBlank() || savedCard.isNotBlank() || savedPin.isNotBlank()

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Library card & login") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Your library card, PIN, and optional library portal URL stay encrypted on this device and auto-fill whenever PressReader asks to sign in again.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it; urlError = null },
                        label = { Text("Library login URL (optional)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        isError = urlError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cardDraft,
                        onValueChange = { cardDraft = it },
                        label = { Text("Library card number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = { pinDraft = it },
                        label = { Text("Library PIN") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (urlError != null) {
                        Text(urlError.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmedUrl = urlDraft.trim()
                        val normalized = if (trimmedUrl.isEmpty()) "" else normalizeHttpUrl(trimmedUrl)
                        if (normalized == null) {
                            urlError = "Enter a valid http:// or https:// URL"
                            return@TextButton
                        }
                        val c = cardDraft.trim()
                        val pn = pinDraft.trim()
                        val prevUrl = savedLibraryUrl
                        val urlChanged = normalized != prevUrl
                        val credsChanged = c != savedCard || pn != savedPin
                        val ed = prefs.edit()
                        if (normalized.isEmpty()) ed.remove(KEY_LIBRARY_URL) else ed.putString(KEY_LIBRARY_URL, normalized)
                        putStoredSecret(ed, KEY_LIBRARY_CARD, c)
                        putStoredSecret(ed, KEY_LIBRARY_PIN, pn)
                        if (urlChanged || credsChanged) {
                            ed.putBoolean(KEY_SESSION_ACTIVE, false)
                            hasSavedSession = false
                        }
                        ed.apply()
                        savedLibraryUrl = normalized; savedCard = c; savedPin = pn
                        showUrlDialog = false
                        when {
                            normalized.isNotEmpty() && urlChanged -> { pendingAutoOpen = false; webViewRef?.loadUrl(normalized) }
                            normalized.isEmpty() && prevUrl.isNotBlank() -> { pendingAutoOpen = true; webViewRef?.loadUrl(PRESSREADER_HOME) }
                            c.isNotEmpty() || pn.isNotEmpty() -> webViewRef?.evaluateJavascript(buildAutofillJs(c, pn, force = true), null)
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasAnySavedCreds) {
                        TextButton(
                            onClick = {
                                prefs.edit().remove(KEY_LIBRARY_URL).remove(KEY_LIBRARY_CARD)
                                    .remove(KEY_LIBRARY_PIN).remove(KEY_SESSION_ACTIVE).apply()
                                CookieManager.getInstance().apply { removeAllCookies(null); flush() }
                                savedLibraryUrl = ""; savedCard = ""; savedPin = ""; hasSavedSession = false
                                urlDraft = ""; cardDraft = ""; pinDraft = ""
                                showUrlDialog = false; pendingAutoOpen = true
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { triggerLibraryLogin() },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(34.dp),
            ) {
                Text(
                    text = if (hasAnySavedCreds) "Library Login (Saved)" else "Library Card Login",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = { urlDraft = savedLibraryUrl; cardDraft = savedCard; pinDraft = savedPin; urlError = null; showUrlDialog = true },
                modifier = Modifier.size(34.dp),
            ) { Icon(Icons.Rounded.Link, contentDescription = "Change library card or URL", modifier = Modifier.size(18.dp)) }
            IconButton(
                onClick = { pendingAutoOpen = false; webViewRef?.loadUrl(PRESSREADER_HOME) },
                modifier = Modifier.size(34.dp),
            ) { Icon(Icons.Rounded.Home, contentDescription = "PressReader home", modifier = Modifier.size(18.dp)) }
            IconButton(
                onClick = { webViewRef?.reload() },
                modifier = Modifier.size(34.dp),
            ) { Icon(Icons.Rounded.Refresh, contentDescription = "Reload", modifier = Modifier.size(18.dp)) }
        }
        if (isLoading) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
        }
        Spacer(Modifier.height(6.dp))
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    val wv = this
                    val cleanUa = settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
                    CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }
                    settings.apply {
                        javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true
                        loadsImagesAutomatically = true; javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(true); useWideViewPort = true; loadWithOverviewMode = true
                        builtInZoomControls = true; displayZoomControls = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE; userAgentString = cleanUa
                    }
                    addJavascriptInterface(
                        PressReaderCredentialBridge { capturedCard, capturedPin, pageUrl ->
                            wv.post {
                                val ed = prefs.edit()
                                if (capturedCard.isNotEmpty()) { putStoredSecret(ed, KEY_LIBRARY_CARD, capturedCard); savedCard = capturedCard }
                                if (capturedPin.isNotEmpty()) { putStoredSecret(ed, KEY_LIBRARY_PIN, capturedPin); savedPin = capturedPin }
                                if (savedLibraryUrl.isBlank() && pageUrl.startsWith("http") && !isPressReaderHost(pageUrl)) {
                                    ed.putString(KEY_LIBRARY_URL, pageUrl); savedLibraryUrl = pageUrl
                                }
                                ed.putBoolean(KEY_SESSION_ACTIVE, true).apply(); hasSavedSession = true
                            }
                        },
                        "CitigenPR",
                    )
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) { isLoading = newProgress in 1..99 }
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                            val temp = WebView(ctx).apply {
                                settings.javaScriptEnabled = true; settings.userAgentString = cleanUa
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                        req?.url?.toString()?.let { wv.loadUrl(it) }; v?.post { v.destroy() }; return true
                                    }
                                }
                            }
                            (resultMsg?.obj as? WebView.WebViewTransport)?.webView = temp; resultMsg?.sendToTarget(); return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?) = false
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { isLoading = true }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoading = false; CookieManager.getInstance().flush()
                            view?.evaluateJavascript(CAPTURE_CREDENTIALS_JS, null)
                            if (pendingAutoOpen && isPressReaderHost(url)) { pendingAutoOpen = false; view?.evaluateJavascript(OPEN_LIBRARY_LOGIN_JS, null) }
                            if (savedCard.isNotBlank() || savedPin.isNotBlank()) view?.evaluateJavascript(buildAutofillJs(savedCard, savedPin), null)
                        }
                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) { canGoBack = view?.canGoBack() == true }
                    }
                    loadUrl(if (hasSavedSession || savedLibraryUrl.isBlank()) PRESSREADER_HOME else savedLibraryUrl)
                    webViewRef = wv
                }
            },
            onRelease = { CookieManager.getInstance().flush(); it.stopLoading(); it.destroy(); webViewRef = null },
        )
    }
}
