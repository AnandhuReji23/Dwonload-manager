package com.turbo.download.media

import android.net.Uri
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.RemoteFileMetadata

enum class MediaCategoryTab(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    SOCIAL_LINKS("Social Links"),
    CONVERT("Convert")
}

enum class SocialPlatform(val displayName: String, val packageName: String) {
    YOUTUBE("YouTube", "com.google.android.youtube"),
    INSTAGRAM("Instagram", "com.instagram.android")
}

enum class SocialLinkKind(val label: String) {
    YOUTUBE_VIDEO("YouTube Video"),
    YOUTUBE_SHORTS("YouTube Shorts"),
    YOUTUBE_MUSIC("YouTube Music"),
    INSTAGRAM_REEL("Instagram Reel"),
    INSTAGRAM_POST("Instagram Post"),
    INSTAGRAM_TV("Instagram Video")
}

data class SocialPlatformInfo(
    val platform: SocialPlatform,
    val linkKind: SocialLinkKind,
    val originalUrl: String,
    val message: String,
    val importGuidance: String
)

enum class QualitySelectionMode(val label: String) {
    HIGHEST_AVAILABLE("Highest Available"),
    RECOMMENDED("Recommended Quality"),
    ORIGINAL("Original Quality"),
    MANUAL("Manual Variant")
}

data class VideoVariantOption(
    val id: String,
    val url: String,
    val label: String,
    val width: Int? = null,
    val height: Int? = null,
    val bandwidthBps: Long? = null,
    val codec: String? = null,
    val frameRate: Double? = null,
    val estimatedSizeBytes: Long = -1L,
    val containerFormat: String = "MP4",
    val hasAudio: Boolean = true,
    val isOriginal: Boolean = false
) {
    val resolutionText: String
        get() = if (width != null && height != null) "${width}x${height}" else label
}

enum class AudioOutputFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val isLosslessContainer: Boolean,
    val description: String
) {
    ORIGINAL(
        label = "Original / Best",
        extension = "m4a",
        mimeType = "audio/mp4",
        isLosslessContainer = false,
        description = "Direct audio stream copy without re-encoding (preserves original quality)"
    ),
    M4A(
        label = "M4A",
        extension = "m4a",
        mimeType = "audio/mp4",
        isLosslessContainer = false,
        description = "High-efficiency AAC audio in MP4 container (widely supported)"
    ),
    AAC(
        label = "AAC",
        extension = "aac",
        mimeType = "audio/aac",
        isLosslessContainer = false,
        description = "Raw ADTS AAC audio stream"
    ),
    WAV(
        label = "WAV",
        extension = "wav",
        mimeType = "audio/wav",
        isLosslessContainer = true,
        description = "Uncompressed PCM WAV audio (exact decoded waveform)"
    ),
    FLAC(
        label = "FLAC",
        extension = "flac",
        mimeType = "audio/flac",
        isLosslessContainer = true,
        description = "Lossless FLAC encoding (when supported by device hardware/codec)"
    ),
    MP3(
        label = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        isLosslessContainer = false,
        description = "Requires device native MP3 encoder (if available)"
    )
}

enum class AudioQualityPreset(
    val label: String,
    val bitrateKbps: Int?
) {
    ORIGINAL("Original Quality", null),
    HIGH_320("320 kbps", 320),
    HIGH_256("256 kbps", 256),
    STANDARD_192("192 kbps", 192),
    MEDIUM_128("128 kbps", 128),
    COMPACT_96("96 kbps", 96)
}

data class AudioTrackMetadata(
    val sourceUri: Uri,
    val displayName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val hasAudioTrack: Boolean,
    val audioMimeType: String?,
    val audioCodecLabel: String,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val channelCount: Int?,
    val isSourceLossless: Boolean,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val containerMimeType: String? = null
) {
    val qualitySummary: String
        get() {
            val parts = mutableListOf<String>()
            parts += audioCodecLabel
            bitrateKbps?.takeIf { it > 0 }?.let { parts += "${it} kbps" }
            sampleRateHz?.takeIf { it > 0 }?.let { parts += String.format("%.1f kHz", it / 1000.0) }
            channelCount?.takeIf { it > 0 }?.let { ch ->
                parts += when (ch) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    else -> "${ch}ch"
                }
            }
            return parts.joinToString(" • ")
        }
}

sealed class InspectedMediaSource {
    data class SocialLink(val info: SocialPlatformInfo) : InspectedMediaSource()

    data class DirectMedia(
        val originalUrl: String,
        val mediaType: DownloadMediaType,
        val title: String,
        val metadata: RemoteFileMetadata,
        val videoVariants: List<VideoVariantOption> = emptyList(),
        val isHlsPlaylist: Boolean = false,
        val audioFormatHint: String? = null,
        val isSourceLossless: Boolean = false
    ) : InspectedMediaSource()
}

enum class MediaConversionStatus {
    QUEUED,
    EXTRACTING,
    CONVERTING,
    FINALIZING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class MediaConversionTask(
    val id: Long,
    val sourceName: String,
    val outputFilename: String,
    val outputFormat: AudioOutputFormat,
    val effectiveBitrateKbps: Int?,
    val sampleRateHz: Int?,
    val sourceWasLossless: Boolean,
    val destinationLabel: String,
    val destinationUri: String? = null,
    val mimeType: String = outputFormat.mimeType,
    val progressFraction: Float = 0f,
    val status: MediaConversionStatus = MediaConversionStatus.QUEUED,
    val statusNote: String = "Queued for local audio processing...",
    val errorMessage: String? = null,
    val outputSizeBytes: Long = 0L
) {
    val progressPercent: Int
        get() = (progressFraction.coerceIn(0f, 1f) * 100f).toInt()
}
