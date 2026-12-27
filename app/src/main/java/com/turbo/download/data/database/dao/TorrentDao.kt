package com.turbo.download.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.turbo.download.data.database.entities.TorrentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TorrentDao {

    @Query("SELECT * FROM torrents ORDER BY priority DESC, queueOrder ASC, createdAt DESC")
    fun observeAll(): Flow<List<TorrentEntity>>

    @Query("SELECT * FROM torrents WHERE id = :id")
    fun observeById(id: Long): Flow<TorrentEntity?>

    @Query("SELECT * FROM torrents WHERE id = :id")
    suspend fun getById(id: Long): TorrentEntity?

    @Query("SELECT * FROM torrents WHERE LOWER(infoHash) = LOWER(:infoHash) LIMIT 1")
    suspend fun getByInfoHash(infoHash: String): TorrentEntity?

    @Query("SELECT * FROM torrents ORDER BY priority DESC, queueOrder ASC, createdAt DESC")
    suspend fun getAll(): List<TorrentEntity>

    @Query("SELECT * FROM torrents WHERE status IN (:statuses) ORDER BY priority DESC, queueOrder ASC")
    suspend fun getByStatuses(statuses: List<String>): List<TorrentEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TorrentEntity): Long

    @Query(
        """
        UPDATE torrents SET
            status = :status,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateStatus(id: Long, status: String, errorMessage: String?, updatedAt: Long)

    @Query(
        """
        UPDATE torrents SET
            downloadedBytes = :downloadedBytes,
            uploadedBytes = :uploadedBytes,
            selectedBytes = :selectedBytes,
            progress = :progress,
            downloadSpeedBytesPerSec = :downloadSpeed,
            uploadSpeedBytesPerSec = :uploadSpeed,
            connectedPeers = :connectedPeers,
            seeders = :seeders,
            leechers = :leechers,
            etaSeconds = :etaSeconds,
            allocatedMaxPeers = :allocatedMaxPeers,
            filesSerialized = :filesSerialized,
            status = :status,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProgressAndMetrics(
        id: Long,
        downloadedBytes: Long,
        uploadedBytes: Long,
        selectedBytes: Long,
        progress: Float,
        downloadSpeed: Long,
        uploadSpeed: Long,
        connectedPeers: Int,
        seeders: Int,
        leechers: Int,
        etaSeconds: Long?,
        allocatedMaxPeers: Int,
        filesSerialized: String,
        status: String,
        errorMessage: String?,
        updatedAt: Long
    )

    @Query(
        """
        UPDATE torrents SET
            name = :name,
            totalBytes = :totalBytes,
            selectedBytes = :selectedBytes,
            filesSerialized = :filesSerialized,
            selectedFilesCsv = :selectedFilesCsv,
            trackersCsv = :trackersCsv,
            torrentFilePath = :torrentFilePath,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: Long,
        name: String,
        totalBytes: Long,
        selectedBytes: Long,
        filesSerialized: String,
        selectedFilesCsv: String,
        trackersCsv: String,
        torrentFilePath: String?,
        updatedAt: Long
    )

    @Query(
        """
        UPDATE torrents SET
            selectedFilesCsv = :selectedFilesCsv,
            selectedBytes = :selectedBytes,
            filesSerialized = :filesSerialized,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateSelectedFiles(
        id: Long,
        selectedFilesCsv: String,
        selectedBytes: Long,
        filesSerialized: String,
        updatedAt: Long
    )

    @Query("UPDATE torrents SET resumeDataPath = :resumeDataPath, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateResumeDataPath(id: Long, resumeDataPath: String?, updatedAt: Long)

    @Query("UPDATE torrents SET destinationUri = :destinationUri, destinationPath = :destinationPath, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateDestination(id: Long, destinationUri: String?, destinationPath: String, updatedAt: Long)

    @Query("UPDATE torrents SET priority = :priority, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePriority(id: Long, priority: Int, updatedAt: Long)

    @Query("UPDATE torrents SET queueOrder = :queueOrder, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateQueueOrder(id: Long, queueOrder: Long, updatedAt: Long)

    @Query("UPDATE torrents SET sequentialDownload = :sequential, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSequential(id: Long, sequential: Boolean, updatedAt: Long)

    @Query("DELETE FROM torrents WHERE id = :id")
    suspend fun deleteById(id: Long)
}
