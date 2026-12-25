package com.citigen.reader

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class AppUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AppAutoUpdater.ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        AppAutoUpdater.onInstallResult(context.applicationContext, status, msg, confirm)
    }
}

data class UpdateUiState(
    val installedCode: Long = 0L,
    val installedName: String = "",
    val autoEnabled: Boolean = true,
    val busy: Boolean = false,
    val status: String = "",
    val needsInstallPermission: Boolean = false,
    val readyCode: Long = 0L,
    val readyName: String = "",
    val readyApkPath: String? = null,
    val showPrompt: Boolean = false,
    val pendingConfirmIntent: Intent? = null,
)

object AppAutoUpdater {
    const val ACTION_INSTALL_RESULT = "com.citigen.reader.ACTION_APP_UPDATE_RESULT"
    private const val PREFS = "citigen_updater"
    private const val KEY_AUTO = "auto_update_enabled"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val launched = AtomicBoolean(false)
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state

    private fun decodeRes(ctx: Context, id: Int): String = runCatching {
        val raw = ctx.getString(id).trim()
        if (raw.isEmpty()) "" else String(Base64.decode(raw, Base64.DEFAULT), Charsets.UTF_8).trim()
    }.getOrDefault("")

    private fun versionInfo(ctx: Context): Pair<Long, String> {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
        else @Suppress("DEPRECATION") pi.versionCode.toLong()
        return code to (pi.versionName ?: "0.1.$code")
    }

    fun isAutoEnabled(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)
    fun setAutoEnabled(ctx: Context, on: Boolean) { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, on).apply(); sync(ctx) }
    fun dismissPrompt() { _state.value = _state.value.copy(showPrompt = false) }

    fun sync(ctx: Context) {
        val app = ctx.applicationContext; val (code, name) = versionInfo(app); val cur = _state.value
        val valid = cur.readyApkPath?.takeIf { cur.readyCode > code && File(it).isFile }
        _state.value = cur.copy(
            installedCode = code, installedName = name, autoEnabled = isAutoEnabled(app),
            needsInstallPermission = !app.packageManager.canRequestPackageInstalls() && (cur.needsInstallPermission || valid != null),
            readyApkPath = valid, showPrompt = cur.showPrompt && valid != null,
        )
    }

    fun openInstallPermissionSettings(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun checkOnLaunch(ctx: Context) {
        val app = ctx.applicationContext; sync(app)
        if (launched.compareAndSet(false, true) && isAutoEnabled(app)) checkAndInstall(app, manual = false)
    }

    fun checkAndInstall(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext; sync(app); if (_state.value.busy) return
        val base = decodeRes(app, R.string.citigen_updater_url_b64).trimEnd('/')
        if (base.isEmpty()) { if (manual) _state.value = _state.value.copy(status = "Updater not configured"); return }
        scope.launch {
            _state.value = _state.value.copy(busy = true, status = if (manual) "Checking for updates…" else "", pendingConfirmIntent = null)
            try {
                val meta = fetchJson("$base/latest.json")
                val rCode = meta.optLong("versionCode", 0L); val rName = meta.optString("versionName", "v$rCode")
                val sha = meta.optString("sha256", "").lowercase(); val (lCode, _) = versionInfo(app)
                if (rCode <= lCode) {
                    cleanApks(app, null)
                    _state.value = _state.value.copy(busy = false, readyCode = 0L, readyName = "", readyApkPath = null, showPrompt = false, status = if (manual) "Up to date (v$lCode)" else "")
                    return@launch
                }
                val apk = File(app.cacheDir, "citigen-upd-$rCode.apk")
                if (!apk.isFile || apk.length() <= 0L || (sha.isNotEmpty() && fileSha(apk) != sha)) {
                    _state.value = _state.value.copy(status = "Downloading $rName in background…")
                    val tmp = File(app.cacheDir, "citigen-upd-$rCode.tmp")
                    val got = downloadApk("$base/latest.apk", tmp)
                    if (sha.isNotEmpty() && got != sha) { tmp.delete(); _state.value = _state.value.copy(busy = false, status = "Checksum mismatch"); return@launch }
                    if (apk.exists()) apk.delete()
                    if (!tmp.renameTo(apk)) { tmp.copyTo(apk, true); tmp.delete() }
                    cleanApks(app, apk.name)
                }
                _state.value = _state.value.copy(
                    busy = false, readyCode = rCode, readyName = rName, readyApkPath = apk.absolutePath, showPrompt = true,
                    needsInstallPermission = !app.packageManager.canRequestPackageInstalls(), status = "Update $rName ready to install",
                )
            } catch (t: Throwable) { _state.value = _state.value.copy(busy = false, status = if (manual) "Update check failed: ${t.message}" else "") }
        }
    }

    fun installReady(ctx: Context) {
        val app = ctx.applicationContext; val st = _state.value; if (st.busy) return
        val apk = st.readyApkPath?.let(::File)?.takeIf { it.isFile } ?: run { checkAndInstall(ctx, true); return }
        if (!app.packageManager.canRequestPackageInstalls()) {
            _state.value = st.copy(needsInstallPermission = true, status = "Allow 'Install unknown apps', then tap Install")
            openInstallPermissionSettings(ctx); return
        }
        scope.launch {
            _state.value = _state.value.copy(busy = true, showPrompt = false, status = "Preparing ${st.readyName}…", pendingConfirmIntent = null)
            try { commitInstall(app, apk) } catch (t: Throwable) { _state.value = _state.value.copy(busy = false, status = "Install failed: ${t.message}") }
        }
    }

    fun launchConfirm(ctx: Context, i: Intent) {
        val li = Intent(i).apply { if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (runCatching { ctx.startActivity(li) }.isSuccess) _state.value = _state.value.copy(pendingConfirmIntent = null)
    }

    private fun cleanApks(app: Context, keep: String?) { app.cacheDir.listFiles()?.forEach { if (it.name.startsWith("citigen-upd") && it.name != keep) it.delete() } }
    private fun fileSha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp -> val b = ByteArray(16384); while (true) { val n = inp.read(b); if (n <= 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    private fun fetchJson(url: String): JSONObject {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Citigen-Updater")
        }
        return try { if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}"); JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
    }
    private fun downloadApk(url: String, dest: File): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 120000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Citigen-Updater")
        }
        return try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            c.getInputStream().use { inp -> dest.outputStream().use { out -> val b = ByteArray(16384); while (true) { val n = inp.read(b); if (n <= 0) break; md.update(b, 0, n); out.write(b, 0, n) } } }
            md.digest().joinToString("") { "%02x".format(it) }
        } finally { c.disconnect() }
    }
    private fun commitInstall(app: Context, apk: File) {
        val piMgr = app.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName); setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setRequestUpdateOwnership(true)
        }
        val id = piMgr.createSession(p)
        piMgr.openSession(id).use { s ->
            s.openWrite("citigen.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val fl = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(app, id, Intent(app, AppUpdateReceiver::class.java).setAction(ACTION_INSTALL_RESULT), fl)
            s.commit(pi.intentSender)
        }
    }

    fun onInstallResult(app: Context, status: Int, msg: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> _state.value = _state.value.copy(busy = false, status = "Confirm update in the system dialog", pendingConfirmIntent = confirm)
            PackageInstaller.STATUS_SUCCESS -> { cleanApks(app, null); _state.value = _state.value.copy(busy = false, status = "Update installed", readyCode = 0L, readyName = "", readyApkPath = null, showPrompt = false, pendingConfirmIntent = null) }
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = _state.value.copy(busy = false, pendingConfirmIntent = null, status = if (msg.isNullOrBlank()) "Update canceled" else "Update canceled: $msg")
            else -> _state.value = _state.value.copy(busy = false, pendingConfirmIntent = null, status = "Install failed ($status): ${msg.orEmpty()}")
        }
    }
}

