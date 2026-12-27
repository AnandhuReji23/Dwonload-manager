package com.turbo.download.torrent.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.util.Log
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.repository.DownloadRepository
import com.turbo.download.network.NetworkMonitor
import com.turbo.download.settings.SettingsDataStore
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageManager
import com.turbo.download.torrent.model.ParsedTorrentMetadata
import com.turbo.download.torrent.model.TorrentFileEntry
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentMixedMode
import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentSettings
import com.turbo.download.torrent.model.TorrentSourceType
import com.turbo.download.torrent.model.TorrentStatus
import com.turbo.download.torrent.optimizer.TorrentPeerOptimizer
import com.turbo.download.torrent.optimizer.TorrentSwarmSnapshot
import com.turbo.download.torrent.optimizer.TorrentTransportTuner
import com.turbo.download.torrent.optimizer.TransportTelemetrySample
import com.turbo.download.torrent.parser.TorrentMetadataParser
import com.turbo.download.torrent.parser.TorrentParseException
import com.turbo.download.torrent.repository.TorrentRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

data class EnqueueTorrentResult(
    val torrentId: Long,
    val wasDuplicate: Boolean
)

/**
 * Orchestrates the standalone BitTorrent engine (separate from the HTTP/HTTPS segmented engine).
 * Handles:
 * - .torrent file & magnet URI parsing + live magnet metadata retrieval
 * - Duplicate detection by canonical 40-char SHA-1 info hash
 * - Multi-torrent persistent queue (default 3 active, configurable 1..5)
 * - Automatic & Manual peer connection allocation (5..36 per torrent, 20..150 global)
 * - Fast-resume persistence, SHA-1 piece integrity recheck, and process-death recovery
 * - Exporting completed files to Internal Storage / Download or Custom SAF folders
 */
