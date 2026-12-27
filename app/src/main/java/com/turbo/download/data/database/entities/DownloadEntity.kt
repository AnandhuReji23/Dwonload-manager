package com.turbo.download.data.database.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadStatus

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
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
    val priority: Int = 1,
    val queueOrder: Long = createdAt,
    val sourcePlatform: String = "Direct",
    val mediaType: String = "FILE",
    val selectedQuality: String? = null,
    val resolution: String? = null,
    val videoCodec: String? = null,
    val audioFormat: String? = null,
    val audioBitrateKbps: Int? = null,
    val sampleRateHz: Int? = null
)
