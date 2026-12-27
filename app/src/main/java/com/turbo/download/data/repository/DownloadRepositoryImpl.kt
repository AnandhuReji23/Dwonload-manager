package com.turbo.download.data.repository

import com.turbo.download.data.database.dao.DownloadDao
import com.turbo.download.data.database.dao.SegmentDao
import com.turbo.download.data.database.entities.DownloadEntity
import com.turbo.download.data.database.entities.SegmentEntity
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.LiveDownloadMetrics
import com.turbo.download.domain.model.SegmentStatus
import com.turbo.download.domain.repository.DownloadRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class DownloadRepositoryImpl(
    private val downloadDao: DownloadDao,
    private val segmentDao: SegmentDao
) : DownloadRepository {

    private val _liveMetrics = MutableStateFlow<Map<Long, LiveDownloadMetrics>>(emptyMap())
    override val liveMetrics: StateFlow<Map<Long, LiveDownloadMetrics>> = _liveMetrics.asStateFlow()

    override fun observeAllDownloads(): Flow<List<DownloadItem>> {
        return combine(
            downloadDao.observeAllDownloads(),
            _liveMetrics
        ) { entities, metricsMap ->
            entities.map { entity ->
                entity.toDomain(metricsMap[entity.id], emptyList())
            }
        }
    }

    override fun observeDownloadById(downloadId: Long): Flow<DownloadItem?> {
        return combine(
            downloadDao.observeDownloadById(downloadId),
            segmentDao.observeSegmentsForDownload(downloadId),
            _liveMetrics
        ) { entity, segmentEntities, metricsMap ->
            entity?.toDomain(
                live = metricsMap[entity.id],
                segments = segmentEntities.map { it.toDomain() }
            )
        }
    }

    override fun observeSegments(downloadId: Long): Flow<List<DownloadSegment>> {
        return segmentDao.observeSegmentsForDownload(downloadId).map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getDownloadById(downloadId: Long): DownloadItem? {
        val entity = downloadDao.getDownloadById(downloadId) ?: return null
        val segments = segmentDao.getSegmentsForDownload(downloadId).map { it.toDomain() }
        return entity.toDomain(_liveMetrics.value[downloadId], segments)
    }

    override suspend fun getSegments(downloadId: Long): List<DownloadSegment> {
        return segmentDao.getSegmentsForDownload(downloadId).map { it.toDomain() }
    }

    override suspend fun getDownloadsByStatuses(statuses: List<DownloadStatus>): List<DownloadItem> {
        return downloadDao.getDownloadsByStatuses(statuses).map { entity ->
            entity.toDomain(_liveMetrics.value[entity.id], emptyList())
        }
    }

    override suspend fun findActiveOrQueuedByUrl(url: String): DownloadItem? {
        val activeStatuses = listOf(
            DownloadStatus.QUEUED,
            DownloadStatus.CONNECTING,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.ASSEMBLING,
            DownloadStatus.VERIFYING
        )
        return downloadDao.findActiveOrQueuedByUrl(url.trim(), activeStatuses)
            ?.toDomain(_liveMetrics.value[0L], emptyList())
    }

    override suspend fun createDownload(item: DownloadItem): Long {
        return downloadDao.insertDownload(item.toEntity())
    }

    override suspend fun updateStatus(downloadId: Long, status: DownloadStatus, errorMessage: String?) {
        downloadDao.updateStatus(downloadId, status, errorMessage)
        if (!status.isRunning) {
            clearLiveMetrics(downloadId)
        }
    }

    override suspend fun updateMetadata(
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
    ) {
        downloadDao.updateMetadata(
            downloadId = downloadId,
            resolvedUrl = resolvedUrl,
            filename = filename,
            mimeType = mimeType,
            totalBytes = totalBytes,
            etag = etag,
            lastModified = lastModified,
            supportsRange = supportsRange,
            tempFilePath = tempFilePath,
            connectionCount = connectionCount
        )
    }

    override suspend fun replaceSegments(downloadId: Long, segments: List<DownloadSegment>) {
        downloadDao.replaceSegmentsForDownload(
            downloadId = downloadId,
            segments = segments.map { it.toEntity() },
            segmentDao = segmentDao
        )
    }

    override suspend fun insertSegment(segment: DownloadSegment): Long {
        return segmentDao.insertSegment(segment.toEntity())
    }

    override suspend fun updateSegmentEndByte(downloadId: Long, segmentIndex: Int, newEndByte: Long) {
        segmentDao.updateSegmentEndByte(downloadId, segmentIndex, newEndByte)
    }

    override suspend fun updateSegmentProgress(
        downloadId: Long,
        segmentIndex: Int,
        downloadedBytes: Long,
        status: SegmentStatus,
        retryCount: Int,
        lastError: String?
    ) {
        segmentDao.updateSegmentProgress(
            downloadId = downloadId,
            segmentIndex = segmentIndex,
            downloadedBytes = downloadedBytes,
            status = status,
            retryCount = retryCount,
            lastError = lastError
        )
    }

    override suspend fun updateDownloadProgress(
        downloadId: Long,
        downloadedBytes: Long,
        elapsedMs: Long,
        connectionCount: Int
    ) {
        downloadDao.updateProgress(
            downloadId = downloadId,
            downloadedBytes = downloadedBytes,
            elapsedMs = elapsedMs,
            connectionCount = connectionCount
        )
    }

    override suspend fun markCompleted(
        downloadId: Long,
        finalBytes: Long,
        destinationUri: String,
        finalFilename: String,
        verifiedSha256: String?,
        elapsedMs: Long
    ) {
        clearLiveMetrics(downloadId)
        downloadDao.markCompleted(
            downloadId = downloadId,
            finalBytes = finalBytes,
            destinationUri = destinationUri,
            finalFilename = finalFilename,
            verifiedSha256 = verifiedSha256,
            elapsedMs = elapsedMs
        )
    }

    override suspend fun updateFileReference(downloadId: Long, newFilename: String, newUri: String) {
        downloadDao.updateFileReference(downloadId, newFilename, newUri)
    }

    override suspend fun updatePriority(downloadId: Long, priorityWeight: Int) {
        downloadDao.updatePriority(downloadId, priorityWeight)
    }

    override suspend fun swapQueueOrder(idA: Long, orderA: Long, idB: Long, orderB: Long) {
        downloadDao.swapQueueOrder(idA, orderA, idB, orderB)
    }

    override suspend fun deleteDownload(downloadId: Long) {
        clearLiveMetrics(downloadId)
        downloadDao.deleteDownloadById(downloadId)
    }

    override fun publishLiveMetrics(metrics: LiveDownloadMetrics) {
        _liveMetrics.update { current ->
            current + (metrics.downloadId to metrics)
        }
    }

    override fun clearLiveMetrics(downloadId: Long) {
        _liveMetrics.update { current ->
            if (current.containsKey(downloadId)) current - downloadId else current
        }
    }

    private fun DownloadEntity.toDomain(
        live: LiveDownloadMetrics?,
        segments: List<DownloadSegment>
    ): DownloadItem {
        val effectiveDownloaded = if (status.isRunning && live != null) {
            maxOf(downloadedBytes, live.downloadedBytes)
        } else {
            downloadedBytes
        }
        val effectiveTotal = if (live != null && live.totalBytes > 0L) live.totalBytes else totalBytes
        val effectiveElapsed = if (status.isRunning && live != null) maxOf(elapsedMs, live.elapsedMs) else elapsedMs
        val effectiveSpeed = if (status == DownloadStatus.DOWNLOADING && live != null) live.currentSpeedBytesPerSec else 0L
        val effectiveAvg = when {
            status == DownloadStatus.DOWNLOADING && live != null -> live.averageSpeedBytesPerSec
            effectiveElapsed > 0L && effectiveDownloaded > 0L -> (effectiveDownloaded * 1000L) / effectiveElapsed
            else -> 0L
        }
        return DownloadItem(
            id = id,
            url = url,
            filename = filename,
            mimeType = mimeType,
            totalBytes = effectiveTotal,
            downloadedBytes = effectiveDownloaded,
            status = status,
            destinationUri = destinationUri,
            tempFilePath = tempFilePath,
            createdAt = createdAt,
            updatedAt = updatedAt,
            elapsedMs = effectiveElapsed,
            etag = etag,
            lastModified = lastModified,
            errorMessage = errorMessage,
            connectionMode = connectionMode,
            actualConnectionCount = if (status.isRunning && live != null && live.activeConnections > 0) {
                live.activeConnections
            } else {
                actualConnectionCount
            },
            supportsRange = supportsRange,
            expectedSha256 = expectedSha256,
            verifiedSha256 = verifiedSha256,
            customDestinationTreeUri = customDestinationTreeUri,
            priority = DownloadPriority.fromWeight(priority),
            queueOrder = queueOrder,
            sourcePlatform = sourcePlatform,
            mediaType = runCatching { DownloadMediaType.valueOf(mediaType) }.getOrDefault(DownloadMediaType.FILE),
            selectedQuality = selectedQuality,
            resolution = resolution,
            videoCodec = videoCodec,
            audioFormat = audioFormat,
            audioBitrateKbps = audioBitrateKbps,
            sampleRateHz = sampleRateHz,
            currentSpeedBytesPerSec = effectiveSpeed,
            averageSpeedBytesPerSec = effectiveAvg,
            etaSeconds = if (status == DownloadStatus.DOWNLOADING) live?.etaSeconds else null,
            segments = segments
        )
    }

    private fun DownloadItem.toEntity(): DownloadEntity = DownloadEntity(
        id = id,
        url = url,
        filename = filename,
        mimeType = mimeType,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        status = status,
        destinationUri = destinationUri,
        tempFilePath = tempFilePath,
        createdAt = createdAt,
        updatedAt = updatedAt,
        elapsedMs = elapsedMs,
        etag = etag,
        lastModified = lastModified,
        errorMessage = errorMessage,
        connectionMode = connectionMode,
        actualConnectionCount = actualConnectionCount,
        supportsRange = supportsRange,
        expectedSha256 = expectedSha256,
        verifiedSha256 = verifiedSha256,
        customDestinationTreeUri = customDestinationTreeUri,
        priority = priority.weight,
        queueOrder = queueOrder,
        sourcePlatform = sourcePlatform,
        mediaType = mediaType.name,
        selectedQuality = selectedQuality,
        resolution = resolution,
        videoCodec = videoCodec,
        audioFormat = audioFormat,
        audioBitrateKbps = audioBitrateKbps,
        sampleRateHz = sampleRateHz
    )

    private fun SegmentEntity.toDomain(): DownloadSegment = DownloadSegment(
        id = id,
        downloadId = downloadId,
        segmentIndex = segmentIndex,
        startByte = startByte,
        endByte = endByte,
        downloadedBytes = downloadedBytes,
        status = status,
        retryCount = retryCount,
        lastError = lastError
    )

    private fun DownloadSegment.toEntity(): SegmentEntity = SegmentEntity(
        id = id,
        downloadId = downloadId,
        segmentIndex = segmentIndex,
        startByte = startByte,
        endByte = endByte,
        downloadedBytes = downloadedBytes,
        status = status,
        retryCount = retryCount,
        lastError = lastError
    )
}
