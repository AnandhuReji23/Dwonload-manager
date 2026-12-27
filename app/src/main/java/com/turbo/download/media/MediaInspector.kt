package com.turbo.download.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.download.engine.RangeDetector
import com.turbo.download.network.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import kotlin.math.roundToInt

/**
 * Inspects authorized direct media URLs, standard HLS (.m3u8) master playlists,
 * and user-selected local device media files using real HTTP headers and Android SDK media APIs.
 * Never fabricates resolutions, codecs, or file sizes.
 */
class MediaInspector(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val rangeDetector: RangeDetector
) {
    private val appContext = context.applicationContext

    suspend fun inspectRemoteMediaUrl(rawUrl: String): Result<InspectedMediaSource> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val validationError = UrlValidator.validateUrlError(url)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }

        // 1. Check restricted social platforms first (YouTube / Instagram) — never attempt extraction
        SocialPlatformRecognizer.recognize(url)?.let { socialInfo ->
            return@withContext Result.success(InspectedMediaSource.SocialLink(socialInfo))
        }

        // 2. Probe HTTP headers cleanly via existing RangeDetector
        val metadata = runCatching { rangeDetector.probe(url) }
            .getOrElse { err ->
                return@withContext Result.failure(
                    IOException(err.message ?: "Unable to connect to remote media server.", err)
                )
            }

        val lowerUrl = url.lowercase()
        val lowerMime = metadata.mimeType.lowercase()
        val isHls = lowerUrl.contains(".m3u8") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("vnd.apple.mpegurl")

        if (isHls) {
            val playlistText = fetchTextBodySafely(url, maxBytes = 512 * 1024)
            val variants = if (!playlistText.isNullOrBlank()) {
                parseHlsMasterPlaylist(playlistText, url)
            } else {
                emptyList()
            }
            return@withContext Result.success(
                InspectedMediaSource.DirectMedia(
                    originalUrl = url,
                    mediaType = DownloadMediaType.VIDEO,
                    title = metadata.filename.ifBlank { UrlValidator.inferFilename(url) },
                    metadata = metadata,
                    videoVariants = variants,
                    isHlsPlaylist = true
                )
            )
        }

        val mediaType = classifyMediaType(metadata.filename, metadata.mimeType)
        val audioLossless = isLosslessAudioExtensionOrMime(metadata.filename, metadata.mimeType)
        val containerLabel = inferContainerFormat(metadata.filename, metadata.mimeType)

        val directVariants = if (mediaType == DownloadMediaType.VIDEO) {
            listOf(
                VideoVariantOption(
                    id = "original",
                    url = url,
                    label = "Original Quality",
                    estimatedSizeBytes = metadata.contentLength,
                    containerFormat = containerLabel,
                    hasAudio = true,
                    isOriginal = true
                )
            )
        } else {
            emptyList()
        }

        Result.success(
            InspectedMediaSource.DirectMedia(
                originalUrl = url,
                mediaType = mediaType,
                title = metadata.filename.ifBlank { UrlValidator.inferFilename(url) },
                metadata = metadata,
                videoVariants = directVariants,
                isHlsPlaylist = false,
                audioFormatHint = if (mediaType == DownloadMediaType.AUDIO) containerLabel else null,
                isSourceLossless = audioLossless
            )
        )
    }

    suspend fun inspectLocalMediaUri(uri: Uri): Result<AudioTrackMetadata> = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        var displayName = "media_file"
        var fileSize = -1L

        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (displayName == "media_file") {
            displayName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "selected_media"
        }

        val containerMime = runCatching { resolver.getType(uri) }.getOrNull()

        var durationMs = 0L
        var videoWidth: Int? = null
        var videoHeight: Int? = null
        var retrieverBitrateBps: Int? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            videoWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()?.takeIf { it > 0 }
            videoHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()?.takeIf { it > 0 }
            retrieverBitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.takeIf { it > 0 }
        } catch (_: Exception) {
            // Fall through to MediaExtractor inspection
        } finally {
            runCatching { retriever.release() }
        }

        var hasAudio = false
        var audioMime: String? = null
        var sampleRate: Int? = null
        var channels: Int? = null
        var trackBitrateBps: Int? = null

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(appContext, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    hasAudio = true
                    audioMime = mime
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        trackBitrateBps = format.getInteger(MediaFormat.KEY_BIT_RATE)
                    }
                    if (durationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        } catch (e: Exception) {
            return@withContext Result.failure(
                IOException("Could not inspect audio tracks in '$displayName': ${e.message ?: "unsupported format"}", e)
            )
        } finally {
            runCatching { extractor.release() }
        }

        val effectiveBitrateKbps = (trackBitrateBps ?: retrieverBitrateBps)
            ?.takeIf { it > 0 }
            ?.let { (it / 1000.0).roundToInt().coerceAtLeast(1) }

        val codecLabel = friendlyAudioCodecLabel(audioMime, displayName)
        val lossless = isLosslessAudioMime(audioMime) || isLosslessAudioExtensionOrMime(displayName, containerMime.orEmpty())

        Result.success(
            AudioTrackMetadata(
                sourceUri = uri,
                displayName = UrlValidator.sanitizeFilename(displayName),
                fileSizeBytes = fileSize,
                durationMs = durationMs,
                hasAudioTrack = hasAudio,
                audioMimeType = audioMime,
                audioCodecLabel = codecLabel,
                bitrateKbps = effectiveBitrateKbps,
                sampleRateHz = sampleRate,
                channelCount = channels,
                isSourceLossless = lossless,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                containerMimeType = containerMime
            )
        )
    }

    private fun fetchTextBodySafely(url: String, maxBytes: Int): String? {
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                val source = body.source()
                source.request(maxBytes.toLong())
                val bytes = source.buffer.clone().readByteArray(minOf(source.buffer.size, maxBytes.toLong()))
                bytes.toString(Charsets.UTF_8)
            }
        }.getOrNull()
    }

    companion object {

        /**
         * Parses an RFC 8216 HLS master playlist (#EXT-X-STREAM-INF) into concrete, verified video variants.
         * Never invents resolutions or claims unsupported qualities.
         */
        fun parseHlsMasterPlaylist(playlistContent: String, masterUrl: String): List<VideoVariantOption> {
            val lines = playlistContent.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()

            val results = mutableListOf<VideoVariantOption>()
            val baseUri = runCatching { URI(masterUrl) }.getOrNull()
            var idx = 0

            while (idx < lines.size) {
                val line = lines[idx]
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val attrs = parseHlsAttributes(line.substringAfter("#EXT-X-STREAM-INF:"))
                    // Find next non-comment URI line
                    var nextIdx = idx + 1
                    while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) {
                        nextIdx++
                    }
                    if (nextIdx < lines.size) {
                        val rawVariantUri = lines[nextIdx]
                        val resolvedUrl = runCatching {
                            baseUri?.resolve(rawVariantUri)?.toString() ?: rawVariantUri
                        }.getOrDefault(rawVariantUri)

                        val resolution = attrs["RESOLUTION"]
                        val (width, height) = parseResolution(resolution)
                        val bandwidth = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
                            ?: attrs["BANDWIDTH"]?.toLongOrNull()
                        val codecs = attrs["CODECS"]?.trim('"')
                        val fps = attrs["FRAME-RATE"]?.toDoubleOrNull()

                        val label = qualityLabelForHeight(height, bandwidth)
                        results += VideoVariantOption(
                            id = "hls_${height ?: 0}_${bandwidth ?: results.size}",
                            url = resolvedUrl,
                            label = label,
                            width = width,
                            height = height,
                            bandwidthBps = bandwidth,
                            codec = friendlyCodecFromRfc(codecs),
                            frameRate = fps,
                            estimatedSizeBytes = -1L,
                            containerFormat = "HLS",
                            hasAudio = codecs == null || codecs.contains("mp4a", ignoreCase = true) ||
                                codecs.contains("ac-3", ignoreCase = true) || codecs.contains("opus", ignoreCase = true)
                        )
                        idx = nextIdx
                    }
                }
                idx++
            }

            return results
                .distinctBy { "${it.height}_${it.bandwidthBps}_${it.url}" }
                .sortedWith(
                    compareByDescending<VideoVariantOption> { it.height ?: 0 }
                        .thenByDescending { it.bandwidthBps ?: 0L }
                )
        }

        fun selectVariantForMode(
            variants: List<VideoVariantOption>,
            mode: QualitySelectionMode
        ): VideoVariantOption? {
            if (variants.isEmpty()) return null
            return when (mode) {
                QualitySelectionMode.HIGHEST_AVAILABLE -> variants.first()
                QualitySelectionMode.RECOMMENDED -> {
                    // Prefer 1080p if present, else 720p, else highest available
                    variants.firstOrNull { it.height in 1000..1150 }
                        ?: variants.firstOrNull { it.height in 700..760 }
                        ?: variants.first()
                }
                QualitySelectionMode.ORIGINAL -> variants.firstOrNull { it.isOriginal } ?: variants.first()
                QualitySelectionMode.MANUAL -> variants.first()
            }
        }

        fun qualityLabelForHeight(height: Int?, bandwidthBps: Long? = null): String {
            return when {
                height == null -> {
                    if (bandwidthBps != null && bandwidthBps > 0L) {
                        "${(bandwidthBps / 1000L)} kbps Stream"
                    } else {
                        "Original Quality"
                    }
                }
                height >= 2160 -> "2160p – 4K"
                height >= 1440 -> "1440p – 2K"
                height >= 1080 -> "1080p – Full HD"
                height >= 720 -> "720p – HD"
                height >= 480 -> "480p – SD"
                height >= 360 -> "360p – Low"
                else -> "${height}p"
            }
        }

        fun classifyMediaType(filename: String, mimeType: String): DownloadMediaType {
            val lowerName = filename.lowercase()
            val lowerMime = mimeType.lowercase()
            return when {
                lowerMime.startsWith("video/") ||
                    lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
                    lowerName.endsWith(".webm") || lowerName.endsWith(".mov") ||
                    lowerName.endsWith(".m4v") || lowerName.endsWith(".ts") ||
                    lowerName.endsWith(".m3u8") -> DownloadMediaType.VIDEO

                lowerMime.startsWith("audio/") ||
                    lowerName.endsWith(".mp3") || lowerName.endsWith(".m4a") ||
                    lowerName.endsWith(".aac") || lowerName.endsWith(".wav") ||
                    lowerName.endsWith(".flac") || lowerName.endsWith(".ogg") ||
                    lowerName.endsWith(".opus") -> DownloadMediaType.AUDIO

                else -> DownloadMediaType.FILE
            }
        }

        fun isLosslessAudioMime(mime: String?): Boolean {
            val m = mime?.lowercase() ?: return false
            return m == "audio/flac" ||
                m == "audio/x-flac" ||
                m == "audio/raw" ||
                m == "audio/wav" ||
                m == "audio/x-wav" ||
                m == "audio/alac" ||
                m.contains("pcm")
        }

        fun isLosslessAudioExtensionOrMime(filename: String, mime: String): Boolean {
            val lower = filename.lowercase()
            return isLosslessAudioMime(mime) ||
                lower.endsWith(".flac") ||
                lower.endsWith(".wav") ||
                lower.endsWith(".alac") ||
                lower.endsWith(".aiff")
        }

        fun clampOutputBitrateKbps(
            requestedBitrateKbps: Int?,
            sourceBitrateKbps: Int?,
            isSourceLossless: Boolean
        ): Int {
            val target = requestedBitrateKbps ?: if (isSourceLossless) 320 else (sourceBitrateKbps ?: 192)
            val clampedRange = target.coerceIn(64, 320)
            // Never falsely upscale a lossy source beyond its real source bitrate
            return if (!isSourceLossless && sourceBitrateKbps != null && sourceBitrateKbps in 64..320) {
                minOf(clampedRange, sourceBitrateKbps)
            } else {
                clampedRange
            }
        }

        fun friendlyAudioCodecLabel(mime: String?, filename: String): String {
            val m = mime?.lowercase().orEmpty()
            return when {
                m == "audio/mp4a-latm" || m == "audio/aac" -> "AAC"
                m == "audio/mpeg" -> "MP3"
                m == "audio/flac" || m == "audio/x-flac" -> "FLAC (Lossless)"
                m == "audio/raw" || m == "audio/wav" || m.contains("pcm") -> "PCM / WAV (Lossless)"
                m == "audio/opus" -> "Opus"
                m == "audio/vorbis" -> "Vorbis"
                m == "audio/ac3" -> "AC-3"
                m == "audio/eac3" -> "E-AC-3"
                else -> inferContainerFormat(filename, m)
            }
        }

        private fun inferContainerFormat(filename: String, mime: String): String {
            val ext = filename.substringAfterLast('.', "").uppercase()
            if (ext.isNotBlank() && ext.length <= 5) return ext
            return when {
                mime.contains("mp4") -> "MP4"
                mime.contains("webm") -> "WEBM"
                mime.contains("matroska") -> "MKV"
                mime.contains("mpeg") -> "MP3"
                mime.contains("flac") -> "FLAC"
                mime.contains("wav") -> "WAV"
                mime.contains("aac") -> "AAC"
                else -> "MEDIA"
            }
        }

        private fun parseResolution(value: String?): Pair<Int?, Int?> {
            if (value.isNullOrBlank()) return null to null
            val parts = value.lowercase().split('x')
            if (parts.size != 2) return null to null
            return parts[0].toIntOrNull() to parts[1].toIntOrNull()
        }

        private fun parseHlsAttributes(raw: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            var i = 0
            val n = raw.length
            while (i < n) {
                while (i < n && (raw[i] == ',' || raw[i] == ' ')) i++
                val eq = raw.indexOf('=', i)
                if (eq < 0) break
                val key = raw.substring(i, eq).trim().uppercase()
                i = eq + 1
                if (i < n && raw[i] == '"') {
                    val endQuote = raw.indexOf('"', i + 1)
                    if (endQuote < 0) {
                        map[key] = raw.substring(i + 1)
                        break
                    } else {
                        map[key] = raw.substring(i + 1, endQuote)
                        i = endQuote + 1
                    }
                } else {
                    val comma = raw.indexOf(',', i)
                    if (comma < 0) {
                        map[key] = raw.substring(i).trim()
                        break
                    } else {
                        map[key] = raw.substring(i, comma).trim()
                        i = comma + 1
                    }
                }
            }
            return map
        }

        private fun friendlyCodecFromRfc(codecs: String?): String? {
            if (codecs.isNullOrBlank()) return null
            val parts = codecs.split(',').map { it.trim().lowercase() }
            val labels = parts.mapNotNull { c ->
                when {
                    c.startsWith("avc1") || c.startsWith("avc3") -> "H.264"
                    c.startsWith("hvc1") || c.startsWith("hev1") -> "H.265/HEVC"
                    c.startsWith("av01") -> "AV1"
                    c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
                    c.startsWith("mp4a") -> "AAC"
                    c.startsWith("opus") -> "Opus"
                    c.startsWith("ec-3") -> "E-AC-3"
                    c.startsWith("ac-3") -> "AC-3"
                    else -> null
                }
            }.distinct()
            return labels.takeIf { it.isNotEmpty() }?.joinToString(" + ") ?: codecs
        }
    }
}
