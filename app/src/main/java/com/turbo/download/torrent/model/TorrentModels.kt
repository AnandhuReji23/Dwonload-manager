package com.turbo.download.torrent.model

import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.storage.DownloadLocationConfig

enum class TorrentPeerMode {
    AUTO,
    MANUAL
}

enum class TorrentSourceType {
    TORRENT_FILE,
    MAGNET
}

enum class TorrentStatus(val label: String) {
    QUEUED("Queued"),
    FETCHING_METADATA("Fetching Metadata"),
    CHECKING("Verifying"),
    DOWNLOADING("Downloading"),
    SEEDING("Seeding"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    STOPPED("Stopped"),
    FAILED("Failed");

    val isActive: Boolean
        get() = this == QUEUED || this == FETCHING_METADATA || this == CHECKING ||
            this == DOWNLOADING || this == SEEDING

    val isRunning: Boolean
        get() = this == FETCHING_METADATA || this == CHECKING ||
            this == DOWNLOADING || this == SEEDING

    val isTransferring: Boolean
        get() = this == DOWNLOADING || this == SEEDING
}

object TorrentPeerLimits {
    const val MIN_PEERS_PER_TORRENT = 5
    const val MAX_PEERS_PER_TORRENT = 36
    val SUPPORTED_MANUAL_PEER_COUNTS = listOf(5, 6, 10, 18, 32, 36)

    const val MIN_GLOBAL_PEER_LIMIT = 20
    const val DEFAULT_GLOBAL_PEER_LIMIT = 50
    const val MAX_GLOBAL_PEER_LIMIT = 150

    const val MIN_ACTIVE_TORRENTS = 1
    const val DEFAULT_ACTIVE_TORRENTS = 3
    const val MAX_ACTIVE_TORRENTS = 5

    fun sanitizeManualPeerCount(value: Int): Int {
        return if (value in SUPPORTED_MANUAL_PEER_COUNTS) value else 18
    }

    fun sanitizeGlobalPeerLimit(value: Int): Int {
        return value.coerceIn(MIN_GLOBAL_PEER_LIMIT, MAX_GLOBAL_PEER_LIMIT)
    }

