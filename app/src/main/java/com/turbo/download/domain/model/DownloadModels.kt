package com.turbo.download.domain.model

import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StoragePermissionStatus
import com.turbo.download.torrent.model.TorrentSettings

enum class DownloadStatus {
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    PAUSED,
    ASSEMBLING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == QUEUED || this == CONNECTING || this == DOWNLOADING || this == ASSEMBLING || this == VERIFYING

    val isRunning: Boolean
        get() = this == CONNECTING || this == DOWNLOADING || this == ASSEMBLING || this == VERIFYING
}

enum class SegmentStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class ConnectionMode {
    DYNAMIC,
    MANUAL
}

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class DownloadPriority(val weight: Int, val label: String) {
    LOW(0, "Low"),
    NORMAL(1, "Normal"),
    HIGH(2, "High");

    companion object {
        fun fromWeight(weight: Int): DownloadPriority =
            entries.firstOrNull { it.weight == weight } ?: NORMAL
    }
}

enum class DownloadMediaType(val label: String) {
    FILE("File"),
    VIDEO("Video"),
    AUDIO("Audio")
}

object ConnectionLimits {
    const val MIN_CONNECTIONS = 1
    const val MAX_CONNECTIONS_PER_FILE = 32
    const val GLOBAL_MAX_CONNECTIONS = 64
    val SUPPORTED_MANUAL_COUNTS = listOf(1, 2, 4, 8, 10, 16, 24, 32)

    fun sanitizeManualCount(value: Int): Int {
        return if (value in SUPPORTED_MANUAL_COUNTS) value else 8
    }
}

data class DownloadSegment(
    val id: Long = 0L,
    val downloadId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val status: SegmentStatus = SegmentStatus.PENDING,
    val retryCount: Int = 0,
    val lastError: String? = null
) {
    val totalBytes: Long
        get() = if (endByte >= startByte && endByte >= 0L) (endByte - startByte + 1L) else -1L

    val nextByteOffset: Long
        get() = startByte + downloadedBytes

    val remainingBytes: Long
        get() = if (totalBytes > 0L) (totalBytes - downloadedBytes).coerceAtLeast(0L) else -1L

    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class LiveDownloadMetrics(
    val downloadId: Long,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val currentSpeedBytesPerSec: Long,
    val averageSpeedBytesPerSec: Long,
    val elapsedMs: Long,
    val etaSeconds: Long?,
    val activeConnections: Int
)

data class DownloadItem(
    val id: Long = 0L,
    val url: String,
    val filename: String,
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val destinationUri: String? = null,
    val tempFilePath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val elapsedMs: Long = 0L,
    val etag: String? = null,
    val lastModified: String? = null,
    val errorMessage: String? = null,
    val connectionMode: ConnectionMode = ConnectionMode.DYNAMIC,
    val actualConnectionCount: Int = 1,
    val supportsRange: Boolean = false,
    val expectedSha256: String? = null,
    val verifiedSha256: String? = null,
    val customDestinationTreeUri: String? = null,
    val priority: DownloadPriority = DownloadPriority.NORMAL,
    val queueOrder: Long = createdAt,
    val sourcePlatform: String = "Direct",
    val mediaType: DownloadMediaType = DownloadMediaType.FILE,
    val selectedQuality: String? = null,
    val resolution: String? = null,
    val videoCodec: String? = null,
    val audioFormat: String? = null,
    val audioBitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val currentSpeedBytesPerSec: Long = 0L,
    val averageSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val segments: List<DownloadSegment> = emptyList()
) {
    val remainingBytes: Long
        get() = if (totalBytes > 0L) (totalBytes - downloadedBytes).coerceAtLeast(0L) else -1L

    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

data class AppSettings(
    val connectionMode: ConnectionMode = ConnectionMode.DYNAMIC,
    val manualConnectionCount: Int = 8,
    val maximumActiveDownloads: Int = 3,
    val wifiOnly: Boolean = false,
    val notificationEnabled: Boolean = true,
    val destinationType: DestinationType = DestinationType.DEFAULT_DOWNLOADS,
    val downloadLocation: String = DownloadLocationConfig.DEFAULT_LOCATION_PATH,
    val customFolderDisplayName: String? = null,
    val customTreeUri: String? = null,
    val storagePermissionStatus: StoragePermissionStatus = StoragePermissionStatus.NOT_REQUIRED,
    val alwaysConfirmBeforeDownload: Boolean = true,
    val dynamicOptimizationEnabled: Boolean = true,
    val preferredVideoQuality: String = "Highest Available",
    val preferredAudioFormat: String = "Original / Best Available",
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val torrentSettings: TorrentSettings = TorrentSettings()
)

data class RemoteFileMetadata(
    val originalUrl: String,
    val resolvedUrl: String,
    val filename: String,
    val mimeType: String,
    val contentLength: Long,
    val supportsRange: Boolean,
    val etag: String?,
    val lastModified: String?,
    val statusCode: Int,
    val errorMessage: String? = null
)

data class DownloadedFileItem(
    val downloadId: Long?,
    val name: String,
    val uriString: String,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModified: Long,
    val locationLabel: String,
    val isLocalFile: Boolean
)
