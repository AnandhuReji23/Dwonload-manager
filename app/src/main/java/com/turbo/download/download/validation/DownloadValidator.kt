package com.turbo.download.download.validation

import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.SegmentStatus
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class ParsedContentRange(
    val startByte: Long,
    val endByte: Long,
    val totalLength: Long? // null when server returns '*'
)

data class IntegrityVerificationResult(
    val isValid: Boolean,
    val actualFileBytes: Long,
    val computedSha256: String?,
    val cryptographicMatch: Boolean?,
    val failureReason: String? = null
)

class DownloadValidator {

    private val contentRangeRegex = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)

    fun parseContentRange(headerValue: String?): ParsedContentRange? {
        if (headerValue.isNullOrBlank()) return null
        val match = contentRangeRegex.matchEntire(headerValue.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val totalStr = match.groupValues[3]
        val total = if (totalStr == "*") null else totalStr.toLongOrNull() ?: return null
        if (start < 0L || end < start) return null
        if (total != null && end >= total) return null
        return ParsedContentRange(startByte = start, endByte = end, totalLength = total)
    }

    /**
     * Strictly validates HTTP 206 Partial Content response headers.
     * Never treats HTTP 200 as valid partial content.
     */
    fun validatePartialResponse(
        httpCode: Int,
        contentRangeHeader: String?,
        requestedStart: Long,
        requestedEnd: Long,
        expectedTotalBytes: Long
    ): ParsedContentRange {
        if (httpCode == 200) {
            throw DownloadException.RangeNotSupported(
                "Server ignored HTTP Range request and returned HTTP 200 instead of 206 Partial Content."
            )
        }
        if (httpCode != 206) {
            throw DownloadErrorMapper.fromHttpCode(httpCode)
        }

        val parsed = parseContentRange(contentRangeHeader)
            ?: throw DownloadException.RangeNotSupported(
                "Server returned HTTP 206 with missing or invalid Content-Range header: '$contentRangeHeader'."
            )

        if (parsed.startByte != requestedStart) {
            throw DownloadException.RangeNotSupported(
                "Server Content-Range start (${parsed.startByte}) does not match requested offset ($requestedStart)."
            )
        }

        if (parsed.endByte < requestedStart || parsed.endByte > requestedEnd) {
            throw DownloadException.RangeNotSupported(
                "Server Content-Range end (${parsed.endByte}) falls outside requested range ($requestedStart-$requestedEnd)."
            )
        }

        if (expectedTotalBytes > 0L && parsed.totalLength != null && parsed.totalLength != expectedTotalBytes) {
            throw DownloadException.ResourceChanged(
                "Remote file size changed from $expectedTotalBytes to ${parsed.totalLength} bytes."
            )
        }

        return parsed
    }

    /**
     * Ensures segments cover [0, totalBytes - 1] with zero gaps and zero overlaps.
     */
    fun validateSegmentCoverage(segments: List<DownloadSegment>, expectedTotalBytes: Long): String? {
        if (expectedTotalBytes <= 0L) return null
        if (segments.isEmpty()) return "No download segments recorded for verification."

        val sorted = segments.sortedBy { it.startByte }
        var expectedCursor = 0L

        for (seg in sorted) {
            if (seg.startByte < expectedCursor) {
                return "Overlapping segment byte range detected at offset ${seg.startByte} (expected $expectedCursor)."
            }
            if (seg.startByte > expectedCursor) {
                return "Missing byte range gap between $expectedCursor and ${seg.startByte - 1}."
            }
            if (seg.endByte < seg.startByte) {
                return "Invalid segment bounds: ${seg.startByte}-${seg.endByte}."
            }
            val expectedSegmentSize = seg.endByte - seg.startByte + 1L
            if (seg.status != SegmentStatus.COMPLETED || seg.downloadedBytes < expectedSegmentSize) {
                return "Segment #${seg.segmentIndex} is incomplete (${seg.downloadedBytes}/$expectedSegmentSize bytes)."
            }
            expectedCursor = seg.endByte + 1L
        }

        if (expectedCursor != expectedTotalBytes) {
            return "Segment coverage mismatch: covered $expectedCursor bytes, expected $expectedTotalBytes bytes."
        }
        return null
    }

    fun verifyCompletedTempFile(
        tempFile: File,
        expectedTotalBytes: Long,
        segments: List<DownloadSegment>,
        expectedSha256: String?
    ): IntegrityVerificationResult {
        if (!tempFile.exists()) {
            return IntegrityVerificationResult(
                isValid = false,
                actualFileBytes = 0L,
                computedSha256 = null,
                cryptographicMatch = null,
                failureReason = "Temporary file does not exist on disk."
            )
        }

        val actualLength = tempFile.length()
        if (expectedTotalBytes > 0L && actualLength != expectedTotalBytes) {
            return IntegrityVerificationResult(
                isValid = false,
                actualFileBytes = actualLength,
                computedSha256 = null,
                cryptographicMatch = null,
                failureReason = "File size mismatch: expected $expectedTotalBytes bytes, got $actualLength bytes."
            )
        }

        if (expectedTotalBytes > 0L && segments.isNotEmpty()) {
            val coverageError = validateSegmentCoverage(segments, expectedTotalBytes)
            if (coverageError != null) {
                return IntegrityVerificationResult(
                    isValid = false,
                    actualFileBytes = actualLength,
                    computedSha256 = null,
                    cryptographicMatch = null,
                    failureReason = coverageError
                )
            }
        }

        // Compute streaming SHA-256 when expected checksum is supplied or file is <= 512 MB
        val shouldHash = !expectedSha256.isNullOrBlank() || actualLength <= 512L * 1024L * 1024L
        val computedHash = if (shouldHash) computeSha256(tempFile) else null

        if (!expectedSha256.isNullOrBlank()) {
            val normalizedExpected = expectedSha256.trim().lowercase()
            val matches = computedHash != null && computedHash.equals(normalizedExpected, ignoreCase = true)
            if (!matches) {
                return IntegrityVerificationResult(
                    isValid = false,
                    actualFileBytes = actualLength,
                    computedSha256 = computedHash,
                    cryptographicMatch = false,
                    failureReason = "SHA-256 checksum mismatch. File integrity could not be verified."
                )
            }
            return IntegrityVerificationResult(
                isValid = true,
                actualFileBytes = actualLength,
                computedSha256 = computedHash,
                cryptographicMatch = true
            )
        }

        return IntegrityVerificationResult(
            isValid = true,
            actualFileBytes = actualLength,
            computedSha256 = computedHash,
            cryptographicMatch = null
        )
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
