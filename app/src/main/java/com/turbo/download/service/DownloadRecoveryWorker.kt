package com.turbo.download.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.turbo.download.app.TurboDownloadApp
import com.turbo.download.domain.model.DownloadStatus

/**
 * WorkManager worker for deferred crash recovery, device reboot recovery,
 * and Android 15 foreground-service timeout handoff.
 */
class DownloadRecoveryWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val UNIQUE_WORK_NAME = "turbo_download_recovery_work"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? TurboDownloadApp ?: return Result.success()
        val container = app.container

        val interrupted = container.repository.getDownloadsByStatuses(
            listOf(
                DownloadStatus.CONNECTING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.ASSEMBLING,
                DownloadStatus.VERIFYING,
                DownloadStatus.QUEUED
            )
        )

        val interruptedTorrents = container.torrentRepository.getTorrentsByStatuses(
            listOf(
                com.turbo.download.torrent.model.TorrentStatus.FETCHING_METADATA,
                com.turbo.download.torrent.model.TorrentStatus.CHECKING,
                com.turbo.download.torrent.model.TorrentStatus.DOWNLOADING,
                com.turbo.download.torrent.model.TorrentStatus.SEEDING,
                com.turbo.download.torrent.model.TorrentStatus.QUEUED
            )
        )

        if (interrupted.isEmpty() && interruptedTorrents.isEmpty()) {
            return Result.success()
        }

        // Safely transition interrupted HTTP downloads back to QUEUED without risking corrupted files
        interrupted.forEach { item ->
            if (item.status != DownloadStatus.QUEUED) {
                container.repository.updateStatus(
                    item.id,
                    DownloadStatus.QUEUED,
                    "Recovered safely after background interruption."
                )
            }
        }

        // Safely recover interrupted torrents using persisted .torrent + .fastresume files
        if (interruptedTorrents.isNotEmpty()) {
            container.torrentManager.recoverInterruptedTorrents()
        }

        // Notify the user so they can resume immediately if OS restricts background FGS start
        val settings = container.settingsDataStore.getCurrentSettings()
        if (settings.notificationEnabled) {
            container.notificationManager.notifyRecoveryPending(interrupted.size + interruptedTorrents.size)
        }

        // Trigger schedulers if network allows
        if (container.networkMonitor.isDownloadAllowed(settings.wifiOnly)) {
            if (interrupted.isNotEmpty()) {
                container.globalScheduler.scheduleNextDownloads()
            }
            if (interruptedTorrents.isNotEmpty()) {
                container.torrentManager.scheduleQueue()
            }
        }

        return Result.success()
    }
}
