package com.turbo.download

import com.turbo.download.download.optimizer.ConnectionOptimizer
import com.turbo.download.download.optimizer.OptimizationInput
import com.turbo.download.download.segments.SegmentManager
import com.turbo.download.download.validation.DownloadException
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.SegmentStatus
import com.turbo.download.network.NetworkState
import com.turbo.download.network.UrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurboCoreLogicTest {

    @Test
    fun `extracts valid HTTPS URL from Chrome share text`() {
        val shared = "Check out this release build: https://releases.example.org/files/ubuntu-24.04.iso?token=abc123"
        val extracted = UrlValidator.extractUrlFromSharedText(shared)
        assertEquals("https://releases.example.org/files/ubuntu-24.04.iso?token=abc123", extracted)
    }

    @Test
    fun `rejects non-http schemes and sanitizes path traversal filenames`() {
        assertFalse(UrlValidator.isValidHttpUrl("javascript:alert(1)"))
        assertFalse(UrlValidator.isValidHttpUrl("file:///etc/passwd"))
        assertTrue(UrlValidator.isValidHttpUrl("https://cdn.example.com/archive.zip"))

        val safe = UrlValidator.sanitizeFilename("../../evil/..\\payload:name?.zip")
        assertFalse(safe.contains(".."))
        assertFalse(safe.contains("/"))
        assertFalse(safe.contains("\\"))
    }

    @Test
    fun `parses RFC 5987 and standard Content-Disposition filenames`() {
        val rfc = UrlValidator.parseContentDispositionFilename("attachment; filename*=UTF-8''my%20video%20file.mp4")
        assertEquals("my video file.mp4", rfc)

        val std = UrlValidator.parseContentDispositionFilename("attachment; filename=\"installer-v2.zip\"")
        assertEquals("installer-v2.zip", std)
    }

    @Test
    fun `segment manager partitions 10GB file across 32 non-overlapping segments`() {
        val tenGigabytes = 10L * 1024L * 1024L * 1024L
        val manager = SegmentManager()
        val validator = DownloadValidator()

        val segments = manager.createInitialSegments(
            downloadId = 1L,
            totalBytes = tenGigabytes,
            requestedConnections = 32,
            supportsRange = true
        )

        assertEquals(32, segments.size)
        assertEquals(0L, segments.first().startByte)
        assertEquals(tenGigabytes - 1L, segments.last().endByte)

        val completed = segments.map {
            it.copy(
                downloadedBytes = it.endByte - it.startByte + 1L,
                status = SegmentStatus.COMPLETED
            )
        }
        assertNull(validator.validateSegmentCoverage(completed, tenGigabytes))
    }

    @Test
    fun `dynamic midpoint split produces contiguous non-overlapping segments`() {
        val manager = SegmentManager()
        val original = DownloadSegment(
            downloadId = 5L,
            segmentIndex = 0,
            startByte = 0L,
            endByte = 4L * 1024L * 1024L - 1L,
            downloadedBytes = 1L * 1024L * 1024L,
            status = SegmentStatus.DOWNLOADING
        )

        val split = manager.computeDynamicSplit(
            candidate = original,
            nextSegmentIndex = 1,
            currentDownloadedBytes = original.downloadedBytes
        )
        assertNotNull(split)
        val (newEndForOriginal, spawned) = split!!

        assertTrue(newEndForOriginal >= original.startByte + original.downloadedBytes)
        assertEquals(newEndForOriginal + 1L, spawned.startByte)
        assertEquals(original.endByte, spawned.endByte)
    }

    @Test
    fun `validator rejects HTTP 200 and mismatched Content-Range`() {
        val validator = DownloadValidator()

        var rejected200 = false
        try {
            validator.validatePartialResponse(
                httpCode = 200,
                contentRangeHeader = "bytes 0-99/1000",
                requestedStart = 0L,
                requestedEnd = 99L,
                expectedTotalBytes = 1000L
            )
        } catch (_: DownloadException.RangeNotSupported) {
            rejected200 = true
        }
        assertTrue("HTTP 200 must never be accepted as valid partial content", rejected200)

        var rejectedBadRange = false
        try {
            validator.validatePartialResponse(
                httpCode = 206,
                contentRangeHeader = "bytes 10-99/1000",
                requestedStart = 0L,
                requestedEnd = 99L,
                expectedTotalBytes = 1000L
            )
        } catch (_: DownloadException.RangeNotSupported) {
            rejectedBadRange = true
        }
        assertTrue("Mismatched Content-Range start must be rejected", rejectedBadRange)
    }

    @Test
    fun `connection optimizer respects Manual 32-connection mode and scales down on HTTP 429`() {
        val optimizer = ConnectionOptimizer()
        val wifi = NetworkState(isConnected = true, isWifi = true, isMetered = false)
        val largeSize = 200L * 1024L * 1024L

        val manual32 = optimizer.chooseInitialConnections(
            settings = AppSettings(connectionMode = ConnectionMode.MANUAL, manualConnectionCount = 32),
            totalBytes = largeSize,
            supportsRange = true,
            networkState = wifi,
            availableBudget = 64
        )
        assertEquals(32, manual32)

        val noRange = optimizer.chooseInitialConnections(
            settings = AppSettings(connectionMode = ConnectionMode.MANUAL, manualConnectionCount = 32),
            totalBytes = largeSize,
            supportsRange = false,
            networkState = wifi,
            availableBudget = 64
        )
        assertEquals(1, noRange)

        val scaledDown = optimizer.evaluateDynamicAdjustment(
            OptimizationInput(
                currentConnections = 16,
                currentSpeedBytesPerSec = 500_000L,
                previousSpeedBytesPerSec = 2_000_000L,
                recentFailures = 1,
                rateLimitedEvents = 2,
                remainingBytes = largeSize,
                networkState = wifi,
                availableBudget = 32
            )
        )
        assertEquals(8, scaledDown)
    }
}
