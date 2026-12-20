package app.reeldrop.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import app.reeldrop.MainActivity
import app.reeldrop.ReelDropApp
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaLibraryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        acquireWakeLock()
        promoteForeground(buildProgressNotification("Preparing download...", "", 0, indeterminate = true))
        observeQueue()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            val app = application as ReelDropApp
            app.downloadQueueManager.tasks.value
                .filter { it.status.isActive() }
                .forEach { app.downloadQueueManager.cancel(it.id) }
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun observeQueue() {
        val app = application as ReelDropApp
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        monitorJob?.cancel()
        monitorJob = scope.launch {
            var lastNotifyMillis = 0L
            app.downloadQueueManager.tasks.collectLatest { tasks ->
                val active = tasks.filter { it.status.isActive() }
                if (active.isEmpty()) {
                    stopForegroundCompat()
                    stopSelf()
                    return@collectLatest
                }

                val now = System.currentTimeMillis()
                if (now - lastNotifyMillis < 450L) return@collectLatest
                lastNotifyMillis = now

                val primary = active.first()
                val title = if (active.size == 1) {
                    primary.title
                } else {
                    "${primary.title} (+${active.size - 1} queued)"
                }
                val detailParts = buildList {
                    add(primary.stageText)
                    if (primary.progress > 0f && primary.status == DownloadStatus.DOWNLOADING) {
                        add("${primary.progress.toInt()}%")
                    }
                    if (primary.speedText.isNotBlank()) add(primary.speedText)
                    if (primary.etaSeconds > 0L) add(MediaFormatters.formatEta(primary.etaSeconds))
                }
                val notification = buildProgressNotification(
                    title = title,
                    subtitle = detailParts.joinToString(" · "),
                    progress = primary.progress.toInt().coerceIn(0, 100),
                    indeterminate = primary.status == DownloadStatus.PREPARING || primary.status == DownloadStatus.PROCESSING
                )
                nm.notify(PROGRESS_NOTIFICATION_ID, notification)
            }
        }
    }

    private fun promoteForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun buildProgressNotification(
        title: String,
        subtitle: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, DownloadForegroundService::class.java).apply { action = ACTION_CANCEL_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, ReelDropApp.CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title.take(64))
            .setContentText(subtitle.ifBlank { "Downloading media..." })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .setProgress(100, progress, indeterminate)
            .build()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReelDrop::DownloadWakeLock").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        scope.cancel()
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }

    private fun DownloadStatus.isActive(): Boolean =
        this == DownloadStatus.QUEUED ||
            this == DownloadStatus.PREPARING ||
            this == DownloadStatus.DOWNLOADING ||
            this == DownloadStatus.PROCESSING

    companion object {
        private const val PROGRESS_NOTIFICATION_ID = 4100
        private const val ACTION_CANCEL_ALL = "app.reeldrop.CANCEL_ALL"

        fun notifyCompletion(context: Context, item: MediaLibraryItem) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val openIntent = PendingIntent.getActivity(
                context,
                item.id.hashCode(),
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, ReelDropApp.CHANNEL_COMPLETE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Saved: ${item.title.take(55)}")
                .setContentText("${item.formatLabel} · ${MediaFormatters.formatBytes(item.fileSizeBytes)} · ${item.savedLocationLabel}")
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
            nm.notify(item.id.hashCode(), notification)
        }
    }
}
