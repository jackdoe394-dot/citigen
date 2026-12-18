package com.citigen.reader.data.repository

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import com.citigen.reader.MainActivity

class CompanionTaskForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseLock(); running = false
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        acquireLock()
        val bookId = intent?.getStringExtra(EXTRA_BOOK_ID).orEmpty()
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Reading Companion" }
        val text = intent?.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank { "Working in background…" }
        val notif = buildProgress(this, bookId, title, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else startForeground(NOTIF_ID, notif)
        running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() { releaseLock(); running = false; super.onDestroy() }

    private fun acquireLock() {
        val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "citigen:companion_bg")
            ?.apply { setReferenceCounted(false) }?.also { wakeLock = it }
        if (wl != null && !wl.isHeld) runCatching { wl.acquire(30 * 60 * 1000L) }
    }

    private fun releaseLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    companion object {
        private const val CH_SYNC = "citigen_companion_sync"
        private const val CH_DONE = "citigen_companion_done"
        private const val NOTIF_ID = 4109
        private const val DONE_BASE = 4200
        private const val ACTION_STOP = "com.citigen.reader.COMPANION_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_STATUS = "status"
        private const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_OPEN_AI_BOOK_ID = "extra_open_ai_book_id"
        @Volatile private var running = false

        private fun deepLink(ctx: Context, bookId: String, req: Int): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (bookId.isNotBlank()) putExtra(EXTRA_OPEN_AI_BOOK_ID, bookId)
            }
            return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun nm(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        private fun builder(ctx: Context, ch: String, name: String, imp: Int): Notification.Builder {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) nm(ctx).createNotificationChannel(NotificationChannel(ch, name, imp))
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, ch) else Notification.Builder(ctx)
        }

        private fun buildProgress(ctx: Context, bookId: String, title: String, text: String): Notification =
            builder(ctx, CH_SYNC, "Reading Companion", NotificationManager.IMPORTANCE_LOW)
                .setContentTitle(title).setContentText(text).setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true).setContentIntent(deepLink(ctx, bookId, 0)).build()

        fun startOrUpdate(ctx: Context, title: String, status: String, bookId: String = "") {
            if (running) { runCatching { nm(ctx).notify(NOTIF_ID, buildProgress(ctx, bookId, title, status)) }; return }
            val i = Intent(ctx, CompanionTaskForegroundService::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_STATUS, status).putExtra(EXTRA_BOOK_ID, bookId)
            runCatching { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i) }
        }

        fun notifyComplete(ctx: Context, bookId: String, title: String, preview: String) {
            val id = DONE_BASE + (bookId.hashCode() and 0x7FFF)
            val n = builder(ctx, CH_DONE, "Reading Companion replies", NotificationManager.IMPORTANCE_DEFAULT)
                .setContentTitle(title).setContentText(preview).setStyle(Notification.BigTextStyle().bigText(preview))
                .setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true).setContentIntent(deepLink(ctx, bookId, id)).build()
            runCatching { nm(ctx).notify(id, n) }
        }

        fun stop(ctx: Context) {
            running = false
            runCatching { ctx.startService(Intent(ctx, CompanionTaskForegroundService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
