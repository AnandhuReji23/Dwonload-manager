package com.turbo.download.download.engine

import com.turbo.download.download.optimizer.ConnectionOptimizer
import com.turbo.download.download.optimizer.OptimizationInput
import com.turbo.download.download.retry.RetryManager
import com.turbo.download.download.scheduler.SegmentScheduler
import com.turbo.download.download.segments.SegmentManager
import com.turbo.download.download.validation.DownloadErrorMapper
import com.turbo.download.download.validation.DownloadException
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.LiveDownloadMetrics
import com.turbo.download.domain.model.SegmentStatus
import com.turbo.download.domain.repository.DownloadRepository
import com.turbo.download.network.NetworkMonitor
import com.turbo.download.network.UrlValidator
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class DownloadEngine(
    private val repository: DownloadRepository,
    private val okHttpClient: OkHttpClient,
    private val storageManager: StorageManager,
    private val networkMonitor: NetworkMonitor,
    private val segmentScheduler: SegmentScheduler,
    private val rangeDetector: RangeDetector = RangeDetector(okHttpClient),
    private val segmentManager: SegmentManager = SegmentManager(),
    private val connectionOptimizer: ConnectionOptimizer = ConnectionOptimizer(),
    private val validator: DownloadValidator = DownloadValidator(),
    private val retryManager: RetryManager = RetryManager()
) {
    private val fileAssembler = FileAssembler(validator, storageManager)
    private val worker = DownloadWorker(okHttpClient, validator, retryManager)

    suspend fun executeDownload(
        downloadId: Long,
        settings: AppSettings
    ) {
        val initialRecord = repository.getDownloadById(downloadId) ?: return
        val validationError = UrlValidator.validateUrlError(initialRecord.url)
        if (validationError != null) {
            repository.updateStatus(downloadId, DownloadStatus.FAILED, validationError)
            return
        }

        if (!networkMonitor.isDownloadAllowed(settings.wifiOnly)) {
            val msg = if (settings.wifiOnly) {
                "Waiting for Wi-Fi connection (Wi-Fi only mode is enabled in Settings)."
            } else {
                "Network unavailable. Waiting for internet connectivity."
            }
            repository.updateStatus(downloadId, DownloadStatus.PAUSED, msg)
            return
        }

        repository.updateStatus(downloadId, DownloadStatus.CONNECTING, null)

        val existingSegments = repository.getSegments(downloadId)
        val tempFile = initialRecord.tempFilePath?.let { File(it) } ?: storageManager.getTempFile(downloadId)
        val isResuming = existingSegments.isNotEmpty() && tempFile.exists()

        // Step 1-4: Probe remote server, detect Range support, size, ETag / Last-Modified
        val metadata = try {
            rangeDetector.probe(initialRecord.url)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val mapped = DownloadErrorMapper.fromThrowable(t)
            repository.updateStatus(downloadId, DownloadStatus.FAILED, mapped.userMessage)
            return
        }

        // Check if remote resource changed since previous pause/crash
        var restartReason: String? = null
        val resourceChanged = isResuming && rangeDetector.hasRemoteResourceChanged(
            previousEtag = initialRecord.etag,
            previousLastModified = initialRecord.lastModified,
            previousTotalBytes = initialRecord.totalBytes,
            fresh = metadata
        )

        val canResumeExisting = isResuming &&
            !resourceChanged &&
            metadata.supportsRange &&
            metadata.contentLength > 0L &&
            existingSegments.all { it.endByte >= it.startByte && it.endByte < metadata.contentLength }

        if (isResuming && !canResumeExisting) {
            restartReason = when {
                resourceChanged -> "Remote file changed on server (ETag/Last-Modified/size mismatch). Restarted cleanly."
                !metadata.supportsRange -> "Server does not support byte-range resume. Restarted from beginning."
                else -> "Incomplete previous state detected. Restarted safely."
            }
            if (tempFile.exists()) tempFile.delete()
        }

        // Resolve effective destination (per-download override or configured Settings destination)
        val effectiveCustomTreeUri = initialRecord.customDestinationTreeUri ?: settings.customTreeUri
        val effectiveDestination = if (!effectiveCustomTreeUri.isNullOrBlank()) {
            DownloadLocationConfig(
                destinationType = DestinationType.CUSTOM_SAF,
                treeUri = effectiveCustomTreeUri
            )
        } else {
            DownloadLocationConfig.default()
        }

        // Check destination accessibility & available storage BEFORE allocating or downloading
        val remainingNeeded = if (canResumeExisting) {
            (metadata.contentLength - tempFile.length()).coerceAtLeast(0L)
        } else {
            metadata.contentLength.coerceAtLeast(0L)
        }
        try {
            storageManager.ensureEnoughSpace(remainingNeeded, effectiveDestination)
        } catch (t: Throwable) {
            val mapped = DownloadErrorMapper.fromThrowable(t)
            repository.updateStatus(downloadId, DownloadStatus.FAILED, mapped.userMessage)
            return
        }

        // Preserve user-chosen filename if already set, otherwise adopt inferred filename
        val effectiveFilename = if (initialRecord.filename.isNotBlank() && initialRecord.filename != "download") {
            initialRecord.filename
        } else {
            metadata.filename
        }

        // Step 5: Choose connection allocation (existing active/paused download keeps its mode;
        // newly created download uses settings.connectionMode + manualConnectionCount)
        val effectiveSettings = settings.copy(connectionMode = initialRecord.connectionMode)
        val initialTargetConnections = if (canResumeExisting) {
            initialRecord.actualConnectionCount.coerceIn(1, 32)
        } else {
            connectionOptimizer.chooseInitialConnections(
                settings = effectiveSettings,
                totalBytes = metadata.contentLength,
                supportsRange = metadata.supportsRange,
                networkState = networkMonitor.currentState(),
                availableBudget = segmentScheduler.availablePermits()
            )
        }

        // Step 6: Prepare or restore non-overlapping segments
        val segmentsToRun = if (canResumeExisting) {
            existingSegments
        } else {
            val freshSegments = segmentManager.createInitialSegments(
                downloadId = downloadId,
                totalBytes = metadata.contentLength,
                requestedConnections = initialTargetConnections,
                supportsRange = metadata.supportsRange
            )
            repository.replaceSegments(downloadId, freshSegments)
            freshSegments
        }

        repository.updateMetadata(
            downloadId = downloadId,
            resolvedUrl = metadata.resolvedUrl,
            filename = effectiveFilename,
            mimeType = metadata.mimeType,
            totalBytes = metadata.contentLength,
            etag = metadata.etag,
            lastModified = metadata.lastModified,
            supportsRange = metadata.supportsRange,
            tempFilePath = tempFile.absolutePath,
            connectionCount = segmentsToRun.size
        )

        repository.updateStatus(downloadId, DownloadStatus.DOWNLOADING, restartReason)

        val priorElapsedMs = if (canResumeExisting) initialRecord.elapsedMs else 0L
        val sessionStartMs = System.currentTimeMillis()
        val initialDownloaded = segmentsToRun.sumOf { it.downloadedBytes }
        val totalBytesDownloaded = AtomicLong(initialDownloaded)
        val recentFailureCounter = AtomicInteger(0)
        val rateLimitCounter = AtomicInteger(0)
        val activeWorkerCount = AtomicInteger(0)

        val segmentStates = ConcurrentHashMap<Int, MutableSegmentState>()
        segmentsToRun.forEach { seg ->
            segmentStates[seg.segmentIndex] = MutableSegmentState(seg)
        }
        val nextSegmentIdx = AtomicInteger((segmentsToRun.maxOfOrNull { it.segmentIndex } ?: -1) + 1)
        val splitMutex = Mutex()
        val targetConnections = AtomicInteger(initialTargetConnections)

        val fileWriter = FileWriter(tempFile)
        try {
            fileWriter.open(if (metadata.contentLength > 0L) metadata.contentLength else 0L)

            if (!metadata.supportsRange || metadata.contentLength <= 0L) {
                // Single-connection streaming path (when Range is unsupported or size unknown)
                runSingleConnectionDownload(
                    downloadId = downloadId,
                    url = metadata.resolvedUrl,
                    knownTotalBytes = metadata.contentLength,
                    segmentState = segmentStates.getValue(0),
                    fileWriter = fileWriter,
                    totalBytesDownloaded = totalBytesDownloaded,
                    priorElapsedMs = priorElapsedMs,
                    sessionStartMs = sessionStartMs
                )
            } else {
                // Multi-threaded segmented HTTP 206 download path
                runSegmentedDownload(
                    downloadId = downloadId,
                    url = metadata.resolvedUrl,
                    totalBytes = metadata.contentLength,
                    ifRangeValidator = metadata.etag ?: metadata.lastModified,
                    connectionMode = initialRecord.connectionMode,
                    dynamicEnabled = settings.dynamicOptimizationEnabled,
                    segmentStates = segmentStates,
                    nextSegmentIdx = nextSegmentIdx,
                    targetConnections = targetConnections,
                    activeWorkerCount = activeWorkerCount,
                    totalBytesDownloaded = totalBytesDownloaded,
                    recentFailureCounter = recentFailureCounter,
                    rateLimitCounter = rateLimitCounter,
                    splitMutex = splitMutex,
                    fileWriter = fileWriter,
                    priorElapsedMs = priorElapsedMs,
                    sessionStartMs = sessionStartMs
                )
            }

            fileWriter.flushToDisk()
            fileWriter.close()

            // Step 10 & 11: Verify file integrity and finalize atomically into Scoped Storage
            repository.updateStatus(downloadId, DownloadStatus.VERIFYING, null)
            val finalSnapshots = segmentStates.values.map { it.toSnapshot() }.sortedBy { it.segmentIndex }
            val expectedSize = if (metadata.contentLength > 0L) {
                metadata.contentLength
            } else {
                totalBytesDownloaded.get()
            }

            repository.updateStatus(downloadId, DownloadStatus.ASSEMBLING, null)
            val assemblyOutcome = fileAssembler.verifyAndFinalize(
                tempFile = tempFile,
                desiredFilename = effectiveFilename,
                mimeType = metadata.mimeType,
                expectedTotalBytes = expectedSize,
                segments = finalSnapshots,
                expectedSha256 = initialRecord.expectedSha256,
                customTreeUri = effectiveCustomTreeUri
            )

            // Step 12: Mark COMPLETED strictly AFTER validation & finalization succeed
            val totalElapsed = priorElapsedMs + (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(1L)
            repository.markCompleted(
                downloadId = downloadId,
                finalBytes = assemblyOutcome.finalizedFile.byteCount,
                destinationUri = assemblyOutcome.finalizedFile.destinationUri,
                finalFilename = assemblyOutcome.finalizedFile.finalFilename,
                verifiedSha256 = assemblyOutcome.verifiedSha256,
                elapsedMs = totalElapsed
            )
        } catch (ce: CancellationException) {
            // Immediate safe pause/cancel checkpointing
            withContext(NonCancellable) {
                fileWriter.flushToDisk()
                fileWriter.close()
                persistAllSegmentStates(downloadId, segmentStates, totalBytesDownloaded.get(), priorElapsedMs + (System.currentTimeMillis() - sessionStartMs))
                repository.clearLiveMetrics(downloadId)
            }
            throw ce
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                fileWriter.flushToDisk()
                fileWriter.close()
                val mapped = DownloadErrorMapper.fromThrowable(t)
                if (mapped is DownloadException.RangeNotSupported && metadata.supportsRange) {
                    // Server claimed Range support in probe but rejected Range in segment fetch -> clean fallback to single connection
                    if (tempFile.exists()) tempFile.delete()
                    executeFallbackSingleConnection(
                        downloadId = downloadId,
                        url = metadata.resolvedUrl,
                        filename = effectiveFilename,
                        mimeType = metadata.mimeType,
                        customTreeUri = effectiveCustomTreeUri,
                        expectedSha256 = initialRecord.expectedSha256
                    )
                } else {
                    persistAllSegmentStates(downloadId, segmentStates, totalBytesDownloaded.get(), priorElapsedMs + (System.currentTimeMillis() - sessionStartMs))
                    repository.updateStatus(downloadId, DownloadStatus.FAILED, mapped.userMessage)
                }
            }
        }
    }

    private suspend fun executeFallbackSingleConnection(
        downloadId: Long,
        url: String,
        filename: String,
        mimeType: String,
        customTreeUri: String?,
        expectedSha256: String?
    ) {
        val tempFile = storageManager.getTempFile(downloadId)
        val fallbackSegment = segmentManager.createInitialSegments(downloadId, -1L, 1, supportsRange = false).first()
        repository.replaceSegments(downloadId, listOf(fallbackSegment))
        repository.updateMetadata(
            downloadId = downloadId,
            resolvedUrl = url,
            filename = filename,
            mimeType = mimeType,
            totalBytes = -1L,
            etag = null,
            lastModified = null,
            supportsRange = false,
            tempFilePath = tempFile.absolutePath,
            connectionCount = 1
        )
        repository.updateStatus(
            downloadId,
            DownloadStatus.DOWNLOADING,
            "Server rejected byte-range requests; switched automatically to single-connection mode."
        )

        val segState = MutableSegmentState(fallbackSegment)
        val downloaded = AtomicLong(0L)
        val startMs = System.currentTimeMillis()
        val writer = FileWriter(tempFile)
        try {
            writer.open(0L)
            val totalWritten = runSingleConnectionDownload(
                downloadId = downloadId,
                url = url,
                knownTotalBytes = -1L,
                segmentState = segState,
                fileWriter = writer,
                totalBytesDownloaded = downloaded,
                priorElapsedMs = 0L,
                sessionStartMs = startMs
            )
            writer.flushToDisk()
            writer.close()

            repository.updateStatus(downloadId, DownloadStatus.VERIFYING, null)
            val outcome = fileAssembler.verifyAndFinalize(
                tempFile = tempFile,
                desiredFilename = filename,
                mimeType = mimeType,
                expectedTotalBytes = totalWritten,
                segments = listOf(segState.toSnapshot()),
                expectedSha256 = expectedSha256,
                customTreeUri = customTreeUri
            )
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            repository.markCompleted(
                downloadId = downloadId,
                finalBytes = outcome.finalizedFile.byteCount,
                destinationUri = outcome.finalizedFile.destinationUri,
                finalFilename = outcome.finalizedFile.finalFilename,
                verifiedSha256 = outcome.verifiedSha256,
                elapsedMs = elapsed
            )
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                writer.close()
                repository.clearLiveMetrics(downloadId)
            }
            throw ce
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                writer.close()
                val mapped = DownloadErrorMapper.fromThrowable(t)
                repository.updateStatus(downloadId, DownloadStatus.FAILED, mapped.userMessage)
            }
        }
    }

    private suspend fun runSingleConnectionDownload(
        downloadId: Long,
        url: String,
        knownTotalBytes: Long,
        segmentState: MutableSegmentState,
        fileWriter: FileWriter,
        totalBytesDownloaded: AtomicLong,
        priorElapsedMs: Long,
        sessionStartMs: Long
    ): Long = coroutineScope {
        val telemetryJob = launchTelemetryLoop(
            downloadId = downloadId,
            totalBytes = knownTotalBytes,
            totalBytesDownloaded = totalBytesDownloaded,
            activeWorkerCount = AtomicInteger(1),
            priorElapsedMs = priorElapsedMs,
            sessionStartMs = sessionStartMs,
            onDynamicTick = null
        )

        try {
            segmentScheduler.withConnectionPermit {
                withContext(segmentScheduler.workerDispatcher) {
                    worker.downloadSingleConnection(
                        url = url,
                        segmentState = segmentState,
                        fileWriter = fileWriter,
                        onBytesWritten = { delta -> totalBytesDownloaded.addAndGet(delta) },
                        onCheckpoint = { st ->
                            repository.updateSegmentProgress(
                                downloadId = st.downloadId,
                                segmentIndex = st.segmentIndex,
                                downloadedBytes = st.downloadedBytes.get(),
                                status = st.status,
                                retryCount = st.retryCount.get(),
                                lastError = st.lastError
                            )
                        }
                    )
                }
            }
        } finally {
            telemetryJob.cancel()
        }
    }

    private suspend fun runSegmentedDownload(
        downloadId: Long,
        url: String,
        totalBytes: Long,
        ifRangeValidator: String?,
        connectionMode: ConnectionMode,
        dynamicEnabled: Boolean,
        segmentStates: ConcurrentHashMap<Int, MutableSegmentState>,
        nextSegmentIdx: AtomicInteger,
        targetConnections: AtomicInteger,
        activeWorkerCount: AtomicInteger,
        totalBytesDownloaded: AtomicLong,
        recentFailureCounter: AtomicInteger,
        rateLimitCounter: AtomicInteger,
        splitMutex: Mutex,
        fileWriter: FileWriter,
        priorElapsedMs: Long,
        sessionStartMs: Long
    ) = coroutineScope {
        val activeJobs = ConcurrentHashMap<Int, Job>()
        var previousSampleSpeed = 0L
        var tickCount = 0

        fun launchWorkerForSegment(segState: MutableSegmentState): Job {
            return launch(segmentScheduler.workerDispatcher) {
                segmentScheduler.withConnectionPermit {
                    activeWorkerCount.incrementAndGet()
                    try {
                        worker.downloadSegment(
                            url = url,
                            expectedTotalBytes = totalBytes,
                            ifRangeValidator = ifRangeValidator,
                            segmentState = segState,
                            fileWriter = fileWriter,
                            onBytesWritten = { delta -> totalBytesDownloaded.addAndGet(delta) },
                            onFailureTelemetry = { isRateLimited ->
                                recentFailureCounter.incrementAndGet()
                                if (isRateLimited) rateLimitCounter.incrementAndGet()
                            },
                            onCheckpoint = { st ->
                                repository.updateSegmentProgress(
                                    downloadId = st.downloadId,
                                    segmentIndex = st.segmentIndex,
                                    downloadedBytes = st.downloadedBytes.get(),
                                    status = st.status,
                                    retryCount = st.retryCount.get(),
                                    lastError = st.lastError
                                )
                            }
                        )
                    } finally {
                        activeWorkerCount.decrementAndGet()
                        activeJobs.remove(segState.segmentIndex)
                    }
                }
            }
        }

        // Launch workers for all pending/incomplete segments
        segmentStates.values
            .filter { it.status != SegmentStatus.COMPLETED }
            .sortedBy { it.segmentIndex }
            .forEach { seg ->
                activeJobs[seg.segmentIndex] = launchWorkerForSegment(seg)
            }

        val telemetryJob = launchTelemetryLoop(
            downloadId = downloadId,
            totalBytes = totalBytes,
            totalBytesDownloaded = totalBytesDownloaded,
            activeWorkerCount = activeWorkerCount,
            priorElapsedMs = priorElapsedMs,
            sessionStartMs = sessionStartMs,
            onDynamicTick = { currentSpeed ->
                tickCount++
                // Evaluate dynamic scaling every 3 seconds when Dynamic mode is active
                if (connectionMode == ConnectionMode.DYNAMIC && dynamicEnabled && tickCount % 6 == 0) {
                    val failures = recentFailureCounter.getAndSet(0)
                    val rateLimits = rateLimitCounter.getAndSet(0)
                    val remaining = (totalBytes - totalBytesDownloaded.get()).coerceAtLeast(0L)
                    val desired = connectionOptimizer.evaluateDynamicAdjustment(
                        OptimizationInput(
                            currentConnections = activeWorkerCount.get().coerceAtLeast(1),
                            currentSpeedBytesPerSec = currentSpeed,
                            previousSpeedBytesPerSec = previousSampleSpeed,
                            recentFailures = failures,
                            rateLimitedEvents = rateLimits,
                            remainingBytes = remaining,
                            networkState = networkMonitor.currentState(),
                            availableBudget = segmentScheduler.availablePermits() + activeWorkerCount.get()
                        )
                    )
                    previousSampleSpeed = currentSpeed
                    targetConnections.set(desired)

                    // If optimizer recommends more connections, safely split the largest unfinished segment
                    if (desired > activeJobs.size && remaining > SegmentManager.MIN_REMAINING_FOR_SPLIT_BYTES) {
                        val toSpawn = (desired - activeJobs.size).coerceAtMost(2)
                        repeat(toSpawn) {
                            splitMutex.withLock {
                                val largest = segmentStates.values
                                    .filter { it.status != SegmentStatus.COMPLETED }
                                    .maxByOrNull { it.remainingBytes() }

                                if (largest != null) {
                                    val newIndex = nextSegmentIdx.getAndIncrement()
                                    val split = segmentManager.computeDynamicSplit(
                                        candidate = largest.toSnapshot(),
                                        nextSegmentIndex = newIndex,
                                        currentDownloadedBytes = largest.downloadedBytes.get()
                                    )
                                    if (split != null) {
                                        val (newEndForExisting, newSegment) = split
                                        // Shrink existing segment endByte atomically BEFORE launching the new worker
                                        largest.endByte.set(newEndForExisting)
                                        repository.updateSegmentEndByte(downloadId, largest.segmentIndex, newEndForExisting)
                                        repository.insertSegment(newSegment)
                                        val newMutable = MutableSegmentState(newSegment)
                                        segmentStates[newIndex] = newMutable
                                        activeJobs[newIndex] = launchWorkerForSegment(newMutable)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        )

        try {
            // Wait until every launched worker (including dynamically spawned splits) completes
            while (true) {
                val snapshotJobs = activeJobs.values.toList()
                if (snapshotJobs.isEmpty()) break
                snapshotJobs.forEach { it.join() }
            }
        } finally {
            telemetryJob.cancel()
        }
    }

    private fun CoroutineScope.launchTelemetryLoop(
        downloadId: Long,
        totalBytes: Long,
        totalBytesDownloaded: AtomicLong,
        activeWorkerCount: AtomicInteger,
        priorElapsedMs: Long,
        sessionStartMs: Long,
        onDynamicTick: (suspend (Long) -> Unit)?
    ): Job = launch {
        var lastBytes = totalBytesDownloaded.get()
        var lastTickMs = System.currentTimeMillis()
        var lastDbPersistMs = lastTickMs
        val speedWindow = ArrayDeque<Long>(6)

        while (isActive) {
            delay(500L)
            val now = System.currentTimeMillis()
            val dtMs = (now - lastTickMs).coerceAtLeast(1L)
            val currentBytes = totalBytesDownloaded.get()
            val deltaBytes = (currentBytes - lastBytes).coerceAtLeast(0L)
            val instantSpeed = (deltaBytes * 1000L) / dtMs

            if (speedWindow.size >= 6) speedWindow.removeFirst()
            speedWindow.addLast(instantSpeed)
            val smoothedSpeed = if (speedWindow.isNotEmpty()) speedWindow.sum() / speedWindow.size else 0L

            val totalElapsed = priorElapsedMs + (now - sessionStartMs).coerceAtLeast(1L)
            val avgSpeed = if (totalElapsed > 0L) (currentBytes * 1000L) / totalElapsed else 0L
            val eta = if (totalBytes > 0L && smoothedSpeed > 0L) {
                ((totalBytes - currentBytes).coerceAtLeast(0L) / smoothedSpeed)
            } else {
                null
            }
            val connectionsNow = activeWorkerCount.get().coerceAtLeast(1)

            repository.publishLiveMetrics(
                LiveDownloadMetrics(
                    downloadId = downloadId,
                    downloadedBytes = currentBytes,
                    totalBytes = totalBytes,
                    currentSpeedBytesPerSec = smoothedSpeed,
                    averageSpeedBytesPerSec = avgSpeed,
                    elapsedMs = totalElapsed,
                    etaSeconds = eta,
                    activeConnections = connectionsNow
                )
            )

            // Throttled Room persistence (~every 1200ms) to minimize flash wear & CPU overhead
            if (now - lastDbPersistMs >= 1200L) {
                lastDbPersistMs = now
                repository.updateDownloadProgress(
                    downloadId = downloadId,
                    downloadedBytes = currentBytes,
                    elapsedMs = totalElapsed,
                    connectionCount = connectionsNow
                )
            }

            onDynamicTick?.invoke(smoothedSpeed)

            lastBytes = currentBytes
            lastTickMs = now
        }
    }

    private suspend fun persistAllSegmentStates(
        downloadId: Long,
        segmentStates: ConcurrentHashMap<Int, MutableSegmentState>,
        downloadedBytes: Long,
        elapsedMs: Long
    ) {
        segmentStates.values.forEach { st ->
            repository.updateSegmentProgress(
                downloadId = downloadId,
                segmentIndex = st.segmentIndex,
                downloadedBytes = st.downloadedBytes.get(),
                status = st.status,
                retryCount = st.retryCount.get(),
                lastError = st.lastError
            )
        }
        repository.updateDownloadProgress(
            downloadId = downloadId,
            downloadedBytes = downloadedBytes,
            elapsedMs = elapsedMs,
            connectionCount = segmentStates.size.coerceAtLeast(1)
        )
    }
}