class TorrentManager(
    private val context: Context?,
    private val torrentRepository: TorrentRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsDataStore: SettingsDataStore,
    private val storageManager: StorageManager,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient,
    private val backend: TorrentEngineBackend,
    private val peerOptimizer: TorrentPeerOptimizer = TorrentPeerOptimizer(),
    private val transportTuner: TorrentTransportTuner = TorrentTransportTuner(),
    private val onActiveTorrentsChanged: (Boolean) -> Unit = {}
) : TorrentEngineListener {

    private data class LiveTelemetryOverlay(
        val downloadedBytes: Long,
        val uploadedBytes: Long,
        val selectedBytes: Long,
        val progress: Float,
        val downloadSpeedBytesPerSec: Long,
        val rollingDownloadSpeedBytesPerSec: Long,
        val peakDownloadSpeedBytesPerSec: Long,
        val uploadSpeedBytesPerSec: Long,
        val connectedPeers: Int,
        val usefulActivePeers: Int,
        val stalledPeers: Int,
        val avgUsefulPeerSpeedBytesPerSec: Long,
        val averagePeerRttMs: Int,
        val timedOutRequests: Int,
        val diskWriteBytesPerSec: Long,
        val pendingDiskBytes: Long,
        val peerConnectionFailures: Int,
        val activeMixedMode: TorrentMixedMode,
        val seeders: Int,
        val leechers: Int,
        val etaSeconds: Long?,
        val allocatedMaxPeers: Int,
        val status: TorrentStatus
    )

    companion object {
        private const val TAG = "TorrentManager"
        private const val POLL_INTERVAL_MS = 1_000L
        private const val DB_PERSIST_INTERVAL_MS = 5_000L
        private const val PEER_OPTIMIZATION_INTERVAL_MS = 6_000L
        private const val RESUME_CHECKPOINT_INTERVAL_MS = 15_000L
        private const val ROLLING_SPEED_WINDOW_SAMPLES = 15
        private const val RECENT_FAILURE_WINDOW_MS = 60_000L
        private const val STALLED_REANNOUNCE_THRESHOLD_MS = 15_000L
        private const val REANNOUNCE_COOLDOWN_MS = 45_000L
        private const val MAX_REMOTE_TORRENT_BYTES = 16 * 1024 * 1024
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var monitorJob: Job? = null
    private var lastResumeCheckpointMs = 0L
    private var lastPeerOptimizationMs = 0L
    private val previousSpeedByHash = ConcurrentHashMap<String, Long>()
    private val peakSpeedByHash = ConcurrentHashMap<String, Long>()
    private val speedWindowByHash = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val lastEvalRollingSpeedByHash = ConcurrentHashMap<String, Long>()
    private val lastEvalPeerLimitByHash = ConcurrentHashMap<String, Int>()
    private val lastDbPersistMsByHash = ConcurrentHashMap<String, Long>()
    private val lowPeerSinceMsByHash = ConcurrentHashMap<String, Long>()
    private val lastReannounceMsByHash = ConcurrentHashMap<String, Long>()
    private val recentFailureTimestampsByHash = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val lastDownloadedBytesByHash = ConcurrentHashMap<String, Long>()
    private val lastDownloadedTsMsByHash = ConcurrentHashMap<String, Long>()
    private val exportedHashes = ConcurrentHashMap.newKeySet<String>()
    private val liveTelemetryFlow = MutableStateFlow<Map<String, LiveTelemetryOverlay>>(emptyMap())
    @Volatile
    private var benchmarkRecordingActive: Boolean = false

    fun setBenchmarkRecordingActive(active: Boolean) {
        benchmarkRecordingActive = active
    }

    fun isBenchmarkRecordingActive(): Boolean = benchmarkRecordingActive

    fun getActiveMixedMode(): TorrentMixedMode = backend.getActiveMixedMode()

    init {
        // React immediately whenever BitTorrent settings change in DataStore
        scope.launch {
            settingsDataStore.settingsFlow
                .map { it.torrentSettings }
                .distinctUntilChanged()
                .collect { torrentSettings ->
                    if (backend.isRunning) {
                        backend.applySessionSettings(torrentSettings)
                        rebalancePeerLimits(torrentSettings)
                        scheduleQueue()
                    }
                }
        }
    }

    fun observeAllTorrents(): Flow<List<TorrentItem>> = combine(
        torrentRepository.observeAllTorrents(),
        liveTelemetryFlow
    ) { items, telemetry ->
        if (telemetry.isEmpty()) {
            items
        } else {
            items.map { item -> applyLiveOverlay(item, telemetry[item.infoHash]) }
        }
    }

    fun observeTorrentById(id: Long): Flow<TorrentItem?> = combine(
        torrentRepository.observeTorrentById(id),
        liveTelemetryFlow
    ) { item, telemetry ->
        item?.let { applyLiveOverlay(it, telemetry[it.infoHash]) }
    }

    private fun applyLiveOverlay(item: TorrentItem, overlay: LiveTelemetryOverlay?): TorrentItem {
        if (overlay == null || !item.status.isRunning) return item
        return item.copy(
            downloadedBytes = overlay.downloadedBytes,
            uploadedBytes = overlay.uploadedBytes,
            selectedBytes = overlay.selectedBytes,
            progress = overlay.progress,
            downloadSpeedBytesPerSec = overlay.downloadSpeedBytesPerSec,
            rollingDownloadSpeedBytesPerSec = overlay.rollingDownloadSpeedBytesPerSec,
            peakDownloadSpeedBytesPerSec = overlay.peakDownloadSpeedBytesPerSec,
            uploadSpeedBytesPerSec = overlay.uploadSpeedBytesPerSec,
            connectedPeers = overlay.connectedPeers,
            usefulActivePeers = overlay.usefulActivePeers,
            stalledPeers = overlay.stalledPeers,
            avgUsefulPeerSpeedBytesPerSec = overlay.avgUsefulPeerSpeedBytesPerSec,
            averagePeerRttMs = overlay.averagePeerRttMs,
            timedOutRequests = overlay.timedOutRequests,
            diskWriteBytesPerSec = overlay.diskWriteBytesPerSec,
            pendingDiskBytes = overlay.pendingDiskBytes,
            peerConnectionFailures = overlay.peerConnectionFailures,
            activeMixedMode = overlay.activeMixedMode,
            seeders = overlay.seeders,
            leechers = overlay.leechers,
            etaSeconds = overlay.etaSeconds,
            allocatedMaxPeers = overlay.allocatedMaxPeers,
            status = overlay.status
        )
    }

    suspend fun hasPendingOrActiveTorrents(): Boolean {
        val active = torrentRepository.getTorrentsByStatuses(
            listOf(
                TorrentStatus.QUEUED,
                TorrentStatus.FETCHING_METADATA,
                TorrentStatus.CHECKING,
                TorrentStatus.DOWNLOADING,
                TorrentStatus.SEEDING
            )
        )
        return active.isNotEmpty()
    }

    // --- Metadata Inspection for Confirmation Screen (NEVER auto-starts download!) ---

    suspend fun inspectTorrentContentUri(uri: Uri): Result<ParsedTorrentMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context?.applicationContext
                ?: throw TorrentParseException("Application context unavailable.")
            val bytes = readBoundedBytes(appCtx, uri)
            TorrentMetadataParser.parseTorrentBytes(bytes)
        }
    }

    suspend fun inspectRemoteTorrentUrl(url: String): Result<ParsedTorrentMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw TorrentParseException("Server returned HTTP ${resp.code} while reading .torrent file.")
                }
                val body = resp.body ?: throw TorrentParseException("Empty response from server.")
                val len = body.contentLength()
                if (len > MAX_REMOTE_TORRENT_BYTES) {
                    throw TorrentParseException("Remote .torrent file is too large.")
                }
                val bytes = body.bytes()
                TorrentMetadataParser.parseTorrentBytes(bytes)
            }
        }
    }

    fun parseMagnetQuick(magnetUri: String): Result<ParsedTorrentMetadata> {
        return runCatching { TorrentMetadataParser.parseMagnetUri(magnetUri) }
    }

    suspend fun fetchMagnetMetadataForConfirmation(
        magnetUri: String,
        timeoutSeconds: Int = 20
    ): Result<ParsedTorrentMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val quick = TorrentMetadataParser.parseMagnetUri(magnetUri)
            val settings = settingsDataStore.getCurrentSettings().torrentSettings
            ensureSessionStarted(settings)
            val tempDir = storageManager.getTorrentTempDir()
            val rawBytes = backend.fetchMagnetMetadata(magnetUri, timeoutSeconds, tempDir)
                ?: return@runCatching quick
            val parsed = TorrentMetadataParser.parseTorrentBytes(rawBytes)
            parsed.copy(
                magnetUri = magnetUri,
                trackers = (parsed.trackers + quick.trackers).distinct()
            )
        }
    }

    // --- Confirmed Enqueue (Only called after user selects "Add to Downloads") ---

    suspend fun enqueueConfirmedTorrent(
        metadata: ParsedTorrentMetadata,
        selectedFileIndices: Set<Int>,
        destination: DownloadLocationConfig,
        priority: DownloadPriority,
        sequentialDownload: Boolean,
        sourceApp: String
    ): EnqueueTorrentResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val canonicalHash = metadata.infoHash.lowercase()
            val existing = torrentRepository.getTorrentByInfoHash(canonicalHash)
            if (existing != null) {
                return@withLock EnqueueTorrentResult(torrentId = existing.id, wasDuplicate = true)
            }

            // Persist .torrent metadata bytes cleanly to app workspace for reliable restarts
            val metaFile = if (metadata.rawTorrentBytes != null && metadata.rawTorrentBytes.isNotEmpty()) {
                storageManager.getTorrentMetaFile(canonicalHash).apply {
                    writeBytes(metadata.rawTorrentBytes)
                }
            } else {
                null
            }

            val normalizedSelected = when {
                metadata.files.isEmpty() -> emptySet()
                selectedFileIndices.isEmpty() -> metadata.files.map { it.index }.toSet()
                else -> selectedFileIndices.filter { idx -> metadata.files.any { it.index == idx } }.toSet()
            }

            val updatedFiles = metadata.files.map { f ->
                f.copy(selected = normalizedSelected.isEmpty() || f.index in normalizedSelected)
            }
            val selectedBytes = if (updatedFiles.isEmpty()) {
                metadata.totalSizeBytes
            } else {
                updatedFiles.filter { it.selected }.sumOf { it.sizeBytes }
            }

            // Verify storage space before queuing
            if (selectedBytes > 0L) {
                storageManager.ensureEnoughSpace(
                    requiredBytes = selectedBytes,
                    destination = destination
                )
            }

            val settings = settingsDataStore.getCurrentSettings().torrentSettings
            val initialPeerAllocation = when (settings.peerMode) {
                com.turbo.download.torrent.model.TorrentPeerMode.MANUAL ->
                    TorrentPeerLimits.sanitizeManualPeerCount(settings.manualMaxPeersPerTorrent)
                com.turbo.download.torrent.model.TorrentPeerMode.AUTO ->
                    minOf(18, TorrentPeerLimits.sanitizeGlobalPeerLimit(settings.globalPeerLimit))
            }

            val now = System.currentTimeMillis()
            val item = TorrentItem(
                infoHash = canonicalHash,
                name = metadata.name,
                sourceUri = metadata.magnetUri ?: (metaFile?.absolutePath ?: "torrent://$canonicalHash"),
                sourceType = if (metadata.magnetUri != null && metaFile == null) {
                    TorrentSourceType.MAGNET
                } else {
                    TorrentSourceType.TORRENT_FILE
                },
                torrentFilePath = metaFile?.absolutePath,
                destinationUri = null,
                destinationPath = destination.locationPath,
                customDestinationTreeUri = if (destination.destinationType == DestinationType.CUSTOM_SAF) {
                    destination.treeUri
                } else {
                    null
                },
                totalBytes = metadata.totalSizeBytes,
                selectedBytes = selectedBytes,
                status = TorrentStatus.QUEUED,
                files = updatedFiles,
                selectedFileIndices = normalizedSelected,
                trackers = metadata.trackers,
                priority = priority,
                queueOrder = now,
                sequentialDownload = sequentialDownload,
                allocatedMaxPeers = initialPeerAllocation,
                resumeDataPath = storageManager.getTorrentResumeFile(canonicalHash).absolutePath,
                createdAt = now,
                updatedAt = now,
                sourceApp = sourceApp
            )

            val insertedId = torrentRepository.insertTorrent(item)
            scheduleQueueLocked()
            EnqueueTorrentResult(torrentId = insertedId, wasDuplicate = false)
        }
    }

    // --- Queue & Lifecycle Actions ---

    suspend fun pauseTorrent(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            backend.pauseTorrent(item.infoHash)
            clearLiveTelemetry(item.infoHash)
            torrentRepository.updateStatus(id, TorrentStatus.PAUSED, null)
            scheduleQueueLocked()
        }
    }

    suspend fun resumeTorrent(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            recentFailureTimestampsByHash.remove(item.infoHash)
            lowPeerSinceMsByHash.remove(item.infoHash)
            torrentRepository.updateStatus(id, TorrentStatus.QUEUED, null)
            scheduleQueueLocked()
        }
    }

    suspend fun stopTorrent(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            backend.pauseTorrent(item.infoHash)
            backend.removeTorrent(item.infoHash, deleteFiles = false)
            clearLiveTelemetry(item.infoHash)
            val nextStatus = if (item.progress >= 0.999f || item.status == TorrentStatus.SEEDING) {
                TorrentStatus.COMPLETED
            } else {
                TorrentStatus.STOPPED
            }
            torrentRepository.updateStatus(id, nextStatus, null)
            scheduleQueueLocked()
        }
    }

    suspend fun retryTorrent(id: Long) = resumeTorrent(id)

    suspend fun removeTorrent(id: Long, deleteFiles: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            backend.removeTorrent(item.infoHash, deleteFiles = deleteFiles)
            if (deleteFiles) {
                storageManager.deleteTorrentWorkspace(item.infoHash, deleteMetaAndResume = true)
                item.destinationUri?.let { uriStr ->
                    storageManager.deleteCompletedFile(uriStr)
                }
            } else {
                // Clean only internal metadata/resume pointers if removing from list
                runCatching { storageManager.getTorrentResumeFile(item.infoHash).delete() }
            }
            clearAllTrackingForHash(item.infoHash)
            exportedHashes.remove(item.infoHash)
            torrentRepository.deleteTorrent(id)
            scheduleQueueLocked()
        }
    }

    suspend fun pauseAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val active = torrentRepository.getTorrentsByStatuses(
                listOf(
                    TorrentStatus.QUEUED,
                    TorrentStatus.FETCHING_METADATA,
                    TorrentStatus.CHECKING,
                    TorrentStatus.DOWNLOADING,
                    TorrentStatus.SEEDING
                )
            )
            for (item in active) {
                backend.pauseTorrent(item.infoHash)
                torrentRepository.updateStatus(item.id, TorrentStatus.PAUSED, null)
            }
            notifyServiceIfNeeded()
        }
    }

    suspend fun resumeAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val resumable = torrentRepository.getTorrentsByStatuses(
                listOf(TorrentStatus.PAUSED, TorrentStatus.STOPPED, TorrentStatus.FAILED)
            )
            for (item in resumable) {
                recentFailureTimestampsByHash.remove(item.infoHash)
                lowPeerSinceMsByHash.remove(item.infoHash)
                torrentRepository.updateStatus(item.id, TorrentStatus.QUEUED, null)
            }
            scheduleQueueLocked()
        }
    }

    suspend fun cancelAllActive() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val active = torrentRepository.getTorrentsByStatuses(
                listOf(
                    TorrentStatus.QUEUED,
                    TorrentStatus.FETCHING_METADATA,
                    TorrentStatus.CHECKING,
                    TorrentStatus.DOWNLOADING,
                    TorrentStatus.SEEDING
                )
            )
            for (item in active) {
                backend.removeTorrent(item.infoHash, deleteFiles = false)
                torrentRepository.updateStatus(item.id, TorrentStatus.STOPPED, null)
            }
            notifyServiceIfNeeded()
        }
    }

    suspend fun setTorrentPriority(id: Long, priority: DownloadPriority) = withContext(Dispatchers.IO) {
        mutex.withLock {
            torrentRepository.updatePriority(id, priority)
            val settings = settingsDataStore.getCurrentSettings().torrentSettings
            rebalancePeerLimitsLocked(settings)
            scheduleQueueLocked()
        }
    }

    suspend fun reorderQueuedTorrent(id: Long, moveUp: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val queued = torrentRepository.getTorrentsByStatuses(listOf(TorrentStatus.QUEUED))
            val index = queued.indexOfFirst { it.id == id }
            if (index < 0) return@withLock
            val targetIdx = if (moveUp) index - 1 else index + 1
            if (targetIdx !in queued.indices) return@withLock
            val a = queued[index]
            val b = queued[targetIdx]
            torrentRepository.updateQueueOrder(a.id, b.queueOrder)
            torrentRepository.updateQueueOrder(b.id, a.queueOrder)
        }
    }

    suspend fun updateFileSelection(id: Long, selectedIndices: Set<Int>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            if (item.files.isEmpty()) return@withLock
            val safeSet = if (selectedIndices.isEmpty()) item.files.map { it.index }.toSet() else selectedIndices
            val updatedFiles = item.files.map { it.copy(selected = it.index in safeSet) }
            val selectedBytes = updatedFiles.filter { it.selected }.sumOf { it.sizeBytes }
            torrentRepository.updateSelectedFiles(id, updatedFiles, safeSet, selectedBytes)
            backend.setFileSelection(item.infoHash, safeSet, item.files.size)
        }
    }

    suspend fun setSequentialDownload(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            torrentRepository.updateSequential(id, enabled)
            backend.setSequentialDownload(item.infoHash, enabled)
        }
    }

    suspend fun forceRecheck(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = torrentRepository.getTorrentById(id) ?: return@withLock
            val settings = settingsDataStore.getCurrentSettings().torrentSettings
            ensureSessionStarted(settings)
            addOrActivateInBackend(item, item.allocatedMaxPeers)
            backend.forceRecheck(item.infoHash)
            torrentRepository.updateStatus(id, TorrentStatus.CHECKING, null)
        }
    }

    /**
     * Safely restores interrupted torrents on app startup, process death recovery, or device reboot.
     * Uses persisted .torrent + .fastresume files and never deletes partial data.
     */
    suspend fun recoverInterruptedTorrents() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val interrupted = torrentRepository.getTorrentsByStatuses(
                listOf(
                    TorrentStatus.FETCHING_METADATA,
                    TorrentStatus.CHECKING,
                    TorrentStatus.DOWNLOADING,
                    TorrentStatus.SEEDING
                )
            )
            if (interrupted.isEmpty()) {
                scheduleQueueLocked()
                return@withLock
            }
            for (item in interrupted) {
                torrentRepository.updateStatus(
                    item.id,
                    TorrentStatus.QUEUED,
                    "Restoring torrent after restart..."
                )
            }
            scheduleQueueLocked()
        }
    }

    suspend fun shutdownSafely() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val running = torrentRepository.getTorrentsByStatuses(
                listOf(
                    TorrentStatus.FETCHING_METADATA,
                    TorrentStatus.CHECKING,
                    TorrentStatus.DOWNLOADING,
                    TorrentStatus.SEEDING
                )
            )
            for (item in running) {
                backend.requestSaveResumeData(item.infoHash)
            }
            if (running.isNotEmpty()) {
                delay(400L)
            }
            monitorJob?.cancel()
            monitorJob = null
            liveTelemetryFlow.value = emptyMap()
            backend.stop()
        }
    }

    suspend fun scheduleQueue() = withContext(Dispatchers.IO) {
        mutex.withLock {
            scheduleQueueLocked()
        }
    }

    // --- Internal Queue Scheduling & Peer Optimization ---

    private suspend fun scheduleQueueLocked() {
        val appSettings = settingsDataStore.getCurrentSettings()
        val torrentSettings = appSettings.torrentSettings
        val maxActive = TorrentPeerLimits.sanitizeMaxActiveTorrents(torrentSettings.maxActiveTorrents)

        // Respect Wi-Fi-only policy for torrents just like HTTP downloads
        if (!networkMonitor.isDownloadAllowed(appSettings.wifiOnly)) {
            val running = torrentRepository.getTorrentsByStatuses(
                listOf(
                    TorrentStatus.FETCHING_METADATA,
                    TorrentStatus.CHECKING,
                    TorrentStatus.DOWNLOADING,
                    TorrentStatus.SEEDING
                )
            )
            for (item in running) {
                backend.pauseTorrent(item.infoHash)
                torrentRepository.updateStatus(
                    item.id,
                    TorrentStatus.QUEUED,
                    if (appSettings.wifiOnly) "Waiting for Wi-Fi connection" else "Waiting for network"
                )
            }
            notifyServiceIfNeeded()
            return
        }

        val runningDownloads = torrentRepository.getTorrentsByStatuses(
            listOf(TorrentStatus.FETCHING_METADATA, TorrentStatus.CHECKING, TorrentStatus.DOWNLOADING)
        )
        val queued = torrentRepository.getTorrentsByStatuses(listOf(TorrentStatus.QUEUED))

        val availableSlots = (maxActive - runningDownloads.size).coerceAtLeast(0)
        if (availableSlots > 0 && queued.isNotEmpty()) {
            ensureSessionStarted(torrentSettings)
            val toStart = queued.take(availableSlots)
            for (item in toStart) {
                val started = addOrActivateInBackend(item, item.allocatedMaxPeers)
                if (started) {
                    val nextStatus = if (item.files.isEmpty() && item.sourceType == TorrentSourceType.MAGNET) {
                        TorrentStatus.FETCHING_METADATA
                    } else {
                        TorrentStatus.DOWNLOADING
                    }
                    torrentRepository.updateStatus(item.id, nextStatus, null)
                } else {
                    torrentRepository.updateStatus(
                        item.id,
                        TorrentStatus.FAILED,
                        "Unable to initialize BitTorrent engine for this torrent."
                    )
                }
            }
        } else if (runningDownloads.isNotEmpty()) {
            ensureSessionStarted(torrentSettings)
            // Ensure handles exist if recovering
            for (item in runningDownloads) {
                if (backend.getTorrentStats(item.infoHash) == null) {
                    addOrActivateInBackend(item, item.allocatedMaxPeers)
                }
            }
        }

        rebalancePeerLimitsLocked(torrentSettings)
        ensureMonitorRunningIfActive()
        notifyServiceIfNeeded()
    }

    private fun addOrActivateInBackend(item: TorrentItem, maxConnections: Int): Boolean {
        val saveDir = storageManager.getTorrentWorkspaceDir(item.infoHash)
        val metaFile = item.torrentFilePath?.let { File(it) }?.takeIf { it.exists() }
            ?: storageManager.getTorrentMetaFile(item.infoHash).takeIf { it.exists() }
        val resumeFile = item.resumeDataPath?.let { File(it) }?.takeIf { it.exists() }
            ?: storageManager.getTorrentResumeFile(item.infoHash).takeIf { it.exists() }
        val magnet = if (item.sourceType == TorrentSourceType.MAGNET || item.sourceUri.startsWith("magnet:", ignoreCase = true)) {
            item.sourceUri
        } else {
            null
        }
        return backend.addTorrent(
            infoHash = item.infoHash,
            torrentFile = metaFile,
            magnetUri = magnet,
            saveDir = saveDir,
            resumeDataFile = resumeFile,
            selectedFileIndices = item.selectedFileIndices.takeIf { it.isNotEmpty() },
            totalFileCount = item.files.size,
            maxConnections = maxConnections,
            sequential = item.sequentialDownload,
            startPaused = false
        )
    }

    private fun ensureSessionStarted(settings: TorrentSettings) {
        if (!backend.isRunning) {
            val net = networkMonitor.networkState.value
            val initialMode = transportTuner.selectInitialMode(
                isWifi = net.isWifi,
                isCellular = net.isCellular,
                downstreamBandwidthKbps = net.downstreamBandwidthKbps
            )
            backend.applyMixedModeAlgorithm(initialMode)
            backend.start(settings, this)
        }
    }

    private suspend fun rebalancePeerLimits(settings: TorrentSettings) {
        mutex.withLock {
            rebalancePeerLimitsLocked(settings)
        }
    }

    private suspend fun rebalancePeerLimitsLocked(settings: TorrentSettings) {
        val active = torrentRepository.getTorrentsByStatuses(
            listOf(
                TorrentStatus.FETCHING_METADATA,
                TorrentStatus.CHECKING,
                TorrentStatus.DOWNLOADING,
                TorrentStatus.SEEDING
            )
        )
        if (active.isEmpty()) return

        val now = System.currentTimeMillis()
        val net = networkMonitor.networkState.value
        val isLowRam = isLowMemoryDevice()

        val snapshots = active.map { item ->
            val stats = backend.getTorrentStats(item.infoHash)
            val rollingSpeed = currentRollingSpeed(item.infoHash, stats?.downloadSpeedBytesPerSec ?: item.downloadSpeedBytesPerSec)
            TorrentSwarmSnapshot(
                infoHash = item.infoHash,
                availablePeers = stats?.listPeers ?: item.connectedPeers,
                seeders = stats?.seeders ?: item.seeders,
                connectedPeers = stats?.connectedPeers ?: item.connectedPeers,
                usefulActivePeers = stats?.usefulActivePeers ?: item.usefulActivePeers,
                stalledPeers = stats?.stalledPeers ?: item.stalledPeers,
                downloadSpeedBytesPerSec = stats?.downloadSpeedBytesPerSec ?: item.downloadSpeedBytesPerSec,
                rollingDownloadSpeedBytesPerSec = rollingSpeed,
                uploadSpeedBytesPerSec = stats?.uploadSpeedBytesPerSec ?: item.uploadSpeedBytesPerSec,
                previousDownloadSpeedBytesPerSec = previousSpeedByHash[item.infoHash] ?: 0L,
                previousRollingSpeedBytesPerSec = lastEvalRollingSpeedByHash[item.infoHash] ?: rollingSpeed,
                currentAllocatedPeers = item.allocatedMaxPeers,
                lastEvaluatedPeerLimit = lastEvalPeerLimitByHash[item.infoHash] ?: item.allocatedMaxPeers,
                priorityWeight = item.priority.weight,
                isCellularNetwork = net.isCellular,
                downstreamBandwidthKbps = net.downstreamBandwidthKbps,
                averagePeerRttMs = stats?.averagePeerRttMs ?: item.averagePeerRttMs,
                timedOutRequests = stats?.timedOutRequests ?: 0,
                diskBackpressurePeers = stats?.diskBackpressurePeers ?: 0,
                isLowMemoryDevice = isLowRam,
                recentConnectionErrors = countRecentFailures(item.infoHash, now),
                avgUsefulPeerSpeedBytesPerSec = stats?.avgUsefulPeerSpeedBytesPerSec ?: item.avgUsefulPeerSpeedBytesPerSec
            )
        }

        val plan = peerOptimizer.computeAllocationPlan(settings, snapshots)
        for ((hash, limit) in plan.perTorrentPeerLimits) {
            backend.setTorrentMaxConnections(hash, limit)
            lastEvalPeerLimitByHash[hash] = limit
        }
        lastPeerOptimizationMs = now
    }

    private fun ensureMonitorRunningIfActive() {
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch {
            while (isActive) {
                val stillActive = pollLiveMetricsOnce()
                if (!stillActive) {
                    liveTelemetryFlow.value = emptyMap()
                    notifyServiceIfNeeded()
                    break
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun pollLiveMetricsOnce(): Boolean {
        val appSettings = settingsDataStore.getCurrentSettings()
        val torrentSettings = appSettings.torrentSettings

        val running = torrentRepository.getTorrentsByStatuses(
            listOf(
                TorrentStatus.FETCHING_METADATA,
                TorrentStatus.CHECKING,
                TorrentStatus.DOWNLOADING,
                TorrentStatus.SEEDING
            )
        )
        if (running.isEmpty()) {
            return false
        }

        val now = System.currentTimeMillis()
        val shouldCheckpointResume = (now - lastResumeCheckpointMs) >= RESUME_CHECKPOINT_INTERVAL_MS
        if (shouldCheckpointResume) {
            lastResumeCheckpointMs = now
        }
        val shouldReevaluatePeers = (now - lastPeerOptimizationMs) >= PEER_OPTIMIZATION_INTERVAL_MS ||
            torrentSettings.peerMode == com.turbo.download.torrent.model.TorrentPeerMode.MANUAL

        val net = networkMonitor.networkState.value
        val isLowRam = isLowMemoryDevice()

        val snapshots = mutableListOf<TorrentSwarmSnapshot>()
        val statsMap = HashMap<String, com.turbo.download.torrent.model.TorrentLiveStats>()
        val rollingSpeedMap = HashMap<String, Long>()

        var aggregateTcpPeers = 0
        var aggregateUtpPeers = 0
        var aggregateUsefulPeers = 0
        var aggregateRttWeighted = 0L
        var aggregateRttWeight = 0
        var aggregateTimedOut = 0
        var aggregateRecentErrors = 0
        var aggregateRollingSpeed = 0L
        var aggregatePrevRollingSpeed = 0L
        var aggregateUsefulSpeedWeighted = 0L

        for (item in running) {
            val stats = backend.getTorrentStats(item.infoHash) ?: continue
            statsMap[item.infoHash] = stats
            val rollingSpeed = recordSpeedSampleAndAverage(item.infoHash, stats.downloadSpeedBytesPerSec)
            rollingSpeedMap[item.infoHash] = rollingSpeed
            val prevPeak = peakSpeedByHash[item.infoHash] ?: 0L
            if (stats.downloadSpeedBytesPerSec > prevPeak) {
                peakSpeedByHash[item.infoHash] = stats.downloadSpeedBytesPerSec
            }

            if (shouldReevaluatePeers) {
                val recentErr = countRecentFailures(item.infoHash, now)
                val prevRolling = lastEvalRollingSpeedByHash[item.infoHash] ?: rollingSpeed
                aggregateTcpPeers += stats.tcpPeers
                aggregateUtpPeers += stats.utpPeers
                aggregateUsefulPeers += stats.usefulActivePeers
                if (stats.averagePeerRttMs > 0 && stats.connectedPeers > 0) {
                    aggregateRttWeighted += stats.averagePeerRttMs.toLong() * stats.connectedPeers
                    aggregateRttWeight += stats.connectedPeers
                }
                aggregateTimedOut += stats.timedOutRequests
                aggregateRecentErrors += recentErr
                aggregateRollingSpeed += rollingSpeed
                aggregatePrevRollingSpeed += prevRolling
                aggregateUsefulSpeedWeighted += stats.avgUsefulPeerSpeedBytesPerSec * stats.usefulActivePeers

                snapshots.add(
                    TorrentSwarmSnapshot(
                        infoHash = item.infoHash,
                        availablePeers = stats.listPeers,
                        seeders = stats.seeders,
                        connectedPeers = stats.connectedPeers,
                        usefulActivePeers = stats.usefulActivePeers,
                        stalledPeers = stats.stalledPeers,
                        downloadSpeedBytesPerSec = stats.downloadSpeedBytesPerSec,
                        rollingDownloadSpeedBytesPerSec = rollingSpeed,
                        uploadSpeedBytesPerSec = stats.uploadSpeedBytesPerSec,
                        previousDownloadSpeedBytesPerSec = previousSpeedByHash[item.infoHash] ?: 0L,
                        previousRollingSpeedBytesPerSec = prevRolling,
                        currentAllocatedPeers = item.allocatedMaxPeers,
                        lastEvaluatedPeerLimit = lastEvalPeerLimitByHash[item.infoHash] ?: item.allocatedMaxPeers,
                        priorityWeight = item.priority.weight,
                        isCellularNetwork = net.isCellular,
                        downstreamBandwidthKbps = net.downstreamBandwidthKbps,
                        averagePeerRttMs = stats.averagePeerRttMs,
                        timedOutRequests = stats.timedOutRequests,
                        diskBackpressurePeers = stats.diskBackpressurePeers,
                        isLowMemoryDevice = isLowRam,
                        recentConnectionErrors = recentErr,
                        avgUsefulPeerSpeedBytesPerSec = stats.avgUsefulPeerSpeedBytesPerSec
                    )
                )
            }
        }

        val plan = if (shouldReevaluatePeers && snapshots.isNotEmpty()) {
            lastPeerOptimizationMs = now
            // Never automatically mutate transport settings while a benchmark recording is active
            if (!benchmarkRecordingActive) {
                val mixedDecision = transportTuner.evaluate(
                    sample = TransportTelemetrySample(
                        isWifi = net.isWifi,
                        isCellular = net.isCellular,
                        downstreamBandwidthKbps = net.downstreamBandwidthKbps,
                        tcpPeers = aggregateTcpPeers,
                        utpPeers = aggregateUtpPeers,
                        usefulActivePeers = aggregateUsefulPeers,
                        averagePeerRttMs = if (aggregateRttWeight > 0) (aggregateRttWeighted / aggregateRttWeight).toInt() else 0,
                        timedOutRequests = aggregateTimedOut,
                        recentConnectionErrors = aggregateRecentErrors,
                        rollingDownloadSpeedBytesPerSec = aggregateRollingSpeed,
                        previousRollingSpeedBytesPerSec = aggregatePrevRollingSpeed,
                        avgUsefulPeerSpeedBytesPerSec = if (aggregateUsefulPeers > 0) aggregateUsefulSpeedWeighted / aggregateUsefulPeers else 0L
                    ),
                    nowMs = now
                )
                if (mixedDecision.changed) {
                    backend.applyMixedModeAlgorithm(mixedDecision.selectedMode)
                }
            }
            peerOptimizer.computeAllocationPlan(torrentSettings, snapshots)
        } else {
            null
        }

        val updatedOverlays = HashMap<String, LiveTelemetryOverlay>(running.size)

        for (item in running) {
            val stats = statsMap[item.infoHash] ?: continue
            val rollingSpeed = rollingSpeedMap[item.infoHash] ?: stats.downloadSpeedBytesPerSec
            val peakSpeed = peakSpeedByHash[item.infoHash] ?: stats.downloadSpeedBytesPerSec
            val allocatedPeers = plan?.perTorrentPeerLimits?.get(item.infoHash) ?: item.allocatedMaxPeers
            if (plan != null) {
                lastEvalPeerLimitByHash[item.infoHash] = item.allocatedMaxPeers
                lastEvalRollingSpeedByHash[item.infoHash] = rollingSpeed
                backend.setTorrentMaxConnections(item.infoHash, allocatedPeers)
            }

            previousSpeedByHash[item.infoHash] = stats.downloadSpeedBytesPerSec

            val totalWanted = stats.totalWantedBytes.takeIf { it > 0L } ?: item.effectiveTotalBytes
            val remaining = (totalWanted - stats.downloadedBytes).coerceAtLeast(0L)
            val eta = if (!stats.isFinished) {
                peerOptimizer.computeRollingEtaSeconds(remaining, rollingSpeed)
            } else {
                null
            }

            val nextStatus = when {
                !stats.errorMessage.isNullOrBlank() -> TorrentStatus.FAILED
                stats.isChecking -> TorrentStatus.CHECKING
                !stats.hasMetadata -> TorrentStatus.FETCHING_METADATA
                stats.isFinished -> {
                    if (torrentSettings.seedingEnabled && !torrentSettings.pauseSeedingAfterCompletion) {
                        TorrentStatus.SEEDING
                    } else {
                        TorrentStatus.COMPLETED
                    }
                }
                stats.isPaused -> TorrentStatus.PAUSED
                else -> TorrentStatus.DOWNLOADING
            }

            // Proactive tracker + DHT + LSD refresh if swarm is starved of useful peers
            if (nextStatus == TorrentStatus.DOWNLOADING || nextStatus == TorrentStatus.FETCHING_METADATA) {
                val peerStarved = stats.usefulActivePeers == 0 ||
                    stats.connectedPeers < minOf(6, allocatedPeers)
                if (peerStarved) {
                    val starvedSince = lowPeerSinceMsByHash.putIfAbsent(item.infoHash, now) ?: now
                    val lastReannounce = lastReannounceMsByHash[item.infoHash] ?: 0L
                    if ((now - starvedSince) >= STALLED_REANNOUNCE_THRESHOLD_MS &&
                        (now - lastReannounce) >= REANNOUNCE_COOLDOWN_MS
                    ) {
                        lastReannounceMsByHash[item.infoHash] = now
                        backend.reannounceTorrent(item.infoHash)
                    }
                } else {
                    lowPeerSinceMsByHash.remove(item.infoHash)
                }
            }

            val prevWrittenBytes = lastDownloadedBytesByHash.put(item.infoHash, stats.downloadedBytes)
            val prevWrittenTs = lastDownloadedTsMsByHash.put(item.infoHash, now)
            val realDiskWriteBytesPerSec = if (prevWrittenBytes != null && prevWrittenTs != null && now > prevWrittenTs) {
                val deltaBytes = (stats.downloadedBytes - prevWrittenBytes).coerceAtLeast(0L)
                (deltaBytes * 1000L) / (now - prevWrittenTs)
            } else {
                0L
            }

            val effectiveProgress = if (stats.isFinished) 1f else stats.progress
            updatedOverlays[item.infoHash] = LiveTelemetryOverlay(
                downloadedBytes = stats.downloadedBytes,
                uploadedBytes = stats.uploadedBytes,
                selectedBytes = totalWanted,
                progress = effectiveProgress,
                downloadSpeedBytesPerSec = stats.downloadSpeedBytesPerSec,
                rollingDownloadSpeedBytesPerSec = rollingSpeed,
                peakDownloadSpeedBytesPerSec = peakSpeed,
                uploadSpeedBytesPerSec = stats.uploadSpeedBytesPerSec,
                connectedPeers = stats.connectedPeers,
                usefulActivePeers = stats.usefulActivePeers,
                stalledPeers = stats.stalledPeers,
                avgUsefulPeerSpeedBytesPerSec = stats.avgUsefulPeerSpeedBytesPerSec,
                averagePeerRttMs = stats.averagePeerRttMs,
                timedOutRequests = stats.timedOutRequests,
                diskWriteBytesPerSec = realDiskWriteBytesPerSec,
                pendingDiskBytes = stats.pendingDiskBytes,
                peerConnectionFailures = stats.peerConnectionFailures,
                activeMixedMode = backend.getActiveMixedMode(),
                seeders = stats.seeders,
                leechers = stats.leechers,
                etaSeconds = eta,
                allocatedMaxPeers = allocatedPeers,
                status = nextStatus
            )

            // Throttle Room SQLite writes to every 5s unless status, error, or peer allocation changed
            val lastPersist = lastDbPersistMsByHash[item.infoHash] ?: 0L
            val mustPersistNow = nextStatus != item.status ||
                allocatedPeers != item.allocatedMaxPeers ||
                !stats.errorMessage.isNullOrBlank() ||
                stats.isFinished ||
                (now - lastPersist) >= DB_PERSIST_INTERVAL_MS

            if (mustPersistNow) {
                lastDbPersistMsByHash[item.infoHash] = now
                val updatedFiles = if (stats.fileDownloadedBytes.isNotEmpty() && item.files.isNotEmpty()) {
                    item.files.map { f ->
                        val done = stats.fileDownloadedBytes.getOrNull(f.index) ?: f.downloadedBytes
                        f.copy(downloadedBytes = done.coerceIn(0L, f.sizeBytes))
                    }
                } else {
                    item.files
                }
                torrentRepository.updateProgressAndMetrics(
                    id = item.id,
                    downloadedBytes = stats.downloadedBytes,
                    uploadedBytes = stats.uploadedBytes,
                    selectedBytes = totalWanted,
                    progress = effectiveProgress,
                    downloadSpeed = stats.downloadSpeedBytesPerSec,
                    uploadSpeed = stats.uploadSpeedBytesPerSec,
                    connectedPeers = stats.connectedPeers,
                    seeders = stats.seeders,
                    leechers = stats.leechers,
                    etaSeconds = eta,
                    allocatedMaxPeers = allocatedPeers,
                    files = updatedFiles,
                    status = nextStatus,
                    errorMessage = stats.errorMessage
                )
            }

            if (stats.isFinished && exportedHashes.add(item.infoHash)) {
                scope.launch {
                    handleTorrentCompletedExport(item.id, torrentSettings)
                }
            }

            if (shouldCheckpointResume && !stats.isPaused) {
                backend.requestSaveResumeData(item.infoHash)
            }
        }

        liveTelemetryFlow.value = updatedOverlays
        return true
    }

    private fun recordSpeedSampleAndAverage(infoHash: String, speedBytesPerSec: Long): Long {
        val window = speedWindowByHash.computeIfAbsent(infoHash) { ArrayDeque(ROLLING_SPEED_WINDOW_SAMPLES + 1) }
        synchronized(window) {
            if (window.size >= ROLLING_SPEED_WINDOW_SAMPLES) {
                window.removeFirst()
            }
            window.addLast(speedBytesPerSec.coerceAtLeast(0L))
            return peerOptimizer.computeRollingAverageSpeed(window)
        }
    }

    private fun currentRollingSpeed(infoHash: String, fallbackSpeed: Long): Long {
        val window = speedWindowByHash[infoHash] ?: return fallbackSpeed
        synchronized(window) {
            return if (window.isEmpty()) fallbackSpeed else peerOptimizer.computeRollingAverageSpeed(window)
        }
    }

    private fun recordFailureTimestamp(infoHash: String, nowMs: Long) {
        val deque = recentFailureTimestampsByHash.computeIfAbsent(infoHash) { ArrayDeque() }
        synchronized(deque) {
            deque.addLast(nowMs)
            val cutoff = nowMs - RECENT_FAILURE_WINDOW_MS
            while (deque.isNotEmpty() && (deque.peekFirst() ?: Long.MAX_VALUE) < cutoff) {
                deque.removeFirst()
            }
        }
    }

    private fun countRecentFailures(infoHash: String, nowMs: Long): Int {
        val deque = recentFailureTimestampsByHash[infoHash] ?: return 0
        synchronized(deque) {
            val cutoff = nowMs - RECENT_FAILURE_WINDOW_MS
            while (deque.isNotEmpty() && (deque.peekFirst() ?: Long.MAX_VALUE) < cutoff) {
                deque.removeFirst()
            }
            return deque.size
        }
    }

    private fun clearLiveTelemetry(infoHash: String) {
        liveTelemetryFlow.update { current -> current - infoHash }
        lowPeerSinceMsByHash.remove(infoHash)
        lastDbPersistMsByHash.remove(infoHash)
        lastDownloadedBytesByHash.remove(infoHash)
        lastDownloadedTsMsByHash.remove(infoHash)
    }

    private fun clearAllTrackingForHash(infoHash: String) {
        clearLiveTelemetry(infoHash)
        previousSpeedByHash.remove(infoHash)
        peakSpeedByHash.remove(infoHash)
        speedWindowByHash.remove(infoHash)
        lastEvalRollingSpeedByHash.remove(infoHash)
        lastEvalPeerLimitByHash.remove(infoHash)
        lastReannounceMsByHash.remove(infoHash)
        recentFailureTimestampsByHash.remove(infoHash)
    }

    private suspend fun handleTorrentCompletedExport(torrentId: Long, settings: TorrentSettings) {
        val item = torrentRepository.getTorrentById(torrentId) ?: return
        val workspaceDir = storageManager.getTorrentWorkspaceDir(item.infoHash)
        val selectedRelPaths = item.files
            .filter { it.selected }
            .map { it.relativePath }

        val exported = runCatching {
            storageManager.exportCompletedTorrentFiles(
                workspaceDir = workspaceDir,
                torrentName = item.name,
                selectedRelativePaths = selectedRelPaths,
                isMultiFile = item.files.size > 1,
                customTreeUri = item.customDestinationTreeUri
            )
        }.getOrElse { err ->
            Log.w(TAG, "Torrent export warning for ${item.name}", err)
            emptyList()
        }

        val primaryExport = exported.firstOrNull()
        if (primaryExport != null) {
            torrentRepository.updateDestination(
                id = item.id,
                destinationUri = primaryExport.destinationUri,
                destinationPath = primaryExport.destinationLabel
            )
            // Register exported files in File Manager catalog via DownloadRepository completed records
            for (fileResult in exported) {
                runCatching {
                    val mime = guessMime(fileResult.finalFilename)
                    downloadRepository.createDownload(
                        com.turbo.download.domain.model.DownloadItem(
                            url = "torrent://${item.infoHash}/${fileResult.finalFilename}",
                            filename = fileResult.finalFilename,
                            mimeType = mime,
                            totalBytes = fileResult.byteCount,
                            downloadedBytes = fileResult.byteCount,
                            status = DownloadStatus.COMPLETED,
                            destinationUri = fileResult.destinationUri,
                            customDestinationTreeUri = item.customDestinationTreeUri,
                            sourcePlatform = "BitTorrent (${item.sourceApp})",
                            mediaType = com.turbo.download.media.MediaInspector.classifyMediaType(
                                fileResult.finalFilename,
                                mime
                            )
                        )
                    )
                }
            }
        }

        if (!settings.seedingEnabled || settings.pauseSeedingAfterCompletion) {
            backend.pauseTorrent(item.infoHash)
            torrentRepository.updateStatus(item.id, TorrentStatus.COMPLETED, null)
            scheduleQueue()
        }
    }

    // --- TorrentEngineListener Callbacks ---

    override fun onResumeDataReady(infoHash: String, resumeBytes: ByteArray) {
        scope.launch {
            runCatching {
                val file = storageManager.getTorrentResumeFile(infoHash)
                file.writeBytes(resumeBytes)
                torrentRepository.getTorrentByInfoHash(infoHash)?.let { item ->
                    torrentRepository.updateResumeDataPath(item.id, file.absolutePath)
                }
            }
        }
    }

    override fun onMetadataReceived(infoHash: String, torrentBytes: ByteArray) {
        scope.launch {
            runCatching {
                val parsed = TorrentMetadataParser.parseTorrentBytes(torrentBytes)
                val metaFile = storageManager.getTorrentMetaFile(infoHash).apply {
                    writeBytes(torrentBytes)
                }
                val item = torrentRepository.getTorrentByInfoHash(infoHash) ?: return@launch
                val selectedSet = if (item.selectedFileIndices.isNotEmpty()) {
                    item.selectedFileIndices
                } else {
                    parsed.files.map { it.index }.toSet()
                }
                val files = parsed.files.map { f -> f.copy(selected = f.index in selectedSet) }
                val selectedBytes = files.filter { it.selected }.sumOf { it.sizeBytes }

                torrentRepository.updateMetadata(
                    id = item.id,
                    name = parsed.name.ifBlank { item.name },
                    totalBytes = parsed.totalSizeBytes,
                    selectedBytes = selectedBytes,
                    files = files,
                    selectedIndices = selectedSet,
                    trackers = (item.trackers + parsed.trackers).distinct(),
                    torrentFilePath = metaFile.absolutePath
                )
                backend.setFileSelection(infoHash, selectedSet, files.size)
            }
        }
    }

    override fun onTorrentFinished(infoHash: String) {
        scope.launch {
            val item = torrentRepository.getTorrentByInfoHash(infoHash) ?: return@launch
            val settings = settingsDataStore.getCurrentSettings().torrentSettings
            if (exportedHashes.add(infoHash.lowercase())) {
                handleTorrentCompletedExport(item.id, settings)
            }
        }
    }

    override fun onTorrentError(infoHash: String, message: String) {
        scope.launch {
            val hash = infoHash.lowercase()
            recordFailureTimestamp(hash, System.currentTimeMillis())
            clearLiveTelemetry(hash)
            torrentRepository.getTorrentByInfoHash(hash)?.let { item ->
                torrentRepository.updateStatus(item.id, TorrentStatus.FAILED, message)
            }
            scheduleQueue()
        }
    }

    override fun onPeerConnectionFailure(infoHash: String, reason: String) {
        recordFailureTimestamp(infoHash.lowercase(), System.currentTimeMillis())
    }

    private suspend fun notifyServiceIfNeeded() {
        onActiveTorrentsChanged(hasPendingOrActiveTorrents())
    }

    private fun isLowMemoryDevice(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
    }

    private fun readBoundedBytes(ctx: Context, uri: Uri): ByteArray {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw TorrentParseException("Unable to open selected .torrent file. Grant read access and try again.")
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_REMOTE_TORRENT_BYTES) {
                    throw TorrentParseException("Torrent file exceeds maximum allowed size (16 MB).")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun guessMime(filename: String): String {
        return when (filename.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "iso" -> "application/x-iso9660-image"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
    }
}
