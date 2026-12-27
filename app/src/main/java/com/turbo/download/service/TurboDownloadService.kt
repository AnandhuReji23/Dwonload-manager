package com.turbo.download.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.turbo.download.app.TurboDownloadApp
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.notification.DownloadNotificationManager
import com.turbo.download.torrent.model.TorrentStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TurboDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private val notifiedTerminalIds = HashSet<Long>()
    private val notifiedTerminalTorrentIds = HashSet<Long>()
    private var isInForeground = false

    companion object {
        const val ACTION_SYNC_STATE = "com.turbo.download.service.ACTION_SYNC_STATE"
        const val ACTION_STOP_IF_IDLE = "com.turbo.download.service.ACTION_STOP_IF_IDLE"

        fun startService(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TurboDownloadService::class.java).apply {
                action = ACTION_SYNC_STATE
            }
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: Exception) {
                // Account for Android 12+ background ForegroundServiceStartNotAllowedException
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    enqueueRecoveryWork(appCtx)
                }
            }
        }

        fun stopIfIdle(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TurboDownloadService::class.java).apply {
                action = ACTION_STOP_IF_IDLE
            }
            runCatching { appCtx.startService(intent) }
        }

        fun enqueueRecoveryWork(context: Context) {
            val request = OneTimeWorkRequestBuilder<DownloadRecoveryWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                DownloadRecoveryWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        promoteToForeground(emptyList())
        startMonitoringDownloads()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isInForeground) {
            promoteToForeground(emptyList())
        }
        val app = applicationContext as? TurboDownloadApp
        if (intent?.action == ACTION_STOP_IF_IDLE && app != null) {
            serviceScope.launch {
                val hasHttp = app.container.globalScheduler.hasPendingOrActiveDownloads()
                val hasTorrents = app.container.torrentManager.hasPendingOrActiveTorrents()
                if (!hasHttp && !hasTorrents) {
                    shutdownGracefully()
                }
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Handles Android 15 (API 35+) dataSync foreground service timeout gracefully:
     * checkpoints both HTTP downloads and torrents, enqueues WorkManager recovery, and stops cleanly.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = applicationContext as? TurboDownloadApp
        serviceScope.launch {
            app?.container?.globalScheduler?.pauseAll()
            app?.container?.torrentManager?.pauseAll()
            enqueueRecoveryWork(applicationContext)
            shutdownGracefully()
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(activeDownloads: List<com.turbo.download.domain.model.DownloadItem>) {
        val app = applicationContext as? TurboDownloadApp ?: return
        val notification = app.container.notificationManager.buildForegroundNotification(activeDownloads)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                DownloadNotificationManager.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(
                DownloadNotificationManager.FOREGROUND_NOTIFICATION_ID,
                notification
            )
        }
        isInForeground = true
    }

    private fun startMonitoringDownloads() {
        val app = applicationContext as? TurboDownloadApp ?: return
        val repository = app.container.repository
        val torrentRepository = app.container.torrentRepository
        val notificationManager = app.container.notificationManager
        val settingsDataStore = app.container.settingsDataStore

        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            var idleTicks = 0
            while (isActive) {
                val allDownloads = repository.observeAllDownloads().first()
                val allTorrents = torrentRepository.observeAllTorrents().first()
                val settings = settingsDataStore.getCurrentSettings()
                val activeHttp = allDownloads.filter { it.status.isActive }
                val activeTorrents = allTorrents.filter { it.status.isActive }

                // Post terminal notifications once for newly completed or failed HTTP downloads
                allDownloads
                    .filter { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED }
                    .forEach { item ->
                        if (System.currentTimeMillis() - item.updatedAt < 10_000L && notifiedTerminalIds.add(item.id)) {
                            notificationManager.notifyStatusEvent(item, settings.notificationEnabled)
                        }
                    }

                // Post terminal notifications once for newly completed or failed Torrents
                allTorrents
                    .filter { it.status == TorrentStatus.COMPLETED || it.status == TorrentStatus.FAILED }
                    .forEach { torrent ->
                        if (System.currentTimeMillis() - torrent.updatedAt < 10_000L &&
                            notifiedTerminalTorrentIds.add(torrent.id)
                        ) {
                            notificationManager.notifyTorrentStatusEvent(torrent, settings.notificationEnabled)
                        }
                    }

                if (activeHttp.isNotEmpty() || activeTorrents.isNotEmpty()) {
                    idleTicks = 0
                    notificationManager.updateForegroundNotification(activeHttp, activeTorrents)
                } else {
                    idleTicks++
                    if (idleTicks >= 2) {
                        shutdownGracefully()
                        break
                    }
                }
                delay(1000L)
            }
        }
    }

    private fun shutdownGracefully() {
        isInForeground = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }
}
