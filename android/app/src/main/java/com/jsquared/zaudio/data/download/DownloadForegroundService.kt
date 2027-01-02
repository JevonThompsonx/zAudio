package com.jsquared.zaudio.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jsquared.zaudio.MainActivity
import com.jsquared.zaudio.R

class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                val container = (application as? com.jsquared.zaudio.ZAudioApplication)?.container
                if (id != null && container != null) {
                    container.downloadManager.cancelDownload(id)
                }
                stopIfNoActive()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Downloading"
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Preparing download"
                val downloadId = intent?.getStringExtra(EXTRA_DOWNLOAD_ID)
                ensureChannel()
                val notification = buildNotification(title, text, progress, downloadId)
                // Android may refuse this from the background. The downloads themselves go on without it.
                runCatching { startForeground(NOTIFICATION_ID, notification) }.onFailure { stopSelf() }
                // Started again by the system after a stop: leave if there is nothing to show.
                if (intent == null) stopIfNoActive()
                return START_STICKY
            }
        }
    }

    /** Android limits this kind of service to some hours a day. Stop cleanly, or the app is killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForegroundSafely()
        stopSelf()
    }

    private fun stopIfNoActive() {
        val container = (application as? com.jsquared.zaudio.ZAudioApplication)?.container
        val hasActive = container?.downloadManager?.downloads?.value?.values?.any { it.isActiveDownload() } == true
        if (!hasActive) {
            stopForegroundSafely()
            stopSelf()
        }
    }

    private fun ensureChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = mgr.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress while audiobooks are downloading."
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        downloadId: String?,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_downloads", true)
        }
        val openPi = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingIntentImmutable(),
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openPi)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        if (!downloadId.isNullOrBlank()) {
            val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
            val cancelPi = PendingIntent.getService(
                this,
                downloadId.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or pendingIntentImmutable(),
            )
            builder.addAction(0, "Cancel", cancelPi)
        }

        return builder.build()
    }

    private fun stopForegroundSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun DownloadEntry.isActiveDownload(): Boolean =
        status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING || status == DownloadStatus.WAITING

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4107
        private const val ACTION_CANCEL = "com.jsquared.zaudio.download.CANCEL"
        private const val ACTION_STOP = "com.jsquared.zaudio.download.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PROGRESS = "progress"
        private const val EXTRA_DOWNLOAD_ID = "download_id"

        fun ensureStarted(context: Context, entry: DownloadEntry) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                putExtra(EXTRA_TITLE, entry.title.ifBlank { "Downloading" })
                putExtra(EXTRA_DOWNLOAD_ID, entry.id)
                val pct = percent(entry)
                putExtra(EXTRA_PROGRESS, pct ?: -1)
                putExtra(EXTRA_TEXT, statusText(entry, pct))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        private fun percent(entry: DownloadEntry): Int? {
            val total = entry.totalBytes
            if (total <= 0L) return null
            return ((entry.downloadedBytes.coerceAtLeast(0L) * 100L) / total).toInt().coerceIn(0, 100)
        }

        private fun statusText(entry: DownloadEntry, pct: Int?): String {
            return when (entry.status) {
                DownloadStatus.WAITING -> entry.waitingReason ?: "Waiting"
                DownloadStatus.QUEUED -> "Queued"
                DownloadStatus.DOWNLOADING -> {
                    if (pct == null) "Downloading"
                    else "$pct% downloaded"
                }
                DownloadStatus.FAILED -> entry.errorMessage ?: "Download failed"
                DownloadStatus.CANCELLED -> "Cancelled"
                DownloadStatus.COMPLETED -> "Download complete"
            }
        }

        private fun pendingIntentImmutable(): Int {
            return PendingIntent.FLAG_IMMUTABLE
        }
    }
}
