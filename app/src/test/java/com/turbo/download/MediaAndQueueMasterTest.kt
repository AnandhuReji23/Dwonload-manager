package com.turbo.download

import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.download.scheduler.SegmentScheduler
import com.turbo.download.media.LocalAudioConverter
import com.turbo.download.media.MediaInspector
import com.turbo.download.media.QualitySelectionMode
import com.turbo.download.media.SocialLinkKind
import com.turbo.download.media.SocialPlatform
import com.turbo.download.media.SocialPlatformRecognizer
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class MediaAndQueueMasterTest {

    @Test
    fun socialPlatformRecognizer_identifiesYouTubeVariantsWithExactRequiredMessage() {
        val watch = SocialPlatformRecognizer.recognize("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(watch)
        assertEquals(SocialPlatform.YOUTUBE, watch!!.platform)
        assertEquals(SocialLinkKind.YOUTUBE_VIDEO, watch.linkKind)
        assertEquals(
            "Direct downloading is not available for this source. Open the video in YouTube or import an authorized media file.",
            watch.message
        )

        val shortUrl = SocialPlatformRecognizer.recognize("https://youtu.be/abc12345")
        assertNotNull(shortUrl)
        assertEquals(SocialPlatform.YOUTUBE, shortUrl!!.platform)

        val shorts = SocialPlatformRecognizer.recognize("https://youtube.com/shorts/xyz987")
        assertNotNull(shorts)
        assertEquals(SocialLinkKind.YOUTUBE_SHORTS, shorts!!.linkKind)

        val music = SocialPlatformRecognizer.recognize("https://music.youtube.com/watch?v=track01")
        assertNotNull(music)
        assertEquals(SocialLinkKind.YOUTUBE_MUSIC, music!!.linkKind)
    }

    @Test
    fun socialPlatformRecognizer_identifiesInstagramVariantsAndAllowsDirectMediaUrls() {
        val reel = SocialPlatformRecognizer.recognize("https://www.instagram.com/reel/CxYz12345/")
        assertNotNull(reel)
        assertEquals(SocialPlatform.INSTAGRAM, reel!!.platform)
        assertEquals(SocialLinkKind.INSTAGRAM_REEL, reel.linkKind)

        val post = SocialPlatformRecognizer.recognize("https://instagram.com/p/AbCd67890/")
        assertNotNull(post)
        assertEquals(SocialLinkKind.INSTAGRAM_POST, post!!.linkKind)

        val tv = SocialPlatformRecognizer.recognize("https://www.instagram.com/tv/EfGh1111/")
        assertNotNull(tv)
        assertEquals(SocialLinkKind.INSTAGRAM_TV, tv!!.linkKind)

        // Direct authorized media links must NOT be blocked as social links
        assertNull(SocialPlatformRecognizer.recognize("https://cdn.example.org/videos/sample_1080p.mp4"))
        assertNull(SocialPlatformRecognizer.recognize("https://media.example.org/streams/master.m3u8"))
        assertNull(SocialPlatformRecognizer.recognize("https://files.example.org/audio/studio.flac"))
    }

    @Test
    fun hlsMasterPlaylistParser_extractsRealAvailableResolutionsWithoutInventingFormats() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-STREAM-INF:BANDWIDTH=18000000,RESOLUTION=3840x2160,CODECS="hvc1.1.6.L150.B0,mp4a.40.2",FRAME-RATE=60.000
            variants/uhd_4k.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5200000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2",FRAME-RATE=30.000
            variants/fhd_1080.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2",FRAME-RATE=30.000
            variants/hd_720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480,CODECS="avc1.4d401e,mp4a.40.2"
            variants/sd_480.m3u8
        """.trimIndent()

        val variants = MediaInspector.parseHlsMasterPlaylist(
            playlistContent = playlist,
            masterUrl = "https://cdn.example.com/media/master.m3u8"
        )

        assertEquals(4, variants.size)
        assertEquals("2160p – 4K", variants[0].label)
        assertEquals("https://cdn.example.com/media/variants/uhd_4k.m3u8", variants[0].url)
        assertEquals("H.265/HEVC + AAC", variants[0].codec)
        assertEquals(60.0, variants[0].frameRate!!, 0.01)

        assertEquals("1080p – Full HD", variants[1].label)
        assertEquals("720p – HD", variants[2].label)
        assertEquals("480p – SD", variants[3].label)

        val highest = MediaInspector.selectVariantForMode(variants, QualitySelectionMode.HIGHEST_AVAILABLE)
        assertEquals(2160, highest?.height)

        val recommended = MediaInspector.selectVariantForMode(variants, QualitySelectionMode.RECOMMENDED)
        assertEquals(1080, recommended?.height)
    }

    @Test
    fun audioHonestyRules_classifyLosslessCorrectlyAndNeverUpscaleLossySources() {
        assertTrue(MediaInspector.isLosslessAudioMime("audio/flac"))
        assertTrue(MediaInspector.isLosslessAudioMime("audio/raw"))
        assertTrue(MediaInspector.isLosslessAudioExtensionOrMime("master.wav", "audio/wav"))

        assertFalse(MediaInspector.isLosslessAudioMime("audio/mp4a-latm"))
        assertFalse(MediaInspector.isLosslessAudioMime("audio/mpeg"))
        assertFalse(MediaInspector.isLosslessAudioExtensionOrMime("song.mp3", "audio/mpeg"))

        // Lossy 128 kbps source must NOT be upscaled to 320 kbps
        val clampedFromLossy = MediaInspector.clampOutputBitrateKbps(
            requestedBitrateKbps = 320,
            sourceBitrateKbps = 128,
            isSourceLossless = false
        )
        assertEquals(128, clampedFromLossy)

        // Lossless source CAN encode to requested 320 kbps
        val fromLossless = MediaInspector.clampOutputBitrateKbps(
            requestedBitrateKbps = 320,
            sourceBitrateKbps = 1411,
            isSourceLossless = true
        )
        assertEquals(320, fromLossless)
    }

    @Test
    fun mediaClassification_detectsVideoAudioAndRegularFiles() {
        assertEquals(DownloadMediaType.VIDEO, MediaInspector.classifyMediaType("clip.mp4", "video/mp4"))
        assertEquals(DownloadMediaType.VIDEO, MediaInspector.classifyMediaType("stream.m3u8", "application/vnd.apple.mpegurl"))
        assertEquals(DownloadMediaType.AUDIO, MediaInspector.classifyMediaType("track.flac", "audio/flac"))
        assertEquals(DownloadMediaType.AUDIO, MediaInspector.classifyMediaType("voice.m4a", "audio/mp4"))
        assertEquals(DownloadMediaType.FILE, MediaInspector.classifyMediaType("ubuntu.iso", "application/octet-stream"))
    }

    @Test
    fun wavAndAdtsHeaderWriters_produceValidBinaryHeaders() {
        val tempWav = File.createTempFile("turbo_wav_test_", ".wav")
        try {
            tempWav.writeBytes(ByteArray(44 + 1024))
            LocalAudioConverter.writeWavHeader(
                file = tempWav,
                pcmDataSize = 1024L,
                sampleRate = 48_000,
                channels = 2,
                bitsPerSample = 16
            )
            val bytes = tempWav.readBytes()
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
            assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
            assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))

            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(36 + 1024, bb.getInt(4))
            assertEquals(2.toShort(), bb.getShort(22))
            assertEquals(48_000, bb.getInt(24))
            assertEquals(1024, bb.getInt(40))
        } finally {
            tempWav.delete()
        }

        val adts = ByteArray(7)
        LocalAudioConverter.fillAdtsHeader(adts, packetLength = 256, sampleRate = 44_100, channels = 2)
        assertEquals(0xFF.toByte(), adts[0])
        assertEquals(0xF9.toByte(), adts[1])
    }

    @Test
    fun queuePriorityAndGlobalConcurrencyDefaults_matchSpecification() = runBlocking {
        val defaults = AppSettings()
        assertEquals(3, defaults.maximumActiveDownloads)
        assertEquals(listOf(1, 2, 4, 8, 10, 16, 24, 32), ConnectionLimits.SUPPORTED_MANUAL_COUNTS)

        assertTrue(DownloadPriority.HIGH.weight > DownloadPriority.NORMAL.weight)
        assertTrue(DownloadPriority.NORMAL.weight > DownloadPriority.LOW.weight)
        assertEquals(DownloadPriority.HIGH, DownloadPriority.fromWeight(2))
        assertEquals(DownloadPriority.NORMAL, DownloadPriority.fromWeight(1))
        assertEquals(DownloadPriority.LOW, DownloadPriority.fromWeight(0))

        // Verify SegmentScheduler caps concurrent local audio conversions at 1
        val scheduler = SegmentScheduler(maxConcurrentConversions = 1)
        val runningNow = AtomicInteger(0)
        val maxObserved = AtomicInteger(0)

        val jobs = (1..3).map {
            async {
                scheduler.withMediaConversionPermit {
                    val cur = runningNow.incrementAndGet()
                    maxObserved.accumulateAndGet(cur) { a, b -> maxOf(a, b) }
                    delay(40)
                    runningNow.decrementAndGet()
                }
            }
        }
        jobs.forEach { it.await() }
        assertEquals(1, maxObserved.get())
    }
}
