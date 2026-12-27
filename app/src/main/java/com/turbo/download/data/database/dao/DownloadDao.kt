package com.turbo.download.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.turbo.download.data.database.entities.DownloadEntity
import com.turbo.download.data.database.entities.SegmentEntity
import com.turbo.download.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :downloadId")
    fun observeDownloadById(downloadId: Long): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE id = :downloadId")
    suspend fun getDownloadById(downloadId: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN (:statuses) ORDER BY priority DESC, queueOrder ASC, createdAt ASC")
    suspend fun getDownloadsByStatuses(statuses: List<DownloadStatus>): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE url = :url AND status IN (:activeStatuses) LIMIT 1")
    suspend fun findActiveOrQueuedByUrl(
        url: String,
        activeStatuses: List<DownloadStatus>
    ): DownloadEntity?

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    suspend fun getAllDownloads(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(download: DownloadEntity): Long

    @Update
    suspend fun updateDownload(download: DownloadEntity)

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :downloadId
        """
    )
    suspend fun updateStatus(
        downloadId: Long,
        status: DownloadStatus,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET downloadedBytes = :downloadedBytes,
            elapsedMs = :elapsedMs,
            actualConnectionCount = :connectionCount,
            updatedAt = :updatedAt
        WHERE id = :downloadId
        """
    )
    suspend fun updateProgress(
        downloadId: Long,
        downloadedBytes: Long,
        elapsedMs: Long,
        connectionCount: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET url = :resolvedUrl,
            filename = :filename,
            mimeType = :mimeType,
            totalBytes = :totalBytes,
            etag = :etag,
            lastModified = :lastModified,
            supportsRange = :supportsRange,
            tempFilePath = :tempFilePath,
            actualConnectionCount = :connectionCount,
            updatedAt = :updatedAt
        WHERE id = :downloadId
        """
    )
    suspend fun updateMetadata(
        downloadId: Long,
        resolvedUrl: String,
        filename: String,
        mimeType: String,
        totalBytes: Long,
        etag: String?,
        lastModified: String?,
        supportsRange: Boolean,
        tempFilePath: String?,
        connectionCount: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :completedStatus,
            downloadedBytes = :finalBytes,
            totalBytes = :finalBytes,
            destinationUri = :destinationUri,
            filename = :finalFilename,
            verifiedSha256 = :verifiedSha256,
            elapsedMs = :elapsedMs,
            errorMessage = NULL,
            tempFilePath = NULL,
            updatedAt = :updatedAt
        WHERE id = :downloadId
        """
    )
    suspend fun markCompleted(
        downloadId: Long,
        finalBytes: Long,
        destinationUri: String,
        finalFilename: String,
        verifiedSha256: String?,
        elapsedMs: Long,
        completedStatus: DownloadStatus = DownloadStatus.COMPLETED,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET filename = :newFilename,
            destinationUri = :newUri,
            updatedAt = :updatedAt
        WHERE id = :downloadId
        """
    )
    suspend fun updateFileReference(
        downloadId: Long,
        newFilename: String,
        newUri: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET priority = :priority, updatedAt = :updatedAt WHERE id = :downloadId")
    suspend fun updatePriority(
        downloadId: Long,
        priority: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET queueOrder = :queueOrder, updatedAt = :updatedAt WHERE id = :downloadId")
    suspend fun updateQueueOrder(
        downloadId: Long,
        queueOrder: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Transaction
    suspend fun swapQueueOrder(idA: Long, orderA: Long, idB: Long, orderB: Long) {
        updateQueueOrder(idA, orderB)
        updateQueueOrder(idB, orderA)
    }

    @Query("DELETE FROM downloads WHERE id = :downloadId")
    suspend fun deleteDownloadById(downloadId: Long)

    @Transaction
    suspend fun replaceSegmentsForDownload(
        downloadId: Long,
        segments: List<SegmentEntity>,
        segmentDao: SegmentDao
    ) {
        segmentDao.deleteByDownloadId(downloadId)
        segmentDao.insertAll(segments)
    }
}
