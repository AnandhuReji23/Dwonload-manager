package com.turbo.download

import com.turbo.download.download.engine.DownloadWorker
import com.turbo.download.download.engine.FileWriter
import com.turbo.download.download.engine.MutableSegmentState
import com.turbo.download.download.engine.RangeDetector
import com.turbo.download.download.retry.RetryManager
import com.turbo.download.download.segments.SegmentManager
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.SegmentStatus
import com.turbo.download.network.HttpClientProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class DownloadEngineMockServerTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = File(System.getProperty("java.io.tmpdir"), "turbo_test_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun `multi-threaded HTTP 206 segmented download assembles exact payload and SHA-256`() = runTest {
        val payloadSize = 2 * 1024 * 1024 // 2 MB real binary payload
        val payload = Random(42).nextBytes(payloadSize)
        val expectedSha = sha256Hex(payload)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Length", payload.size)
                        .addHeader("Accept-Ranges", "bytes")
                        .addHeader("ETag", "\"etag-v1\"")
                        .addHeader("Content-Disposition", "attachment; filename=\"payload.bin\"")
                }
                val rangeHeader = request.getHeader("Range")
                if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                    val parts = rangeHeader.removePrefix("bytes=").split("-")
                    val start = parts[0].toLong().toInt()
                    val end = parts[1].toLong().toInt().coerceAtMost(payload.size - 1)
                    val slice = payload.copyOfRange(start, end + 1)
                    return MockResponse()
                        .setResponseCode(206)
                        .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                        .addHeader("Content-Length", slice.size)
                        .addHeader("ETag", "\"etag-v1\"")
                        .setBody(Buffer().write(slice))
                }
                return MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Length", payload.size)
                    .setBody(Buffer().write(payload))
            }
        }

        val url = server.url("/payload.bin").toString()
        val client = HttpClientProvider.createClient()
        val validator = DownloadValidator()
        val detector = RangeDetector(client, validator)
        val metadata = detector.probe(url)

        assertTrue(metadata.supportsRange)
        assertEquals(payload.size.toLong(), metadata.contentLength)
        assertEquals("payload.bin", metadata.filename)

        val segmentManager = SegmentManager()
        val segments = segmentManager.createInitialSegments(
            downloadId = 10L,
            totalBytes = metadata.contentLength,
            requestedConnections = 8,
            supportsRange = true
        )
        assertEquals(8, segments.size)

        val outFile = File(tempDir, "assembled.part")
        val writer = FileWriter(outFile)
        writer.open(metadata.contentLength)

        val worker = DownloadWorker(client, validator, RetryManager())
        val states = segments.map { MutableSegmentState(it) }

        states.map { segState ->
            async {
                worker.downloadSegment(
                    url = url,
                    expectedTotalBytes = metadata.contentLength,
                    ifRangeValidator = metadata.etag,
                    segmentState = segState,
                    fileWriter = writer,
                    onBytesWritten = {},
                    onFailureTelemetry = {},
                    onCheckpoint = {}
                )
            }
        }.awaitAll()

        writer.close()

        val verification = validator.verifyCompletedTempFile(
            tempFile = outFile,
            expectedTotalBytes = metadata.contentLength,
            segments = states.map { it.toSnapshot() },
            expectedSha256 = expectedSha
        )

        assertTrue(verification.isValid)
        assertEquals(true, verification.cryptographicMatch)
        assertArrayEquals(payload, outFile.readBytes())
    }

    @Test
    fun `server without Range support falls back cleanly to single connection`() = runTest {
        val payload = Random(7).nextBytes(128 * 1024)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Length", payload.size)
                }
                // Always returns 200 OK ignoring Range header
                return MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Length", payload.size)
                    .setBody(Buffer().write(payload))
            }
        }

        val url = server.url("/no-range.dat").toString()
        val client = HttpClientProvider.createClient()
        val validator = DownloadValidator()
        val detector = RangeDetector(client, validator)
        val meta = detector.probe(url)

        assertFalse("Server returning 200 on Range probe must set supportsRange=false", meta.supportsRange)

        val outFile = File(tempDir, "single.part")
        val writer = FileWriter(outFile)
        writer.open(meta.contentLength)
        val seg = SegmentManager().createInitialSegments(11L, meta.contentLength, 1, supportsRange = false).first()
        val segState = MutableSegmentState(seg)
        val worker = DownloadWorker(client, validator, RetryManager())

        val written = worker.downloadSingleConnection(
            url = url,
            segmentState = segState,
            fileWriter = writer,
            onBytesWritten = {},
            onCheckpoint = {}
        )
        writer.close()

        assertEquals(payload.size.toLong(), written)
        assertEquals(SegmentStatus.COMPLETED, segState.status)
        assertArrayEquals(payload, outFile.readBytes())
    }

    @Test
    fun `HTTP 429 rate limit triggers retry with backoff and succeeds on recovery`() = runTest {
        val payload = Random(99).nextBytes(64 * 1024)
        val rangeCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Length", payload.size)
                        .addHeader("Accept-Ranges", "bytes")
                }
                val callNum = rangeCalls.incrementAndGet()
                if (callNum == 1) {
                    return MockResponse()
                        .setResponseCode(429)
                        .addHeader("Retry-After", "1")
                }
                return MockResponse()
                    .setResponseCode(206)
                    .addHeader("Content-Range", "bytes 0-${payload.size - 1}/${payload.size}")
                    .addHeader("Content-Length", payload.size)
                    .setBody(Buffer().write(payload))
            }
        }

        val url = server.url("/rate-limited.bin").toString()
        val client = HttpClientProvider.createClient()
        val validator = DownloadValidator()
        val retryManager = RetryManager(maxRetriesPerSegment = 3, baseDelayMs = 50L, maxDelayMs = 200L)
        val worker = DownloadWorker(client, validator, retryManager)

        val outFile = File(tempDir, "retried.part")
        val writer = FileWriter(outFile)
        writer.open(payload.size.toLong())
        val segState = MutableSegmentState(
            SegmentManager().createInitialSegments(12L, payload.size.toLong(), 1, true).first()
        )

        val rateLimitObserved = AtomicInteger(0)
        worker.downloadSegment(
            url = url,
            expectedTotalBytes = payload.size.toLong(),
            ifRangeValidator = null,
            segmentState = segState,
            fileWriter = writer,
            onBytesWritten = {},
            onFailureTelemetry = { is429 -> if (is429) rateLimitObserved.incrementAndGet() },
            onCheckpoint = {}
        )
        writer.close()

        assertTrue(rateLimitObserved.get() >= 1)
        assertEquals(SegmentStatus.COMPLETED, segState.status)
        assertArrayEquals(payload, outFile.readBytes())
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
