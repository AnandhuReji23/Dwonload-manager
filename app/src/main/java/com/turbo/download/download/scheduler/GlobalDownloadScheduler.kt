package com.turbo.download.download.scheduler

import com.turbo.download.download.engine.DownloadEngine
import com.turbo.download.download.engine.RangeDetector
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.RemoteFileMetadata
import com.turbo.download.domain.repository.DownloadRepository
import com.turbo.download.network.NetworkMonitor
import com.turbo.download.network.UrlValidator
import com.turbo.download.settings.SettingsDataStore
import com.turbo.download.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class GlobalDownloadScheduler(
    private val repository: DownloadRepository,
    private val engine: DownloadEngine,
    private val rangeDetector: RangeDetector,
    private val settingsDataStore: SettingsDataStore,
    private val storageManager: StorageManager,
    private val networkMonitor: NetworkMonitor,
    private val onActiveDownloadsChanged: (hasActive: Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val scheduleMutex = Mutex()
    private val pausedForNetworkIds = ConcurrentHashMap.newKeySet<Long>()

    init {
        observeNetworkChanges()
        observeSettingsChanges()
    }

    suspend fun probeUrlMetadata(url: String): Result<RemoteFileMetadata> {
        return runCatching { rangeDetector.probe(url) }
    }

    data class EnqueueResult(
        val downloadId: Long,
        val wasDuplicateActive: Boolean
    )

    suspend fun enqueueDownloadWithDuplicateCheck(
        url: String,
        filename: String,
        mimeType: String = "application/octet-stream",
        totalBytes: Long = -1L,
        expectedSha256: String? = null,
        customDestinationTreeUri: String? = null,
        priority: DownloadPriority = DownloadPriority.NORMAL,
        sourcePlatform: String = "Direct",
        mediaType: DownloadMediaType = DownloadMediaType.FILE,
        selectedQuality: String? = null,
        resolution: String? = null,
        videoCodec: String? = null,
        audioFormat: String? = null,
        audioBitrateKbps: Int? = null,
        sampleRateHz: Int? = null
    ): EnqueueResult {
        val cleanUrl = url.trim()
        val existingActive = repository.findActiveOrQueuedByUrl(cleanUrl)
        if (existingActive != null) {
            return EnqueueResult(downloadId = existingActive.id, wasDuplicateActive = true)
        }

        val settings = settingsDataStore.getCurrentSettings()
        val sanitizedName = UrlValidator.sanitizeFilename(filename.ifBlank { UrlValidator.inferFilename(cleanUrl) })
        val now = System.currentTimeMillis()
        val item = DownloadItem(
            url = cleanUrl,
            filename = sanitizedName,
            mimeType = mimeType.ifBlank { "application/octet-stream" },
            totalBytes = totalBytes,
            status = DownloadStatus.QUEUED,
            createdAt = now,
            updatedAt = now,
            connectionMode = settings.connectionMode,
            actualConnectionCount = if (settings.connectionMode == com.turbo.download.domain.model.ConnectionMode.MANUAL) {
                settings.manualConnectionCount
            } else {
                1
            },
            expectedSha256 = expectedSha256?.takeIf { it.isNotBlank() },
            customDestinationTreeUri = customDestinationTreeUri ?: settings.customTreeUri,
            priority = priority,
            queueOrder = now,
            sourcePlatform = sourcePlatform,
            mediaType = mediaType,
            selectedQuality = selectedQuality,
            resolution = resolution,
            videoCodec = videoCodec,
            audioFormat = audioFormat,
            audioBitrateKbps = audioBitrateKbps,
            sampleRateHz = sampleRateHz
        )
        val id = repository.createDownload(item)
        scheduleNextDownloads()
        return EnqueueResult(downloadId = id, wasDuplicateActive = false)
    }

    suspend fun enqueueDownload(
        url: String,
        filename: String,
        mimeType: String = "application/octet-stream",
        totalBytes: Long = -1L,
        expectedSha256: String? = null,
        customDestinationTreeUri: String? = null
    ): Long {
        return enqueueDownloadWithDuplicateCheck(
            url = url,
            filename = filename,
            mimeType = mimeType,
            totalBytes = totalBytes,
            expectedSha256 = expectedSha256,
            customDestinationTreeUri = customDestinationTreeUri
        ).downloadId
    }

    suspend fun setDownloadPriority(downloadId: Long, priority: DownloadPriority) {
        repository.updatePriority(downloadId, priority.weight)
        scheduleNextDownloads()
    }

    suspend fun reorderQueuedDownload(downloadId: Long, moveUp: Boolean) {
        val queued = repository.getDownloadsByStatuses(listOf(DownloadStatus.QUEUED))
        val idx = queued.indexOfFirst { it.id == downloadId }
        if (idx < 0) return
        val targetIdx = if (moveUp) idx - 1 else idx + 1
        if (targetIdx !in queued.indices) return
        val current = queued[idx]
        val neighbor = queued[targetIdx]
        // Align priorities if moving across priority boundary or swap queueOrder within same priority
        if (current.priority != neighbor.priority) {
            repository.updatePriority(current.id, neighbor.priority.weight)
        }
        val orderA = current.queueOrder
        val orderB = if (neighbor.queueOrder == orderA) {
            if (moveUp) orderA - 1L else orderA + 1L
        } else {
            neighbor.queueOrder
        }
        repository.swapQueueOrder(current.id, orderA, neighbor.id, orderB)
        scheduleNextDownloads()
    }

    suspend fun pauseDownload(downloadId: Long, reason: String? = null) {
        pausedForNetworkIds.remove(downloadId)
        val runningJob = activeJobs.remove(downloadId)
        runningJob?.cancel()
        val item = repository.getDownloadById(downloadId)
        if (item != null && item.status != DownloadStatus.COMPLETED && item.status != DownloadStatus.CANCELLED) {
            repository.updateStatus(downloadId, DownloadStatus.PAUSED, reason)
        }
        scheduleNextDownloads()
    }

    suspend fun resumeDownload(downloadId: Long) {
        val item = repository.getDownloadById(downloadId) ?: return
        if (item.status == DownloadStatus.COMPLETED || item.status.isRunning) return
        pausedForNetworkIds.remove(downloadId)
        repository.updateStatus(downloadId, DownloadStatus.QUEUED, null)
        scheduleNextDownloads()
    }

    suspend fun retryDownload(downloadId: Long) {
        val item = repository.getDownloadById(downloadId) ?: return
        if (item.status == DownloadStatus.COMPLETED) return
        pausedForNetworkIds.remove(downloadId)
        repository.updateStatus(downloadId, DownloadStatus.QUEUED, null)
        scheduleNextDownloads()
    }

    suspend fun cancelDownload(downloadId: Long) {
        pausedForNetworkIds.remove(downloadId)
        activeJobs.remove(downloadId)?.cancel()
        val item = repository.getDownloadById(downloadId)
        if (item != null) {
            storageManager.deleteTempFile(item.tempFilePath)
            if (item.status != DownloadStatus.COMPLETED) {
                repository.updateStatus(downloadId, DownloadStatus.CANCELLED, "Cancelled by user.")
            }
        }
        scheduleNextDownloads()
    }

    suspend fun deleteDownloadRecord(downloadId: Long, deleteFileFromDisk: Boolean) {
        pausedForNetworkIds.remove(downloadId)
        activeJobs.remove(downloadId)?.cancel()
        val item = repository.getDownloadById(downloadId)
        if (item != null) {
            storageManager.deleteTempFile(item.tempFilePath)
            if (deleteFileFromDisk && !item.destinationUri.isNullOrBlank()) {
                storageManager.deleteCompletedFile(item.destinationUri)
            }
            repository.deleteDownload(downloadId)
        }
        scheduleNextDownloads()
    }

    suspend fun pauseAll() {
        val activeIds = repository.getDownloadsByStatuses(
            listOf(
                DownloadStatus.QUEUED,
                DownloadStatus.CONNECTING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.ASSEMBLING,
                DownloadStatus.VERIFYING
            )
        ).map { it.id }

        activeIds.forEach { id ->
            pausedForNetworkIds.remove(id)
            activeJobs.remove(id)?.cancel()
            repository.updateStatus(id, DownloadStatus.PAUSED, null)
        }
        notifyServiceState()
    }

    suspend fun resumeAll() {
        val pausedOrFailed = repository.getDownloadsByStatuses(
            listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED)
        )
        pausedOrFailed.forEach { item ->
            pausedForNetworkIds.remove(item.id)
            repository.updateStatus(item.id, DownloadStatus.QUEUED, null)
        }
        scheduleNextDownloads()
    }

    suspend fun cancelAllActive() {
        val activeItems = repository.getDownloadsByStatuses(
            listOf(
                DownloadStatus.QUEUED,
                DownloadStatus.CONNECTING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.PAUSED
            )
        )
        activeItems.forEach { item ->
            pausedForNetworkIds.remove(item.id)
            activeJobs.remove(item.id)?.cancel()
            storageManager.deleteTempFile(item.tempFilePath)
            repository.updateStatus(item.id, DownloadStatus.CANCELLED, "Cancelled by user.")
        }
        notifyServiceState()
    }

    /**
     * Crash and process-death recovery:
     * Detects any downloads that were left in CONNECTING / DOWNLOADING / ASSEMBLING / VERIFYING
     * when the OS killed the process or device restarted, transitions them safely back to QUEUED,
     * and restarts them from their persisted segment offsets.
     */
    suspend fun recoverInterruptedDownloads() {
        val interrupted = repository.getDownloadsByStatuses(
            listOf(
                DownloadStatus.CONNECTING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.ASSEMBLING,
                DownloadStatus.VERIFYING
            )
        )
        interrupted.forEach { item ->
            if (!activeJobs.containsKey(item.id)) {
                repository.updateStatus(
                    item.id,
                    DownloadStatus.QUEUED,
                    "Recovered interrupted download after restart."
                )
            }
        }
        scheduleNextDownloads()
    }

    suspend fun hasPendingOrActiveDownloads(): Boolean {
        if (activeJobs.isNotEmpty()) return true
        val active = repository.getDownloadsByStatuses(
            listOf(
                DownloadStatus.QUEUED,
                DownloadStatus.CONNECTING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.ASSEMBLING,
                DownloadStatus.VERIFYING
            )
        )
        return active.isNotEmpty()
    }

    suspend fun scheduleNextDownloads() {
        scheduleMutex.withLock {
            val settings = settingsDataStore.getCurrentSettings()
            val maxConcurrent = settings.maximumActiveDownloads.coerceIn(1, 5)

            if (!networkMonitor.isDownloadAllowed(settings.wifiOnly)) {
                notifyServiceState()
                return
            }

            val queued = repository.getDownloadsByStatuses(listOf(DownloadStatus.QUEUED))
            val availableSlots = (maxConcurrent - activeJobs.size).coerceAtLeast(0)

            queued.take(availableSlots).forEach { item ->
                if (!activeJobs.containsKey(item.id)) {
                    val job = scope.launch {
                        try {
                            engine.executeDownload(item.id, settings)
                        } catch (_: CancellationException) {
                            // Handled gracefully on pause/cancel
                        } finally {
                            activeJobs.remove(item.id)
                            scheduleNextDownloads()
                        }
                    }
                    activeJobs[item.id] = job
                }
            }
            notifyServiceState()
        }
    }

    private fun observeNetworkChanges() {
        scope.launch {
            networkMonitor.networkState
                .collectLatest { netState ->
                    val settings = settingsDataStore.getCurrentSettings()
                    val allowed = netState.isConnected && (!settings.wifiOnly || netState.isWifi)
                    if (!allowed) {
                        // Pause running downloads cleanly due to network drop or Wi-Fi -> Mobile switch
                        val runningIds = activeJobs.keys.toList()
                        val reason = if (!netState.isConnected) {
                            "Paused automatically: internet connection lost."
                        } else {
                            "Paused automatically: switched to mobile data while Wi-Fi only is enabled."
                        }
                        runningIds.forEach { id ->
                            pausedForNetworkIds.add(id)
                            activeJobs.remove(id)?.cancel()
                            repository.updateStatus(id, DownloadStatus.PAUSED, reason)
                        }
                        notifyServiceState()
                    } else {
                        // Network recovered! Auto-resume downloads that were paused strictly due to network loss
                        if (pausedForNetworkIds.isNotEmpty()) {
                            val toResume = pausedForNetworkIds.toList()
                            pausedForNetworkIds.clear()
                            toResume.forEach { id ->
                                val item = repository.getDownloadById(id)
                                if (item != null && item.status == DownloadStatus.PAUSED) {
                                    repository.updateStatus(id, DownloadStatus.QUEUED, null)
                                }
                            }
                        }
                        scheduleNextDownloads()
                    }
                }
        }
    }

    private fun observeSettingsChanges() {
        scope.launch {
            settingsDataStore.settingsFlow
                .distinctUntilChanged { old, new ->
                    old.maximumActiveDownloads == new.maximumActiveDownloads && old.wifiOnly == new.wifiOnly
                }
                .collectLatest {
                    scheduleNextDownloads()
                }
        }
    }

    private suspend fun notifyServiceState() {
        val hasActive = hasPendingOrActiveDownloads()
        onActiveDownloadsChanged(hasActive)
    }
}
