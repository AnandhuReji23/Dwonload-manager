package com.turbo.download.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.receiver.DownloadActionReceiver
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentStatus
import com.turbo.download.ui.components.Formatters

class DownloadNotificationManager(
    private val context: Context
) {
    private val appContext = context.applicationContext

    companion object {
        const val CHANNEL_ACTIVE = "turbo_active_downloads"
        const val CHANNEL_STATUS = "turbo_download_status"
        const val FOREGROUND_NOTIFICATION_ID = 41001
        private const val STATUS_NOTIFICATION_BASE_ID = 42000
    }

    init {
        createChannels()
    }

    fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE,
                appContext.getString(R.string.notification_channel_active_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = appContext.getString(R.string.notification_channel_active_desc)
                setShowBadge(false)
            }

            val statusChannel = NotificationChannel(
                CHANNEL_STATUS,
                appContext.getString(R.string.notification_channel_status_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = appContext.getString(R.string.notification_channel_status_desc)
            }

            nm.createNotificationChannel(activeChannel)
            nm.createNotificationChannel(statusChannel)
        }
    }

    fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildForegroundNotification(
        activeDownloads: List<DownloadItem>,
        activeTorrents: List<TorrentItem> = emptyList()
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            appContext,
            100,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (activeDownloads.isEmpty() && activeTorrents.isEmpty()) {
            return NotificationCompat.Builder(appContext, CHANNEL_ACTIVE)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Turbo Download Manager")
                .setContentText("Preparing downloads...")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        // Torrent-only active transfers
        if (activeDownloads.isEmpty() && activeTorrents.isNotEmpty()) {
            val runningTorrents = activeTorrents.filter { it.status.isRunning }
            val primary = runningTorrents.firstOrNull() ?: activeTorrents.first()
            val totalDownSpeed = runningTorrents.sumOf { it.downloadSpeedBytesPerSec }
            val totalUpSpeed = runningTorrents.sumOf { it.uploadSpeedBytesPerSec }

            val title = if (activeTorrents.size == 1) {
                primary.name
            } else {
                "${activeTorrents.size} active torrents • ↓ ${Formatters.formatSpeed(totalDownSpeed)}"
            }

            val detail = if (activeTorrents.size == 1) {
                "↓ ${Formatters.formatSpeed(primary.downloadSpeedBytesPerSec)} • ↑ ${Formatters.formatSpeed(primary.uploadSpeedBytesPerSec)} • Peers ${primary.connectedPeers} (${primary.progressPercent}%)"
            } else {
                "↑ ${Formatters.formatSpeed(totalUpSpeed)} • Current: ${primary.name} (${primary.progressPercent}%)"
            }

            val builder = NotificationCompat.Builder(appContext, CHANNEL_ACTIVE)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(detail)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)

            if (primary.status == TorrentStatus.FETCHING_METADATA || primary.status == TorrentStatus.CHECKING) {
                builder.setProgress(0, 0, true)
            } else {
                builder.setProgress(100, primary.progressPercent, false)
            }
            return builder.build()
        }

        val running = activeDownloads.filter { it.status.isRunning }
        val primary = running.firstOrNull() ?: activeDownloads.first()
        val totalSpeed = running.sumOf { it.currentSpeedBytesPerSec } +
            activeTorrents.filter { it.status.isRunning }.sumOf { it.downloadSpeedBytesPerSec }
        val totalCount = activeDownloads.size + activeTorrents.size
        val hasKnownTotal = primary.totalBytes > 0L

        val title = if (totalCount == 1) {
            primary.filename
        } else {
            "$totalCount active transfers • ${Formatters.formatSpeed(totalSpeed)}"
        }

        val detailText = if (totalCount == 1) {
            val sizePart = if (hasKnownTotal) {
                "${Formatters.formatBytes(primary.downloadedBytes)} / ${Formatters.formatBytes(primary.totalBytes)}"
            } else {
                Formatters.formatBytes(primary.downloadedBytes)
            }
            val speedPart = Formatters.formatSpeed(primary.currentSpeedBytesPerSec)
            val etaPart = primary.etaSeconds?.let { " • ${Formatters.formatEta(it)}" } ?: ""
            "$sizePart • $speedPart$etaPart"
        } else {
            val torrentPart = if (activeTorrents.isNotEmpty()) " + ${activeTorrents.size} torrent(s)" else ""
            "Current: ${primary.filename} (${primary.progressPercent}%)$torrentPart"
        }

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ACTIVE)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detailText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        if (hasKnownTotal) {
            builder.setProgress(100, primary.progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        // Action 1: Pause / Resume
        if (primary.status == DownloadStatus.PAUSED) {
            builder.addAction(
                android.R.drawable.ic_media_play,
                "Resume",
                buildActionPendingIntent(DownloadActionReceiver.ACTION_RESUME, primary.id, 201)
            )
        } else {
            val action = if (activeDownloads.size > 1) {
                DownloadActionReceiver.ACTION_PAUSE_ALL
            } else {
                DownloadActionReceiver.ACTION_PAUSE
            }
            val label = if (activeDownloads.size > 1) "Pause All" else "Pause"
            builder.addAction(
                android.R.drawable.ic_media_pause,
                label,
                buildActionPendingIntent(action, primary.id, 202)
            )
        }

        // Action 2: Cancel
        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Cancel",
            buildActionPendingIntent(DownloadActionReceiver.ACTION_CANCEL, primary.id, 203)
        )

        return builder.build()
    }

    fun updateForegroundNotification(
        activeDownloads: List<DownloadItem>,
        activeTorrents: List<TorrentItem> = emptyList()
    ) {
        if (!canPostNotifications()) return
        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify(
                    FOREGROUND_NOTIFICATION_ID,
                    buildForegroundNotification(activeDownloads, activeTorrents)
                )
        }
    }

    fun notifyStatusEvent(item: DownloadItem, enabled: Boolean) {
        if (!enabled || !canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            appContext,
            item.id.toInt(),
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_download_id", item.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val (icon, title, text) = when (item.status) {
            DownloadStatus.COMPLETED -> Triple(
                android.R.drawable.stat_sys_download_done,
                "Download complete",
                "${item.filename} (${Formatters.formatBytes(item.totalBytes.coerceAtLeast(item.downloadedBytes))})"
            )
            DownloadStatus.FAILED -> Triple(
                android.R.drawable.stat_notify_error,
                "Download failed",
                "${item.filename}: ${item.errorMessage ?: "Transfer interrupted"}"
            )
            else -> return
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_STATUS)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify(STATUS_NOTIFICATION_BASE_ID + (item.id % 1000).toInt(), notification)
        }
    }

    fun notifyTorrentStatusEvent(item: TorrentItem, enabled: Boolean) {
        if (!enabled || !canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            appContext,
            (item.id + 50_000L).toInt(),
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_torrent_id", item.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val (icon, title, text) = when (item.status) {
            TorrentStatus.COMPLETED -> Triple(
                android.R.drawable.stat_sys_download_done,
                "Torrent complete",
                "${item.name} (${Formatters.formatBytes(item.effectiveTotalBytes.coerceAtLeast(item.downloadedBytes))})"
            )
            TorrentStatus.FAILED -> Triple(
                android.R.drawable.stat_notify_error,
                "Torrent failed",
                "${item.name}: ${item.errorMessage ?: "Transfer interrupted"}"
            )
            else -> return
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_STATUS)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify(STATUS_NOTIFICATION_BASE_ID + 1000 + (item.id % 1000).toInt(), notification)
        }
    }

    fun notifyRecoveryPending(count: Int) {
        if (count <= 0 || !canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            appContext,
            305,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloads ready to resume")
            .setContentText("Tap to continue $count interrupted download(s).")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(STATUS_NOTIFICATION_BASE_ID + 999, notification)
        }
    }

    private fun buildActionPendingIntent(action: String, downloadId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, DownloadActionReceiver::class.java).apply {
            this.action = action
            putExtra(DownloadActionReceiver.EXTRA_DOWNLOAD_ID, downloadId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