    fun sanitizeMaxActiveTorrents(value: Int): Int {
        return value.coerceIn(MIN_ACTIVE_TORRENTS, MAX_ACTIVE_TORRENTS)
    }
}

data class TorrentSettings(
    val peerMode: TorrentPeerMode = TorrentPeerMode.AUTO,
    val manualMaxPeersPerTorrent: Int = 18,
    val maxActiveTorrents: Int = TorrentPeerLimits.DEFAULT_ACTIVE_TORRENTS,
    val globalPeerLimit: Int = TorrentPeerLimits.DEFAULT_GLOBAL_PEER_LIMIT,
    /** Bytes per second; 0 means Unlimited */
    val downloadSpeedLimitBytesPerSec: Long = 0L,
    /** Bytes per second; 0 means Unlimited */
    val uploadSpeedLimitBytesPerSec: Long = 0L,
    val seedingEnabled: Boolean = true,
    val pauseSeedingAfterCompletion: Boolean = false,
    val sequentialDownloadDefault: Boolean = false,
    val defaultPriority: DownloadPriority = DownloadPriority.NORMAL
)

data class TorrentFileEntry(
    val index: Int,
    val relativePath: String,
    val sizeBytes: Long,
    val downloadedBytes: Long = 0L,
    val selected: Boolean = true
) {
    val displayName: String
        get() = relativePath.substringAfterLast('/')

    val progressFraction: Float
        get() = if (sizeBytes > 0L) (downloadedBytes.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ParsedTorrentMetadata(
    val infoHash: String,
    val name: String,
    val totalSizeBytes: Long,
    val pieceLength: Long,
    val pieceCount: Int,
    val files: List<TorrentFileEntry>,
    val trackers: List<String>,
    val comment: String? = null,
    val createdBy: String? = null,
    val isPrivate: Boolean = false,
    val isMagnetPendingMetadata: Boolean = false,
    val magnetUri: String? = null,
    val rawTorrentBytes: ByteArray? = null,
    val knownSeeders: Int? = null,
    val knownPeers: Int? = null
) {
    val isMultiFile: Boolean
        get() = files.size > 1
}

enum class TorrentMixedMode(val label: String) {
    PREFER_TCP("Prefer TCP"),
    PEER_PROPORTIONAL("Peer Proportional")
}

data class TorrentLiveStats(
    val infoHash: String,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val totalWantedBytes: Long,
    val progress: Float,
    val downloadSpeedBytesPerSec: Long,
    val uploadSpeedBytesPerSec: Long,
    val rollingDownloadSpeedBytesPerSec: Long = downloadSpeedBytesPerSec,
    /** Established active peer connections (never discovered peer list size) */
    val connectedPeers: Int,
    /** Connected peers currently delivering real payload throughput (>= 1 KB/s) */
    val usefulActivePeers: Int = 0,
    /** Connected peers currently choked/snubbed/idle (< 1 KB/s) */
    val stalledPeers: Int = 0,
    val seeders: Int,
    val leechers: Int,
    /** Known swarm candidates from trackers/DHT/PEX (kept separate from connectedPeers) */
    val listPeers: Int,
    /** Real connection/handshake/timeout failure count reported by libtorrent alerts */
    val peerConnectionFailures: Int = 0,
    /** Real average payload throughput across useful active peers (bytes/sec) */
    val avgUsefulPeerSpeedBytesPerSec: Long = 0L,
    /** Real average round-trip latency across connected peers (ms) */
    val averagePeerRttMs: Int = 0,
    /** Real count of currently timed-out block requests across connected peers */
    val timedOutRequests: Int = 0,
    /** Real connected TCP vs uTP transport peer counts */
    val tcpPeers: Int = 0,
    val utpPeers: Int = 0,
    /** Connected peers currently throttled by disk I/O backpressure (bw_disk) */
    val diskBackpressurePeers: Int = 0,
    /** Total bytes currently queued awaiting disk I/O across connected peers */
    val pendingDiskBytes: Long = 0L,
    val activeMixedMode: TorrentMixedMode = TorrentMixedMode.PREFER_TCP,
    val isFinished: Boolean,
    val isPaused: Boolean,
    val isChecking: Boolean,
    val hasMetadata: Boolean,
    val errorMessage: String? = null,
    val fileDownloadedBytes: LongArray = LongArray(0)
)

data class TorrentItem(
    val id: Long = 0L,
    val infoHash: String,
    val name: String,
    val sourceUri: String,
    val sourceType: TorrentSourceType = TorrentSourceType.TORRENT_FILE,
    val torrentFilePath: String? = null,
    val destinationUri: String? = null,
    val destinationPath: String = DownloadLocationConfig.DEFAULT_LOCATION_PATH,
    val customDestinationTreeUri: String? = null,
    val totalBytes: Long = 0L,
    val selectedBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val uploadedBytes: Long = 0L,
    val progress: Float = 0f,
    val downloadSpeedBytesPerSec: Long = 0L,
    val uploadSpeedBytesPerSec: Long = 0L,
    val rollingDownloadSpeedBytesPerSec: Long = 0L,
    val peakDownloadSpeedBytesPerSec: Long = 0L,
    /** Established active peer connections only (distinct from discovered swarm peers) */
    val connectedPeers: Int = 0,
    val usefulActivePeers: Int = 0,
    val stalledPeers: Int = 0,
    val avgUsefulPeerSpeedBytesPerSec: Long = 0L,
    val averagePeerRttMs: Int = 0,
    val timedOutRequests: Int = 0,
    val diskWriteBytesPerSec: Long = 0L,
    val pendingDiskBytes: Long = 0L,
    val peerConnectionFailures: Int = 0,
    val activeMixedMode: TorrentMixedMode = TorrentMixedMode.PREFER_TCP,
    val seeders: Int = 0,
    val leechers: Int = 0,
    val etaSeconds: Long? = null,
    val status: TorrentStatus = TorrentStatus.QUEUED,
    val files: List<TorrentFileEntry> = emptyList(),
    val selectedFileIndices: Set<Int> = emptySet(),
    val trackers: List<String> = emptyList(),
    val priority: DownloadPriority = DownloadPriority.NORMAL,
    val queueOrder: Long = System.currentTimeMillis(),
    val sequentialDownload: Boolean = false,
    val allocatedMaxPeers: Int = 18,
    val resumeDataPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val errorMessage: String? = null,
    val sourceApp: String = "Manual"
) {
    val effectiveTotalBytes: Long
        get() = if (selectedBytes > 0L) selectedBytes else totalBytes

    val progressPercent: Int
        get() = when (status) {
            TorrentStatus.COMPLETED, TorrentStatus.SEEDING -> 100
            else -> (progress * 100f).toInt().coerceIn(0, 100)
        }
}
