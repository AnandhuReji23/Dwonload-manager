package com.turbo.download.download.segments

import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.SegmentStatus

class SegmentManager {

    companion object {
        const val MIN_SEGMENT_SIZE_BYTES = 256L * 1024L // 256 KB minimum chunk per connection
        const val MIN_REMAINING_FOR_SPLIT_BYTES = 512L * 1024L // 512 KB minimum remaining to split dynamically
    }

    /**
     * Divides [0, totalBytes - 1] into non-overlapping contiguous byte ranges.
     */
    fun createInitialSegments(
        downloadId: Long,
        totalBytes: Long,
        requestedConnections: Int,
        supportsRange: Boolean
    ): List<DownloadSegment> {
        if (!supportsRange || totalBytes <= 0L) {
            val end = if (totalBytes > 0L) totalBytes - 1L else -1L
            return listOf(
                DownloadSegment(
                    downloadId = downloadId,
                    segmentIndex = 0,
                    startByte = 0L,
                    endByte = end,
                    downloadedBytes = 0L,
                    status = SegmentStatus.PENDING
                )
            )
        }

        val maxBySize = (totalBytes / MIN_SEGMENT_SIZE_BYTES).toInt().coerceAtLeast(1)
        val count = requestedConnections
            .coerceIn(ConnectionLimits.MIN_CONNECTIONS, ConnectionLimits.MAX_CONNECTIONS_PER_FILE)
            .coerceAtMost(maxBySize)

        val baseChunk = totalBytes / count
        val remainder = totalBytes % count

        val segments = ArrayList<DownloadSegment>(count)
        var cursor = 0L
        for (i in 0 until count) {
            val chunkSize = baseChunk + if (i < remainder) 1L else 0L
            val start = cursor
            val end = cursor + chunkSize - 1L
            segments.add(
                DownloadSegment(
                    downloadId = downloadId,
                    segmentIndex = i,
                    startByte = start,
                    endByte = end,
                    downloadedBytes = 0L,
                    status = SegmentStatus.PENDING
                )
            )
            cursor = end + 1L
        }
        return segments
    }

    /**
     * Dynamically splits the segment with the largest remaining un-downloaded range into two
     * strictly non-overlapping ranges:
     * - Original segment keeps [startByte, splitPoint]
     * - New segment takes [splitPoint + 1, oldEndByte]
     */
    fun computeDynamicSplit(
        candidate: DownloadSegment,
        nextSegmentIndex: Int,
        currentDownloadedBytes: Long
    ): Pair<Long, DownloadSegment>? {
        if (candidate.endByte <= candidate.startByte) return null
        val currentOffset = candidate.startByte + currentDownloadedBytes
        val remaining = candidate.endByte - currentOffset + 1L
        if (remaining < MIN_REMAINING_FOR_SPLIT_BYTES) return null

        val halfRemaining = remaining / 2L
        val newEndForExisting = currentOffset + halfRemaining - 1L
        val newStartForSplit = newEndForExisting + 1L

        if (newEndForExisting < currentOffset || newStartForSplit > candidate.endByte) {
            return null
        }

        val newSegment = DownloadSegment(
            downloadId = candidate.downloadId,
            segmentIndex = nextSegmentIndex,
            startByte = newStartForSplit,
            endByte = candidate.endByte,
            downloadedBytes = 0L,
            status = SegmentStatus.PENDING
        )
        return newEndForExisting to newSegment
    }
}
