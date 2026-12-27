package com.turbo.download.download.engine

import com.turbo.download.download.retry.RetryManager
import com.turbo.download.download.validation.DownloadErrorMapper
import com.turbo.download.download.validation.DownloadException
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.SegmentStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MutableSegmentState(
    initial: DownloadSegment
) {
    val downloadId: Long = initial.downloadId
    val segmentIndex: Int = initial.segmentIndex
    val startByte: Long = initial.startByte
    val endByte: AtomicLong = AtomicLong(initial.endByte)
    val downloadedBytes: AtomicLong = AtomicLong(initial.downloadedBytes)
    val retryCount: AtomicInteger = AtomicInteger(initial.retryCount)
    @Volatile
    var status: SegmentStatus = initial.status
    @Volatile
    var lastError: String? = initial.lastError

    fun remainingBytes(): Long {
        val end = endByte.get()
        if (end < startByte) return 0L
        val total = end - startByte + 1L
        return (total - downloadedBytes.get()).coerceAtLeast(0L)
    }

    fun toSnapshot(): DownloadSegment = DownloadSegment(
        downloadId = downloadId,
        segmentIndex = segmentIndex,
        startByte = startByte,
        endByte = endByte.get(),
        downloadedBytes = downloadedBytes.get(),
        status = status,
        retryCount = retryCount.get(),
        lastError = lastError
    )
}

