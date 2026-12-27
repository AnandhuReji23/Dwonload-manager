package com.turbo.download.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.turbo.download.data.database.entities.SegmentEntity
import com.turbo.download.domain.model.SegmentStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SegmentDao {
    @Query("SELECT * FROM segments WHERE downloadId = :downloadId ORDER BY segmentIndex ASC")
    fun observeSegmentsForDownload(downloadId: Long): Flow<List<SegmentEntity>>

    @Query("SELECT * FROM segments WHERE downloadId = :downloadId ORDER BY segmentIndex ASC")
    suspend fun getSegmentsForDownload(downloadId: Long): List<SegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(segments: List<SegmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegment(segment: SegmentEntity): Long

    @Query(
        """
        UPDATE segments
        SET downloadedBytes = :downloadedBytes,
            status = :status,
            retryCount = :retryCount,
            lastError = :lastError
        WHERE downloadId = :downloadId AND segmentIndex = :segmentIndex
        """
    )
    suspend fun updateSegmentProgress(
        downloadId: Long,
        segmentIndex: Int,
        downloadedBytes: Long,
        status: SegmentStatus,
        retryCount: Int,
        lastError: String?
    )

    @Query(
        """
        UPDATE segments
        SET endByte = :newEndByte
        WHERE downloadId = :downloadId AND segmentIndex = :segmentIndex
        """
    )
    suspend fun updateSegmentEndByte(
        downloadId: Long,
        segmentIndex: Int,
        newEndByte: Long
    )

    @Query("DELETE FROM segments WHERE downloadId = :downloadId")
    suspend fun deleteByDownloadId(downloadId: Long)
}
