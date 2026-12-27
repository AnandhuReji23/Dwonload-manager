package com.turbo.download.domain.repository

import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.LiveDownloadMetrics
import com.turbo.download.domain.model.SegmentStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DownloadRepository {
    val liveMetrics: StateFlow<Map<Long, LiveDownloadMetrics>>

    fun observeAllDownloads(): Flow<List<DownloadItem>>
    fun observeDownloadById(downloadId: Long): Flow<DownloadItem?>
    fun observeSegments(downloadId: Long): Flow<List<DownloadSegment>>

    suspend fun getDownloadById(downloadId: Long): DownloadItem?
    suspend fun getSegments(downloadId: Long): List<DownloadSegment>
    suspend fun getDownloadsByStatuses(statuses: List<DownloadStatus>): List<DownloadItem>
    suspend fun findActiveOrQueuedByUrl(url: String): DownloadItem?

    suspend fun createDownload(item: DownloadItem): Long
    suspend fun updateStatus(downloadId: Long, status: DownloadStatus, errorMessage: String? = null)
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
        connectionCount: Int
    )

    suspend fun replaceSegments(downloadId: Long, segments: List<DownloadSegment>)
    suspend fun insertSegment(segment: DownloadSegment): Long
    suspend fun updateSegmentEndByte(downloadId: Long, segmentIndex: Int, newEndByte: Long)
    suspend fun updateSegmentProgress(
        downloadId: Long,
        segmentIndex: Int,
        downloadedBytes: Long,
        status: SegmentStatus,
        retryCount: Int,
        lastError: String?
    )

    suspend fun updateDownloadProgress(
        downloadId: Long,
        downloadedBytes: Long,
        elapsedMs: Long,
        connectionCount: Int
    )

    suspend fun markCompleted(
        downloadId: Long,
        finalBytes: Long,
        destinationUri: String,
        finalFilename: String,
        verifiedSha256: String?,
        elapsedMs: Long
    )

    suspend fun updateFileReference(downloadId: Long, newFilename: String, newUri: String)
    suspend fun updatePriority(downloadId: Long, priorityWeight: Int)
    suspend fun swapQueueOrder(idA: Long, orderA: Long, idB: Long, orderB: Long)
    suspend fun deleteDownload(downloadId: Long)

    fun publishLiveMetrics(metrics: LiveDownloadMetrics)
    fun clearLiveMetrics(downloadId: Long)
}