class DownloadWorker(
    private val okHttpClient: OkHttpClient,
    private val validator: DownloadValidator,
    private val retryManager: RetryManager
) {

    companion object {
        private const val BUFFER_SIZE_BYTES = 32 * 1024 // Bounded 32 KB streaming buffer per worker
    }

    /**
     * Executes a single byte-range segment with strict HTTP 206 + Content-Range verification,
     * dynamic end-byte checks (for safe midpoint splitting), and exponential backoff retries.
     */
    suspend fun downloadSegment(
        url: String,
        expectedTotalBytes: Long,
        ifRangeValidator: String?,
        segmentState: MutableSegmentState,
        fileWriter: FileWriter,
        onBytesWritten: (Long) -> Unit,
        onFailureTelemetry: (isRateLimited: Boolean) -> Unit,
        onCheckpoint: suspend (MutableSegmentState) -> Unit
    ) {
        var attempt = segmentState.retryCount.get()

        while (true) {
            currentCoroutineContext().ensureActive()
            val targetEnd = segmentState.endByte.get()
            val alreadyDone = segmentState.downloadedBytes.get()
            val requestStart = segmentState.startByte + alreadyDone

            if (requestStart > targetEnd) {
                segmentState.status = SegmentStatus.COMPLETED
                segmentState.lastError = null
                onCheckpoint(segmentState)
                return
            }

            segmentState.status = SegmentStatus.DOWNLOADING
            var activeCall: Call? = null
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$requestStart-$targetEnd")
                    .get()

                if (!ifRangeValidator.isNullOrBlank()) {
                    reqBuilder.header("If-Range", ifRangeValidator)
                }

                activeCall = okHttpClient.newCall(reqBuilder.build())
                activeCall.execute().use { response ->
                    val code = response.code
                    if (code == 429 || code == 503) {
                        throw DownloadErrorMapper.fromHttpCode(code, response.header("Retry-After"))
                    }
                    if (code == 200 && !ifRangeValidator.isNullOrBlank()) {
                        // Server ignored If-Range because file changed OR server doesn't support Range
                        throw DownloadException.ResourceChanged(
                            "Server returned HTTP 200 instead of 206; remote file changed or Range unsupported."
                        )
                    }

                    // Strict 206 + Content-Range validation (never treats HTTP 200 as partial content)
                    validator.validatePartialResponse(
                        httpCode = code,
                        contentRangeHeader = response.header("Content-Range"),
                        requestedStart = requestStart,
                        requestedEnd = targetEnd,
                        expectedTotalBytes = expectedTotalBytes
                    )

                    val body = response.body
                        ?: throw DownloadException.NetworkFailure("Empty HTTP response body for segment #${segmentState.segmentIndex}.")

                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    var writeOffset = requestStart
                    var bytesSinceLastCheckpoint = 0L

                    body.byteStream().use { stream ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val currentLimitEnd = segmentState.endByte.get()
                            val bytesLeftInSegment = (currentLimitEnd - writeOffset + 1L)
                            if (bytesLeftInSegment <= 0L) {
                                // Segment endByte was safely shrunk by a dynamic split
                                activeCall.cancel()
                                break
                            }

                            val toRead = minOf(buffer.size.toLong(), bytesLeftInSegment).toInt()
                            val read = stream.read(buffer, 0, toRead)
                            if (read == -1) break
                            if (read == 0) continue

                            val refreshedEnd = segmentState.endByte.get()
                            val allowedToWrite = minOf(read.toLong(), (refreshedEnd - writeOffset + 1L)).toInt()
                            if (allowedToWrite <= 0) {
                                activeCall.cancel()
                                break
                            }

                            fileWriter.writeAt(
                                offset = writeOffset,
                                buffer = buffer,
                                length = allowedToWrite,
                                allowedMinOffset = segmentState.startByte,
                                allowedMaxOffset = refreshedEnd
                            )

                            writeOffset += allowedToWrite
                            segmentState.downloadedBytes.addAndGet(allowedToWrite.toLong())
                            onBytesWritten(allowedToWrite.toLong())
                            bytesSinceLastCheckpoint += allowedToWrite

                            if (bytesSinceLastCheckpoint >= 256L * 1024L) {
                                bytesSinceLastCheckpoint = 0L
                                onCheckpoint(segmentState)
                            }
                        }
                    }
                }

                // Verify we reached our exact assigned end byte
                val finalEnd = segmentState.endByte.get()
                val expectedSegBytes = finalEnd - segmentState.startByte + 1L
                if (segmentState.downloadedBytes.get() >= expectedSegBytes) {
                    segmentState.status = SegmentStatus.COMPLETED
                    segmentState.lastError = null
                    onCheckpoint(segmentState)
                    return
                } else {
                    throw DownloadException.NetworkFailure(
                        "Connection closed prematurely for segment #${segmentState.segmentIndex} (${segmentState.downloadedBytes.get()}/$expectedSegBytes bytes)."
                    )
                }
            } catch (ce: CancellationException) {
                activeCall?.cancel()
                if (segmentState.status != SegmentStatus.COMPLETED) {
                    segmentState.status = SegmentStatus.PAUSED
                }
                throw ce
            } catch (t: Throwable) {
                activeCall?.cancel()
                val mapped = DownloadErrorMapper.fromThrowable(t)
                segmentState.lastError = mapped.userMessage
                onFailureTelemetry(mapped.isRateLimited)

                val decision = retryManager.decide(attempt, mapped)
                if (!decision.shouldRetry) {
                    segmentState.status = SegmentStatus.FAILED
                    onCheckpoint(segmentState)
                    throw mapped
                }

                attempt++
                segmentState.retryCount.set(attempt)
                onCheckpoint(segmentState)
                delay(decision.delayMs)
            }
        }
    }

    /**
     * Single-connection streaming download for servers that do NOT support HTTP Range
     * or have unknown Content-Length.
     */
    suspend fun downloadSingleConnection(
        url: String,
        segmentState: MutableSegmentState,
        fileWriter: FileWriter,
        onBytesWritten: (Long) -> Unit,
        onCheckpoint: suspend (MutableSegmentState) -> Unit
    ): Long {
        var attempt = segmentState.retryCount.get()

        while (true) {
            currentCoroutineContext().ensureActive()
            segmentState.status = SegmentStatus.DOWNLOADING
            segmentState.downloadedBytes.set(0L)

            var activeCall: Call? = null
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                activeCall = okHttpClient.newCall(request)
                var totalWritten = 0L

                activeCall.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw DownloadErrorMapper.fromHttpCode(response.code, response.header("Retry-After"))
                    }

                    val body = response.body
                        ?: throw DownloadException.NetworkFailure("Server returned an empty response body.")

                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    var bytesSinceCheckpoint = 0L

                    body.byteStream().use { stream ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = stream.read(buffer)
                            if (read == -1) break
                            if (read == 0) continue

                            fileWriter.writeAt(
                                offset = totalWritten,
                                buffer = buffer,
                                length = read,
                                allowedMinOffset = 0L,
                                allowedMaxOffset = -1L
                            )
                            totalWritten += read
                            segmentState.downloadedBytes.set(totalWritten)
                            onBytesWritten(read.toLong())
                            bytesSinceCheckpoint += read

                            if (bytesSinceCheckpoint >= 256L * 1024L) {
                                bytesSinceCheckpoint = 0L
                                onCheckpoint(segmentState)
                            }
                        }
                    }
                }

                if (totalWritten > 0L) {
                    segmentState.endByte.set(totalWritten - 1L)
                }
                segmentState.status = SegmentStatus.COMPLETED
                segmentState.lastError = null
                onCheckpoint(segmentState)
                return totalWritten
            } catch (ce: CancellationException) {
                activeCall?.cancel()
                if (segmentState.status != SegmentStatus.COMPLETED) {
                    segmentState.status = SegmentStatus.PAUSED
                }
                throw ce
            } catch (t: Throwable) {
                activeCall?.cancel()
                val mapped = DownloadErrorMapper.fromThrowable(t)
                segmentState.lastError = mapped.userMessage

                val decision = retryManager.decide(attempt, mapped)
                if (!decision.shouldRetry) {
                    segmentState.status = SegmentStatus.FAILED
                    onCheckpoint(segmentState)
                    throw mapped
                }

                attempt++
                segmentState.retryCount.set(attempt)
                onCheckpoint(segmentState)
                delay(decision.delayMs)
            }
        }
    }
}
