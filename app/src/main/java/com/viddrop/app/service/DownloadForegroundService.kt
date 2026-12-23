package com.viddrop.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.viddrop.app.MainActivity
import com.viddrop.app.R
import com.viddrop.app.VidDropApp
import com.viddrop.app.model.DownloadStatus
import com.viddrop.app.model.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        createChannel()

        val initialNotification = buildNotification(
            title = "BGS Video Downloader",
            content = "Preparing background download...",
            progress = 0,
            indeterminate = true
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        val repo = (application as VidDropApp).downloadRepository
        serviceScope.launch {
            var hadActive = false
            repo.tasks.collectLatest { tasks ->
                val active = tasks.filter {
                    it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
                }
                if (active.isNotEmpty()) {
                    hadActive = true
                    updateProgressNotification(active)
                } else if (hadActive) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            (application as VidDropApp).downloadRepository.cancelAllActive()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun updateProgressNotification(active: List<DownloadTask>) {
        val primary = active.first()
        val avgProgress = active.map { it.progress }.average().toInt().coerceIn(0, 100)
        val title = if (active.size == 1) {
            primary.title
        } else {
            "Downloading ${active.size} files ($avgProgress%)"
        }
        val etaText = if (primary.etaSeconds > 0) " • ETA ${primary.etaSeconds}s" else ""
        val content = "${primary.qualityLabel} • $avgProgress%$etaText"

        notificationManager.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = title,
                content = content,
                progress = avgProgress,
                indeterminate = avgProgress == 0
            )
        )
    }

    private fun buildNotification(
        title: String,
        content: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply { action = ACTION_CANCEL_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .setProgress(100, progress, indeterminate)
            .addAction(0, "Cancel All", cancelIntent)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Background Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress for active video and audio downloads"
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "bgs_downloads_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_CANCEL_ALL = "com.viddrop.app.action.CANCEL_ALL"
    }
}
