package com.turbo.download.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.repository.DownloadRepository
import com.turbo.download.download.scheduler.SegmentScheduler
import com.turbo.download.network.UrlValidator
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Performs 100% on-device video-to-audio extraction and audio format conversion using Android's
 * native MediaExtractor, MediaMuxer, and MediaCodec APIs (Apache/Android SDK — zero GPL binaries,
 * zero external uploads, never modifies or deletes the original media file).
 */
class LocalAudioConverter(
    context: Context,
    private val segmentScheduler: SegmentScheduler,
    private val storageManager: StorageManager,
    private val repository: DownloadRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + segmentScheduler.mediaDispatcher)
    private val idGenerator = AtomicLong(1L)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    private val _tasks = MutableStateFlow<List<MediaConversionTask>>(emptyList())
    val tasks: StateFlow<List<MediaConversionTask>> = _tasks.asStateFlow()

    fun isEncoderAvailable(mimeType: String): Boolean {
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    fun isFormatSupportedOnDevice(format: AudioOutputFormat): Pair<Boolean, String?> {
        return when (format) {
            AudioOutputFormat.ORIGINAL,
            AudioOutputFormat.WAV -> true to null

            AudioOutputFormat.M4A,
            AudioOutputFormat.AAC -> {
                if (isEncoderAvailable(MediaFormat.MIMETYPE_AUDIO_AAC)) {
                    true to null
                } else {
                    false to "Device AAC encoder is unavailable."
                }
            }

            AudioOutputFormat.FLAC -> {
                if (isEncoderAvailable(MediaFormat.MIMETYPE_AUDIO_FLAC)) {
                    true to null
                } else {
                    false to "This Android device does not expose a native FLAC encoder. Choose WAV or Original instead."
                }
            }

            AudioOutputFormat.MP3 -> {
                if (isEncoderAvailable(MediaFormat.MIMETYPE_AUDIO_MPEG)) {
                    true to null
                } else {
                    false to "This Android device does not include a built-in MP3 encoder. Choose Original, M4A, AAC, or WAV instead."
                }
            }
        }
    }

    fun startConversion(
        source: AudioTrackMetadata,
        outputFormat: AudioOutputFormat,
        qualityPreset: AudioQualityPreset,
        desiredBaseFilename: String,
        destination: DownloadLocationConfig,
        onCompleted: (MediaConversionTask) -> Unit = {}
    ): Long {
        val taskId = idGenerator.getAndIncrement()
        val effectiveBitrate = when {
            outputFormat == AudioOutputFormat.ORIGINAL -> source.bitrateKbps
            outputFormat.isLosslessContainer -> null
            else -> MediaInspector.clampOutputBitrateKbps(
                requestedBitrateKbps = qualityPreset.bitrateKbps,
                sourceBitrateKbps = source.bitrateKbps,
                isSourceLossless = source.isSourceLossless
            )
        }

        val ext = resolveOutputExtension(outputFormat, source.audioMimeType)
        val mime = resolveOutputMime(outputFormat, source.audioMimeType)
        val cleanBase = UrlValidator.sanitizeFilename(
            desiredBaseFilename.trim().ifBlank { source.displayName.substringBeforeLast('.') }
        ).substringBeforeLast('.')
        val outputFilename = "$cleanBase.$ext"

        val initialTask = MediaConversionTask(
            id = taskId,
            sourceName = source.displayName,
            outputFilename = outputFilename,
            outputFormat = outputFormat,
            effectiveBitrateKbps = effectiveBitrate,
            sampleRateHz = source.sampleRateHz,
            sourceWasLossless = source.isSourceLossless,
            destinationLabel = destination.locationPath,
            mimeType = mime,
            status = MediaConversionStatus.QUEUED,
            statusNote = "Waiting for local audio conversion slot..."
        )
        _tasks.update { listOf(initialTask) + it.take(19) }

        val job = scope.launch {
            val stagingFile = File(
                File(appContext.filesDir, "turbo_media_temp").apply { if (!exists()) mkdirs() },
                "conv_${taskId}_${System.currentTimeMillis()}.$ext"
            )
            try {
                segmentScheduler.withMediaConversionPermit {
                    if (!source.hasAudioTrack) {
                        throw IOException("Selected media file does not contain an audio track.")
                    }
                    val (supported, reason) = isFormatSupportedOnDevice(outputFormat)
                    if (!supported) {
                        throw IOException(reason ?: "Format ${outputFormat.label} is not supported on this device.")
                    }

                    val health = storageManager.evaluateStorageHealth(destination)
                    if (!health.isAvailable) {
                        throw IOException(health.detailMessage)
                    }

                    when (outputFormat) {
                        AudioOutputFormat.ORIGINAL -> {
                            extractOriginalAudioWithoutReencode(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile
                            )
                        }

                        AudioOutputFormat.WAV -> {
                            decodeToWavPcm(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile
                            )
                        }

                        AudioOutputFormat.M4A -> {
                            transcodeToAacM4a(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile,
                                bitrateKbps = effectiveBitrate ?: 192
                            )
                        }

                        AudioOutputFormat.AAC -> {
                            transcodeToAdtsAac(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile,
                                bitrateKbps = effectiveBitrate ?: 192
                            )
                        }

                        AudioOutputFormat.FLAC -> {
                            transcodeToCodecRawFile(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile,
                                targetMime = MediaFormat.MIMETYPE_AUDIO_FLAC,
                                bitrateKbps = null
                            )
                        }

                        AudioOutputFormat.MP3 -> {
                            transcodeToCodecRawFile(
                                taskId = taskId,
                                source = source,
                                outFile = stagingFile,
                                targetMime = MediaFormat.MIMETYPE_AUDIO_MPEG,
                                bitrateKbps = effectiveBitrate ?: 192
                            )
                        }
                    }

                    coroutineContext.ensureActive()
                    updateTask(taskId) {
                        it.copy(
                            status = MediaConversionStatus.FINALIZING,
                            progressFraction = 0.98f,
                            statusNote = "Saving audio to ${destination.locationPath}..."
                        )
                    }

                    val finalized = storageManager.finalizeDownload(
                        tempFile = stagingFile,
                        desiredFilename = outputFilename,
                        mimeType = mime,
                        customTreeUri = if (destination.destinationType == DestinationType.CUSTOM_SAF) {
                            destination.treeUri
                        } else {
                            null
                        }
                    )

                    val now = System.currentTimeMillis()
                    repository.createDownload(
                        DownloadItem(
                            url = "local://converted/${finalized.finalFilename}",
                            filename = finalized.finalFilename,
                            mimeType = mime,
                            totalBytes = finalized.byteCount,
                            downloadedBytes = finalized.byteCount,
                            status = DownloadStatus.COMPLETED,
                            connectionMode = ConnectionMode.DYNAMIC,
                            actualConnectionCount = 1,
                            supportsRange = false,
                            destinationUri = finalized.destinationUri,
                            customDestinationTreeUri = destination.treeUri,
                            createdAt = now,
                            updatedAt = now,
                            sourcePlatform = "Local Converter",
                            mediaType = DownloadMediaType.AUDIO,
                            selectedQuality = if (outputFormat == AudioOutputFormat.ORIGINAL) {
                                "Original Quality"
                            } else if (outputFormat.isLosslessContainer) {
                                if (source.isSourceLossless) "Lossless (${outputFormat.label})" else "Uncompressed from lossy source"
                            } else {
                                "${effectiveBitrate ?: 192} kbps"
                            },
                            audioFormat = outputFormat.label,
                            audioBitrateKbps = effectiveBitrate,
                            sampleRateHz = source.sampleRateHz
                        )
                    )

                    val qualityNote = buildCompletionNote(outputFormat, source.isSourceLossless, effectiveBitrate)
                    var finishedTask: MediaConversionTask? = null
                    updateTask(taskId) { current ->
                        val done = current.copy(
                            outputFilename = finalized.finalFilename,
                            destinationUri = finalized.destinationUri,
                            destinationLabel = finalized.destinationLabel,
                            outputSizeBytes = finalized.byteCount,
                            progressFraction = 1f,
                            status = MediaConversionStatus.COMPLETED,
                            statusNote = qualityNote
                        )
                        finishedTask = done
                        done
                    }
                    finishedTask?.let(onCompleted)
                }
            } catch (_: CancellationException) {
                runCatching { stagingFile.delete() }
                updateTask(taskId) {
                    it.copy(
                        status = MediaConversionStatus.CANCELLED,
                        statusNote = "Conversion cancelled"
                    )
                }
            } catch (e: Exception) {
                runCatching { stagingFile.delete() }
                updateTask(taskId) {
                    it.copy(
                        status = MediaConversionStatus.FAILED,
                        statusNote = "Conversion failed",
                        errorMessage = e.message ?: "Unable to convert selected media file."
                    )
                }
            } finally {
                activeJobs.remove(taskId)
            }
        }

        activeJobs[taskId] = job
        return taskId
    }

    fun cancelConversion(taskId: Long) {
        activeJobs[taskId]?.cancel()
    }

    fun dismissTask(taskId: Long) {
        activeJobs[taskId]?.cancel()
        _tasks.update { list -> list.filterNot { it.id == taskId } }
    }

    /**
     * Zero re-encode audio track demux/remux via MediaExtractor -> MediaMuxer.
     * Falls back to clean AAC M4A only if the container cannot directly hold the codec.
     */
    private suspend fun extractOriginalAudioWithoutReencode(
        taskId: Long,
        source: AudioTrackMetadata,
        outFile: File
    ) {
        updateTask(taskId) {
            it.copy(
                status = MediaConversionStatus.EXTRACTING,
                statusNote = "Extracting original audio stream (no re-encoding)..."
            )
        }

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(appContext, source.sourceUri, null)
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IOException("No audio track found in media file.")
            extractor.selectTrack(audioTrackIndex)
            val trackFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()

            val muxerOutputFormat = when {
                mime.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true) ||
                    mime.equals(MediaFormat.MIMETYPE_AUDIO_VORBIS, ignoreCase = true) ->
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }

            try {
                muxer = MediaMuxer(outFile.absolutePath, muxerOutputFormat)
                val outTrack = muxer.addTrack(trackFormat)
                muxer.start()

                val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    trackFormat.getLong(MediaFormat.KEY_DURATION)
                } else {
                    source.durationMs * 1000L
                }.coerceAtLeast(1L)

                val maxInput = if (trackFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    trackFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(65_536)
                } else {
                    262_144
                }
                val buffer = ByteBuffer.allocate(maxInput)
                val bufferInfo = MediaCodec.BufferInfo()
                var lastProgressEmit = 0L

                while (true) {
                    coroutineContext.ensureActive()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(outTrack, buffer, bufferInfo)
                    extractor.advance()

                    val now = System.currentTimeMillis()
                    if (now - lastProgressEmit >= 120L) {
                        val frac = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.96f)
                        updateTask(taskId) { it.copy(progressFraction = frac) }
                        lastProgressEmit = now
                    }
                }
            } catch (muxError: Exception) {
                runCatching { muxer?.release() }
                muxer = null
                runCatching { outFile.delete() }
                // If original codec cannot be remuxed directly into MP4/WebM (e.g., raw PCM or AC3),
                // preserve lossless via WAV if source is lossless, else clean high-quality M4A.
                if (source.isSourceLossless) {
                    decodeToWavPcm(taskId, source, outFile)
                } else {
                    transcodeToAacM4a(
                        taskId = taskId,
                        source = source,
                        outFile = outFile,
                        bitrateKbps = MediaInspector.clampOutputBitrateKbps(null, source.bitrateKbps, false)
                    )
                }
                return
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Decodes audio track via MediaCodec to uncompressed 16-bit PCM WAV with valid RIFF header.
     */
    private suspend fun decodeToWavPcm(
        taskId: Long,
        source: AudioTrackMetadata,
        outFile: File
    ) {
        updateTask(taskId) {
            it.copy(
                status = MediaConversionStatus.CONVERTING,
                statusNote = "Decoding audio stream to uncompressed PCM WAV..."
            )
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var pcmBytesWritten = 0L
        var actualSampleRate = source.sampleRateHz ?: 44_100
        var actualChannels = source.channelCount ?: 2

        try {
            extractor.setDataSource(appContext, source.sourceUri, null)
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IOException("No audio track found in media file.")
            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Audio track MIME type is missing.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                source.durationMs * 1000L
            }.coerceAtLeast(1L)

            if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                actualSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }
            if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                actualChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { bos ->
                // Reserve 44-byte RIFF/WAVE header
                bos.write(ByteArray(44))

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var lastEmit = 0L

                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                actualSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                actualChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }

                        outIdx >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val chunk = ByteArray(info.size)
                                outBuf.get(chunk)
                                bos.write(chunk)
                                pcmBytesWritten += chunk.size
                            }
                            decoder.releaseOutputBuffer(outIdx, false)

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                val frac = (info.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.96f)
                                updateTask(taskId) { it.copy(progressFraction = frac) }
                                lastEmit = now
                            }

                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                bos.flush()
            }

            // Patch valid 44-byte RIFF/WAVE header with actual PCM size & format
            writeWavHeader(
                file = outFile,
                pcmDataSize = pcmBytesWritten,
                sampleRate = actualSampleRate,
                channels = actualChannels,
                bitsPerSample = 16
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Transcodes source audio via MediaCodec decode -> MediaCodec AAC-LC encode -> MediaMuxer M4A.
     */
    private suspend fun transcodeToAacM4a(
        taskId: Long,
        source: AudioTrackMetadata,
        outFile: File,
        bitrateKbps: Int
    ) {
        updateTask(taskId) {
            it.copy(
                status = MediaConversionStatus.CONVERTING,
                statusNote = "Encoding M4A (AAC ${bitrateKbps} kbps)..."
            )
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxTrackIdx = -1

        try {
            extractor.setDataSource(appContext, source.sourceUri, null)
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IOException("No audio track found in media file.")
            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Audio track MIME type missing.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                source.durationMs * 1000L
            }.coerceAtLeast(1L)

            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                source.sampleRateHz ?: 44_100
            }
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                source.channelCount ?: 2
            }.coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262_144)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            runDecodeEncodePipeline(
                taskId = taskId,
                extractor = extractor,
                decoder = decoder,
                encoder = encoder,
                durationUs = durationUs,
                onOutputFormatChanged = { outFmt ->
                    if (!muxerStarted) {
                        muxTrackIdx = muxer.addTrack(outFmt)
                        muxer.start()
                        muxerStarted = true
                    }
                },
                onEncodedFrame = { outBuf, info ->
                    if (muxerStarted && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        muxer.writeSampleData(muxTrackIdx, outBuf, info)
                    }
                }
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Transcodes source audio to raw ADTS .aac stream with genuine 7-byte ADTS headers.
     */
    private suspend fun transcodeToAdtsAac(
        taskId: Long,
        source: AudioTrackMetadata,
        outFile: File,
        bitrateKbps: Int
    ) {
        updateTask(taskId) {
            it.copy(
                status = MediaConversionStatus.CONVERTING,
                statusNote = "Encoding ADTS AAC (${bitrateKbps} kbps)..."
            )
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null

        try {
            extractor.setDataSource(appContext, source.sourceUri, null)
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IOException("No audio track found in media file.")
            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Audio track MIME type missing.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                source.durationMs * 1000L
            }.coerceAtLeast(1L)

            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                source.sampleRateHz ?: 44_100
            }
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                source.channelCount ?: 2
            }.coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262_144)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val adtsHeader = ByteArray(7)
            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { bos ->
                runDecodeEncodePipeline(
                    taskId = taskId,
                    extractor = extractor,
                    decoder = decoder,
                    encoder = encoder,
                    durationUs = durationUs,
                    onOutputFormatChanged = {},
                    onEncodedFrame = { outBuf, info ->
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            fillAdtsHeader(adtsHeader, info.size + 7, sampleRate, channels)
                            bos.write(adtsHeader)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val frameBytes = ByteArray(info.size)
                            outBuf.get(frameBytes)
                            bos.write(frameBytes)
                        }
                    }
                )
                bos.flush()
            }
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Encodes via device native MediaCodec encoder (used for native FLAC or MP3 when supported on device).
     */
    private suspend fun transcodeToCodecRawFile(
        taskId: Long,
        source: AudioTrackMetadata,
        outFile: File,
        targetMime: String,
        bitrateKbps: Int?
    ) {
        updateTask(taskId) {
            it.copy(
                status = MediaConversionStatus.CONVERTING,
                statusNote = "Encoding ${if (targetMime == MediaFormat.MIMETYPE_AUDIO_FLAC) "FLAC" else "MP3"} audio..."
            )
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null

        try {
            extractor.setDataSource(appContext, source.sourceUri, null)
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IOException("No audio track found in media file.")
            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Audio track MIME type missing.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                source.durationMs * 1000L
            }.coerceAtLeast(1L)

            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                source.sampleRateHz ?: 44_100
            }
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                source.channelCount ?: 2
            }.coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val encFormat = MediaFormat.createAudioFormat(targetMime, sampleRate, channels).apply {
                if (targetMime == MediaFormat.MIMETYPE_AUDIO_FLAC) {
                    setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
                } else if (bitrateKbps != null) {
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
                }
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262_144)
            }
            encoder = MediaCodec.createEncoderByType(targetMime)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { bos ->
                runDecodeEncodePipeline(
                    taskId = taskId,
                    extractor = extractor,
                    decoder = decoder,
                    encoder = encoder,
                    durationUs = durationUs,
                    onOutputFormatChanged = {},
                    onEncodedFrame = { outBuf, info ->
                        if (info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            bos.write(chunk)
                        }
                    }
                )
                bos.flush()
            }
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun runDecodeEncodePipeline(
        taskId: Long,
        extractor: MediaExtractor,
        decoder: MediaCodec,
        encoder: MediaCodec,
        durationUs: Long,
        onOutputFormatChanged: (MediaFormat) -> Unit,
        onEncodedFrame: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
    ) {
        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var extractorDone = false
        var decoderDone = false
        var encoderDone = false
        var lastEmit = 0L

        while (!encoderDone) {
            coroutineContext.ensureActive()

            // 1. Feed extractor -> decoder
            if (!extractorDone) {
                val decInIdx = decoder.dequeueInputBuffer(5_000L)
                if (decInIdx >= 0) {
                    val buf = decoder.getInputBuffer(decInIdx)
                    val sampleSize = if (buf != null) extractor.readSampleData(buf, 0) else -1
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(decInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        extractorDone = true
                    } else {
                        decoder.queueInputBuffer(decInIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                        extractor.advance()
                    }
                }
            }

            // 2. Drain decoder PCM -> feed encoder
            if (!decoderDone) {
                val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                if (decOutIdx >= 0) {
                    val pcmBuf = decoder.getOutputBuffer(decOutIdx)
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (pcmBuf != null && decInfo.size > 0) {
                        pcmBuf.position(decInfo.offset)
                        pcmBuf.limit(decInfo.offset + decInfo.size)
                        val pcmData = ByteArray(decInfo.size)
                        pcmBuf.get(pcmData)

                        var offset = 0
                        while (offset < pcmData.size) {
                            coroutineContext.ensureActive()
                            // Drain encoder while waiting for input buffer to avoid deadlock
                            drainEncoder(encoder, encInfo, durationUs, taskId, lastEmit, onOutputFormatChanged, onEncodedFrame)?.let {
                                lastEmit = it
                            }
                            val encInIdx = encoder.dequeueInputBuffer(5_000L)
                            if (encInIdx >= 0) {
                                val encInBuf = encoder.getInputBuffer(encInIdx)
                                if (encInBuf != null) {
                                    encInBuf.clear()
                                    val toCopy = minOf(encInBuf.remaining(), pcmData.size - offset)
                                    encInBuf.put(pcmData, offset, toCopy)
                                    encoder.queueInputBuffer(encInIdx, 0, toCopy, decInfo.presentationTimeUs, 0)
                                    offset += toCopy
                                }
                            }
                        }
                    }

                    decoder.releaseOutputBuffer(decOutIdx, false)

                    if (isEos) {
                        decoderDone = true
                        var queuedEos = false
                        while (!queuedEos) {
                            coroutineContext.ensureActive()
                            drainEncoder(encoder, encInfo, durationUs, taskId, lastEmit, onOutputFormatChanged, onEncodedFrame)?.let {
                                lastEmit = it
                            }
                            val encInIdx = encoder.dequeueInputBuffer(5_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                queuedEos = true
                            }
                        }
                    }
                }
            }

            // 3. Drain encoder output
            while (true) {
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
                when {
                    encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        onOutputFormatChanged(encoder.outputFormat)
                    }
                    encOutIdx >= 0 -> {
                        val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                        if (encOutBuf != null) {
                            onEncodedFrame(encOutBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)

                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L) {
                            val frac = (encInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.96f)
                            updateTask(taskId) { it.copy(progressFraction = frac) }
                            lastEmit = now
                        }

                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                            break
                        }
                    }
                }
            }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        encInfo: MediaCodec.BufferInfo,
        durationUs: Long,
        taskId: Long,
        lastEmit: Long,
        onOutputFormatChanged: (MediaFormat) -> Unit,
        onEncodedFrame: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
    ): Long? {
        var updatedEmit: Long? = null
        while (true) {
            val idx = encoder.dequeueOutputBuffer(encInfo, 0L)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return updatedEmit
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onOutputFormatChanged(encoder.outputFormat)
                idx >= 0 -> {
                    val outBuf = encoder.getOutputBuffer(idx)
                    if (outBuf != null) {
                        onEncodedFrame(outBuf, encInfo)
                    }
                    encoder.releaseOutputBuffer(idx, false)
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 120L) {
                        val frac = (encInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.96f)
                        updateTask(taskId) { it.copy(progressFraction = frac) }
                        updatedEmit = now
                    }
                }
            }
        }
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) return i
        }
        return null
    }

    private fun resolveOutputExtension(format: AudioOutputFormat, sourceMime: String?): String {
        if (format != AudioOutputFormat.ORIGINAL) return format.extension
        val m = sourceMime?.lowercase().orEmpty()
        return when {
            m == MediaFormat.MIMETYPE_AUDIO_OPUS || m == MediaFormat.MIMETYPE_AUDIO_VORBIS -> "webm"
            m == MediaFormat.MIMETYPE_AUDIO_RAW -> "wav"
            else -> "m4a"
        }
    }

    private fun resolveOutputMime(format: AudioOutputFormat, sourceMime: String?): String {
        if (format != AudioOutputFormat.ORIGINAL) return format.mimeType
        val m = sourceMime?.lowercase().orEmpty()
        return when {
            m == MediaFormat.MIMETYPE_AUDIO_OPUS || m == MediaFormat.MIMETYPE_AUDIO_VORBIS -> "audio/webm"
            m == MediaFormat.MIMETYPE_AUDIO_RAW -> "audio/wav"
            else -> "audio/mp4"
        }
    }

    private fun buildCompletionNote(
        format: AudioOutputFormat,
        sourceWasLossless: Boolean,
        effectiveBitrateKbps: Int?
    ): String {
        return when {
            format == AudioOutputFormat.ORIGINAL ->
                "Original audio extracted cleanly without re-encoding"
            format.isLosslessContainer && sourceWasLossless ->
                "Lossless ${format.label} audio saved"
            format.isLosslessContainer && !sourceWasLossless ->
                "Saved as uncompressed ${format.label} (decoded from lossy source)"
            else ->
                "Converted to ${format.label} (${effectiveBitrateKbps ?: 192} kbps)"
        }
    }

    private fun updateTask(taskId: Long, transform: (MediaConversionTask) -> MediaConversionTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    companion object {
        private val ADTS_SAMPLE_RATES = intArrayOf(
            96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350
        )

        fun fillAdtsHeader(header: ByteArray, packetLength: Int, sampleRate: Int, channels: Int) {
            val profile = 2 // AAC LC
            val freqIdx = ADTS_SAMPLE_RATES.indexOf(sampleRate).takeIf { it >= 0 } ?: 4 // default 44100 Hz
            val chanCfg = channels.coerceIn(1, 7)

            header[0] = 0xFF.toByte()
            header[1] = 0xF9.toByte()
            header[2] = (((profile - 1) shl 6) + (freqIdx shl 2) + (chanCfg shr 2)).toByte()
            header[3] = (((chanCfg and 3) shl 6) + (packetLength shr 11)).toByte()
            header[4] = ((packetLength and 0x7FF) shr 3).toByte()
            header[5] = (((packetLength and 7) shl 5) + 0x1F).toByte()
            header[6] = 0xFC.toByte()
        }

        fun writeWavHeader(
            file: File,
            pcmDataSize: Long,
            sampleRate: Int,
            channels: Int,
            bitsPerSample: Int
        ) {
            val byteRate = sampleRate * channels * (bitsPerSample / 8)
            val blockAlign = (channels * (bitsPerSample / 8)).toShort()
            val riffChunkSize = (36L + pcmDataSize).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val dataChunkSize = pcmDataSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(riffChunkSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM fmt chunk size
                putShort(1) // PCM format tag
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign)
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataChunkSize)
            }.array()

            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        }
    }
}
