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
import android.widget.Toast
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
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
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

    fun isAutoEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)

    fun setAutoEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, enabled).apply()
        sync(ctx)
    }

    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val (code, name) = versionInfo(app)
        val canInstall = app.packageManager.canRequestPackageInstalls()
        _state.value = _state.value.copy(
            installedCode = code, installedName = name,
            autoEnabled = isAutoEnabled(app),
            needsInstallPermission = !canInstall && _state.value.needsInstallPermission,
        )
    }

    fun openInstallPermissionSettings(ctx: Context) {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    fun checkOnLaunch(ctx: Context) {
        val app = ctx.applicationContext
        sync(app)
        if (!launched.compareAndSet(false, true)) return
        if (isAutoEnabled(app)) checkAndInstall(app, manual = false)
    }

    fun checkAndInstall(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        sync(app)
        if (_state.value.busy) return
        val baseUrl = decodeRes(app, R.string.citigen_updater_url_b64).trimEnd('/')
        val appKey = decodeRes(app, R.string.citigen_updater_key_b64)
        if (baseUrl.isEmpty() || appKey.isEmpty()) {
            if (manual) _state.value = _state.value.copy(status = "Updater not configured in this build")
            return
        }
        scope.launch {
            _state.value = _state.value.copy(busy = true, status = "Checking for updates…", pendingConfirmIntent = null)
            try {
                val meta = fetchJson("$baseUrl/latest.json", appKey)
                val remoteCode = meta.optLong("versionCode", 0L)
                val remoteName = meta.optString("versionName", "v$remoteCode")
                val expectedSha = meta.optString("sha256", "").lowercase()
                val (localCode, _) = versionInfo(app)
                if (remoteCode <= localCode) {
                    _state.value = _state.value.copy(busy = false, status = if (manual) "Up to date (v$localCode)" else "")
                    return@launch
                }
                val apk = File(app.cacheDir, "citigen-upd-$remoteCode.apk")
                if (!apk.isFile || apk.length() <= 0L) {
                    _state.value = _state.value.copy(status = "Downloading $remoteName…")
                    val tmp = File(app.cacheDir, "citigen-upd.tmp")
                    val sha = downloadApk("$baseUrl/latest.apk", appKey, tmp)
                    if (expectedSha.isNotEmpty() && sha != expectedSha) { tmp.delete(); _state.value = _state.value.copy(busy = false, status = "Checksum mismatch"); return@launch }
                    if (!tmp.renameTo(apk)) { tmp.copyTo(apk, true); tmp.delete() }
                }
                _state.value = _state.value.copy(busy = false, readyName = remoteName, readyApkPath = apk.absolutePath, showPrompt = true, status = "Update $remoteName ready")
            } catch (t: Throwable) {
                _state.value = _state.value.copy(busy = false, status = if (manual) "Update check failed: ${t.message}" else "")
            }
        }
    }

    fun dismissPrompt() { _state.value = _state.value.copy(showPrompt = false) }
    fun installReady(ctx: Context) {
        val app = ctx.applicationContext; val st = _state.value; if (st.busy) return
        val f = st.readyApkPath?.let(::File)?.takeIf { it.isFile } ?: run { checkAndInstall(ctx, true); return }
        if (!app.packageManager.canRequestPackageInstalls()) { openInstallPermissionSettings(ctx); return }
        scope.launch {
            _state.value = _state.value.copy(busy = true, showPrompt = false, status = "Installing ${st.readyName}…")
            try { commitInstall(app, f) } catch (t: Throwable) { _state.value = _state.value.copy(busy = false, status = "Install failed: ${t.message}") }
        }
    }

    fun launchConfirm(ctx: Context, i: Intent) {
        val li = Intent(i).apply { if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (runCatching { ctx.startActivity(li) }.isSuccess) _state.value = _state.value.copy(pendingConfirmIntent = null)
    }
    private fun fetchJson(url: String, key: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("X-Citigen-Key", key)
        }
        return try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    private fun downloadApk(url: String, key: String, dest: File): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 120_000
            setRequestProperty("X-Citigen-Key", key)
        }
        return try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { inp ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n <= 0) break
                        md.update(buf, 0, n); out.write(buf, 0, n)
                    }
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } finally { conn.disconnect() }
    }

    private fun commitInstall(app: Context, apkFile: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                setRequestUpdateOwnership(true)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("citigen.apk", 0, apkFile.length()).use { out ->
                apkFile.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(
                app, sessionId,
                Intent(app, AppUpdateReceiver::class.java).setAction(ACTION_INSTALL_RESULT),
                flags,
            )
            session.commit(pi.intentSender)
        }
    }

    fun onInstallResult(app: Context, status: Int, msg: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                _state.value = _state.value.copy(busy = false, status = "Confirmation required to finish update", pendingConfirmIntent = confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = _state.value.copy(busy = false, status = "Update installed", readyApkPath = null, showPrompt = false, pendingConfirmIntent = null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = _state.value.copy(busy = false, status = if (msg.isNullOrBlank()) "Update canceled" else "Update canceled: $msg", pendingConfirmIntent = null)
            else -> _state.value = _state.value.copy(busy = false, status = "Install failed ($status): ${msg.orEmpty()}", pendingConfirmIntent = null)
        }
    }
}

@Composable
fun AppUpdateSettingsContent() {
    val ctx = LocalContext.current
    val st by AppAutoUpdater.state.collectAsState()
    LaunchedEffect(Unit) { AppAutoUpdater.sync(ctx) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Installed build: ${st.installedName} (code ${st.installedCode})", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Auto-update on launch", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = st.autoEnabled, onCheckedChange = { AppAutoUpdater.setAutoEnabled(ctx, it) })
        }
        if (st.status.isNotEmpty()) Text(st.status, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (st.readyApkPath != null && !st.busy) { Button(onClick = { AppAutoUpdater.installReady(ctx) }) { Text("Install") } }
            Button(enabled = !st.busy, onClick = { AppAutoUpdater.checkAndInstall(ctx, manual = true) }) {
                Text(if (st.busy) "Working…" else "Check for updates")
            }
            if (st.needsInstallPermission || !ctx.packageManager.canRequestPackageInstalls()) {
                OutlinedButton(onClick = { AppAutoUpdater.openInstallPermissionSettings(ctx) }) {
                    Text("Allow installs")
                }
            }
        }
        st.pendingConfirmIntent?.let { ci ->
            OutlinedButton(onClick = { AppAutoUpdater.launchConfirm(ctx, ci) }) {
                Text("Tap to confirm update")
            }
        }
    }
}

@Composable
fun AppUpdatePromptHost() {
    val ctx = LocalContext.current
    val st by AppAutoUpdater.state.collectAsState()
    LaunchedEffect(st.pendingConfirmIntent) {
        st.pendingConfirmIntent?.let { AppAutoUpdater.launchConfirm(ctx, it) }
    }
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