@Composable
fun AppUpdatePromptHost() {
    val ctx = LocalContext.current; val st by AppAutoUpdater.state.collectAsState()
    LaunchedEffect(st.pendingConfirmIntent) { st.pendingConfirmIntent?.let { AppAutoUpdater.launchConfirm(ctx, it) } }
    if (st.showPrompt && st.readyApkPath != null) {
        AlertDialog(
            onDismissRequest = { AppAutoUpdater.dismissPrompt() },
            title = { Text("Update ready (${st.readyName})") },
            text = { Text("A new Citigen update finished downloading in the background. Install it now?") },
            confirmButton = { Button(onClick = { AppAutoUpdater.installReady(ctx) }) { Text("Install") } },
            dismissButton = { TextButton(onClick = { AppAutoUpdater.dismissPrompt() }) { Text("Later") } },
        )
    }
}

@Composable
fun AppUpdateSettingsContent() {
    val ctx = LocalContext.current; val st by AppAutoUpdater.state.collectAsState()
    LaunchedEffect(Unit) { AppAutoUpdater.sync(ctx) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Installed build: ${st.installedName} (code ${st.installedCode})", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Auto-update on launch", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = st.autoEnabled, onCheckedChange = { AppAutoUpdater.setAutoEnabled(ctx, it) })
        }
        if (st.status.isNotEmpty()) Text(st.status, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (st.readyApkPath != null && !st.busy) { Button(onClick = { AppAutoUpdater.installReady(ctx) }) { Text("Install ${st.readyName}") } }
            Button(enabled = !st.busy, onClick = { AppAutoUpdater.checkAndInstall(ctx, true) }) { Text(if (st.busy) "Working…" else "Check for updates") }
            if (st.needsInstallPermission || !ctx.packageManager.canRequestPackageInstalls()) {
                OutlinedButton(onClick = { AppAutoUpdater.openInstallPermissionSettings(ctx) }) { Text("Allow installs") }
            }
        }
        st.pendingConfirmIntent?.let { ci -> OutlinedButton(onClick = { AppAutoUpdater.launchConfirm(ctx, ci) }) { Text("Tap to confirm update") } }
    }
}
