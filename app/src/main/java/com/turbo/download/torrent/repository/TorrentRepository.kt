package com.turbo.download.torrent.repository

import com.turbo.download.data.database.dao.TorrentDao
import com.turbo.download.data.database.entities.TorrentEntity
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.torrent.model.TorrentFileEntry
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentSourceType
import com.turbo.download.torrent.model.TorrentStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TorrentRepository(
    private val torrentDao: TorrentDao
) {
    fun observeAllTorrents(): Flow<List<TorrentItem>> =
        torrentDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeTorrentById(id: Long): Flow<TorrentItem?> =
        torrentDao.observeById(id).map { it?.toDomain() }

    suspend fun getTorrentById(id: Long): TorrentItem? =
        torrentDao.getById(id)?.toDomain()

    suspend fun getTorrentByInfoHash(infoHash: String): TorrentItem? =
        torrentDao.getByInfoHash(infoHash)?.toDomain()

    suspend fun getAllTorrents(): List<TorrentItem> =
        torrentDao.getAll().map { it.toDomain() }

    suspend fun getTorrentsByStatuses(statuses: List<TorrentStatus>): List<TorrentItem> =
        torrentDao.getByStatuses(statuses.map { it.name }).map { it.toDomain() }

    suspend fun insertTorrent(item: TorrentItem): Long =
        torrentDao.insert(item.toEntity())

    suspend fun updateStatus(id: Long, status: TorrentStatus, errorMessage: String? = null) {
        torrentDao.updateStatus(id, status.name, errorMessage, System.currentTimeMillis())
    }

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
        files: List<TorrentFileEntry>,
        status: TorrentStatus,
        errorMessage: String?
    ) {
        torrentDao.updateProgressAndMetrics(
            id = id,
            downloadedBytes = downloadedBytes,
            uploadedBytes = uploadedBytes,
            selectedBytes = selectedBytes,
            progress = progress,
            downloadSpeed = downloadSpeed,
            uploadSpeed = uploadSpeed,
            connectedPeers = connectedPeers,
            seeders = seeders,
            leechers = leechers,
            etaSeconds = etaSeconds,
            allocatedMaxPeers = allocatedMaxPeers,
            filesSerialized = serializeFiles(files),
            status = status.name,
            errorMessage = errorMessage,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateMetadata(
        id: Long,
        name: String,
        totalBytes: Long,
        selectedBytes: Long,
        files: List<TorrentFileEntry>,
        selectedIndices: Set<Int>,
        trackers: List<String>,
        torrentFilePath: String?
    ) {
        torrentDao.updateMetadata(
            id = id,
            name = name,
            totalBytes = totalBytes,
            selectedBytes = selectedBytes,
            filesSerialized = serializeFiles(files),
            selectedFilesCsv = selectedIndices.sorted().joinToString(","),
            trackersCsv = trackers.joinToString("\n"),
            torrentFilePath = torrentFilePath,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateSelectedFiles(
        id: Long,
        files: List<TorrentFileEntry>,
        selectedIndices: Set<Int>,
        selectedBytes: Long
    ) {
        torrentDao.updateSelectedFiles(
            id = id,
            selectedFilesCsv = selectedIndices.sorted().joinToString(","),
            selectedBytes = selectedBytes,
            filesSerialized = serializeFiles(files),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateResumeDataPath(id: Long, resumeDataPath: String?) {
        torrentDao.updateResumeDataPath(id, resumeDataPath, System.currentTimeMillis())
    }

    suspend fun updateDestination(id: Long, destinationUri: String?, destinationPath: String) {
        torrentDao.updateDestination(id, destinationUri, destinationPath, System.currentTimeMillis())
    }

    suspend fun updatePriority(id: Long, priority: DownloadPriority) {
        torrentDao.updatePriority(id, priority.weight, System.currentTimeMillis())
    }

    suspend fun updateQueueOrder(id: Long, queueOrder: Long) {
        torrentDao.updateQueueOrder(id, queueOrder, System.currentTimeMillis())
    }

    suspend fun updateSequential(id: Long, sequential: Boolean) {
        torrentDao.updateSequential(id, sequential, System.currentTimeMillis())
    }

    suspend fun deleteTorrent(id: Long) {
        torrentDao.deleteById(id)
    }

    companion object {
        private const val FIELD_SEP = "\u001F"
        private const val ROW_SEP = "\u001E"

        fun serializeFiles(files: List<TorrentFileEntry>): String {
            if (files.isEmpty()) return ""
            return files.joinToString(ROW_SEP) { f ->
                val cleanPath = f.relativePath.replace(FIELD_SEP, "_").replace(ROW_SEP, "_")
                listOf(
                    f.index.toString(),
                    cleanPath,
                    f.sizeBytes.toString(),
                    f.downloadedBytes.toString(),
                    if (f.selected) "1" else "0"
                ).joinToString(FIELD_SEP)
            }
        }

        fun deserializeFiles(raw: String, selectedIndices: Set<Int>): List<TorrentFileEntry> {
            if (raw.isBlank()) return emptyList()
            return raw.split(ROW_SEP).mapNotNull { row ->
                val parts = row.split(FIELD_SEP)
                if (parts.size < 3) return@mapNotNull null
                val idx = parts[0].toIntOrNull() ?: return@mapNotNull null
                val path = parts[1]
                val size = parts[2].toLongOrNull() ?: 0L
                val done = parts.getOrNull(3)?.toLongOrNull() ?: 0L
                val sel = if (selectedIndices.isNotEmpty()) {
                    idx in selectedIndices
                } else {
                    parts.getOrNull(4)?.let { it == "1" } ?: true
                }
                TorrentFileEntry(
                    index = idx,
                    relativePath = path,
                    sizeBytes = size,
                    downloadedBytes = done,
                    selected = sel
                )
            }
        }

        private fun TorrentEntity.toDomain(): TorrentItem {
            val selectedSet = selectedFilesCsv
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
            val trackers = trackersCsv
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val parsedFiles = deserializeFiles(filesSerialized, selectedSet)
            return TorrentItem(
                id = id,
                infoHash = infoHash,
                name = name,
                sourceUri = sourceUri,
                sourceType = runCatching { TorrentSourceType.valueOf(sourceType) }.getOrDefault(TorrentSourceType.TORRENT_FILE),
                torrentFilePath = torrentFilePath,
                destinationUri = destinationUri,
                destinationPath = destinationPath,
                customDestinationTreeUri = customDestinationTreeUri,
                totalBytes = totalBytes,
                selectedBytes = selectedBytes,
                downloadedBytes = downloadedBytes,
                uploadedBytes = uploadedBytes,
                progress = progress,
                downloadSpeedBytesPerSec = downloadSpeedBytesPerSec,
                uploadSpeedBytesPerSec = uploadSpeedBytesPerSec,
                connectedPeers = connectedPeers,
                seeders = seeders,
                leechers = leechers,
                etaSeconds = etaSeconds,
                status = runCatching { TorrentStatus.valueOf(status) }.getOrDefault(TorrentStatus.PAUSED),
                files = parsedFiles,
                selectedFileIndices = selectedSet,
                trackers = trackers,
                priority = DownloadPriority.fromWeight(priority),
                queueOrder = queueOrder,
                sequentialDownload = sequentialDownload,
                allocatedMaxPeers = allocatedMaxPeers,
                resumeDataPath = resumeDataPath,
                createdAt = createdAt,
                updatedAt = updatedAt,
                errorMessage = errorMessage,
                sourceApp = sourceApp
            )
        }

        private fun TorrentItem.toEntity(): TorrentEntity = TorrentEntity(
            id = id,
            infoHash = infoHash.lowercase(),
            name = name,
            sourceUri = sourceUri,
            sourceType = sourceType.name,
            torrentFilePath = torrentFilePath,
            destinationUri = destinationUri,
            destinationPath = destinationPath,
            customDestinationTreeUri = customDestinationTreeUri,
            totalBytes = totalBytes,
            selectedBytes = selectedBytes,
            downloadedBytes = downloadedBytes,
            uploadedBytes = uploadedBytes,
            progress = progress,
            downloadSpeedBytesPerSec = downloadSpeedBytesPerSec,
            uploadSpeedBytesPerSec = uploadSpeedBytesPerSec,
            connectedPeers = connectedPeers,
            seeders = seeders,
            leechers = leechers,
            etaSeconds = etaSeconds,
            status = status.name,
            filesSerialized = serializeFiles(files),
            selectedFilesCsv = selectedFileIndices.sorted().joinToString(","),
            trackersCsv = trackers.joinToString("\n"),
            priority = priority.weight,
            queueOrder = queueOrder,
            sequentialDownload = sequentialDownload,
            allocatedMaxPeers = allocatedMaxPeers,
            resumeDataPath = resumeDataPath,
            createdAt = createdAt,
            updatedAt = updatedAt,
            errorMessage = errorMessage,
            sourceApp = sourceApp
        )
    }
}
