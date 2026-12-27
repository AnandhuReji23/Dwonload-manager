package com.turbo.download.data.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "torrents",
    indices = [Index(value = ["infoHash"], unique = true)]
)
data class TorrentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val infoHash: String,
    val name: String,
    val sourceUri: String,
    val sourceType: String,
    val torrentFilePath: String?,
    val destinationUri: String?,
    val destinationPath: String,
    val customDestinationTreeUri: String?,
    val totalBytes: Long,
    val selectedBytes: Long,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val progress: Float,
    val downloadSpeedBytesPerSec: Long,
    val uploadSpeedBytesPerSec: Long,
    val connectedPeers: Int,
    val seeders: Int,
    val leechers: Int,
    val etaSeconds: Long?,
    val status: String,
    val filesSerialized: String,
    val selectedFilesCsv: String,
    val trackersCsv: String,
    val priority: Int,
    val queueOrder: Long,
    val sequentialDownload: Boolean,
    val allocatedMaxPeers: Int,
    val resumeDataPath: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val errorMessage: String?,
    val sourceApp: String
)
