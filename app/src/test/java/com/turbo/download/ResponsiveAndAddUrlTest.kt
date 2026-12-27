package com.turbo.download

import com.turbo.download.media.SocialPlatform
import com.turbo.download.media.SocialPlatformRecognizer
import com.turbo.download.network.UrlValidator
import com.turbo.download.ui.FileCategoryFilter
import com.turbo.download.ui.FileSortOrder
import com.turbo.download.ui.adaptive.AdaptiveLayoutCalculator
import com.turbo.download.ui.adaptive.TurboNavigationType
import com.turbo.download.ui.adaptive.TurboWindowWidthClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveAndAddUrlTest {

    @Test
    fun adaptiveLayout_coversAllPhoneFoldableAndTabletFormFactors() {
        val compactPhone = AdaptiveLayoutCalculator.calculate(widthDp = 360, heightDp = 780)
        assertEquals(TurboWindowWidthClass.COMPACT, compactPhone.widthClass)
        assertEquals(TurboNavigationType.BOTTOM_BAR, compactPhone.navigationType)
        assertTrue(compactPhone.useBottomSheetForAddUrl)
        assertTrue(compactPhone.showFloatingAddUrlFab)
        assertFalse(compactPhone.showHeaderAddUrlButton)
        assertEquals(1, compactPhone.downloadGridColumns)
        assertEquals(1, compactPhone.mediaColumns)
        assertEquals(2, compactPhone.fileGridColumns)
        assertEquals(1, compactPhone.settingsColumns)

        val narrowPhone = AdaptiveLayoutCalculator.calculate(widthDp = 320, heightDp = 640)
        assertEquals(TurboWindowWidthClass.COMPACT, narrowPhone.widthClass)
        assertEquals(1, narrowPhone.fileGridColumns)

        val standardPhone = AdaptiveLayoutCalculator.calculate(widthDp = 412, heightDp = 915)
        assertEquals(TurboWindowWidthClass.COMPACT, standardPhone.widthClass)
        assertEquals(TurboNavigationType.BOTTOM_BAR, standardPhone.navigationType)
        assertTrue(standardPhone.showFloatingAddUrlFab)
        assertFalse(standardPhone.showHeaderAddUrlButton)

        val largePhone = AdaptiveLayoutCalculator.calculate(widthDp = 448, heightDp = 960)
        assertEquals(TurboWindowWidthClass.COMPACT, largePhone.widthClass)
        assertEquals(TurboNavigationType.BOTTOM_BAR, largePhone.navigationType)

        val landscapePhone = AdaptiveLayoutCalculator.calculate(widthDp = 780, heightDp = 360)
        assertEquals(TurboWindowWidthClass.MEDIUM, landscapePhone.widthClass)
        assertTrue(landscapePhone.isLandscape)
        assertEquals(TurboNavigationType.NAVIGATION_RAIL, landscapePhone.navigationType)
        assertFalse(landscapePhone.useBottomSheetForAddUrl)
        assertFalse(landscapePhone.showFloatingAddUrlFab)
        assertTrue(landscapePhone.showHeaderAddUrlButton)
        assertEquals(2, landscapePhone.downloadGridColumns)

        val foldableUnfolded = AdaptiveLayoutCalculator.calculate(widthDp = 674, heightDp = 841)
        assertEquals(TurboWindowWidthClass.MEDIUM, foldableUnfolded.widthClass)
        assertEquals(TurboNavigationType.NAVIGATION_RAIL, foldableUnfolded.navigationType)
        assertFalse(foldableUnfolded.showFloatingAddUrlFab)
        assertTrue(foldableUnfolded.showHeaderAddUrlButton)
        assertEquals(2, foldableUnfolded.mediaColumns)
        assertEquals(3, foldableUnfolded.fileGridColumns)

        val tablet7Inch = AdaptiveLayoutCalculator.calculate(widthDp = 600, heightDp = 960)
        assertEquals(TurboWindowWidthClass.MEDIUM, tablet7Inch.widthClass)
        assertEquals(TurboNavigationType.NAVIGATION_RAIL, tablet7Inch.navigationType)

        val tablet8Inch = AdaptiveLayoutCalculator.calculate(widthDp = 720, heightDp = 1080)
        assertEquals(TurboWindowWidthClass.MEDIUM, tablet8Inch.widthClass)
        assertEquals(TurboNavigationType.NAVIGATION_RAIL, tablet8Inch.navigationType)
        assertEquals(2, tablet8Inch.downloadGridColumns)

        val tablet10Inch = AdaptiveLayoutCalculator.calculate(widthDp = 840, heightDp = 1280)
        assertEquals(TurboWindowWidthClass.EXPANDED, tablet10Inch.widthClass)
        assertEquals(TurboNavigationType.PERMANENT_SIDEBAR, tablet10Inch.navigationType)
        assertFalse(tablet10Inch.useBottomSheetForAddUrl)
        assertFalse(tablet10Inch.showFloatingAddUrlFab)
        assertTrue(tablet10Inch.showHeaderAddUrlButton)
        assertEquals(2, tablet10Inch.downloadGridColumns)
        assertEquals(2, tablet10Inch.mediaColumns)
        assertEquals(4, tablet10Inch.fileGridColumns)
        assertEquals(2, tablet10Inch.settingsColumns)

        val tablet12Inch = AdaptiveLayoutCalculator.calculate(widthDp = 1280, heightDp = 800)
        assertEquals(TurboWindowWidthClass.LARGE_TABLET, tablet12Inch.widthClass)
        assertEquals(TurboNavigationType.PERMANENT_SIDEBAR, tablet12Inch.navigationType)
        assertTrue(tablet12Inch.isLandscape)
        assertEquals(3, tablet12Inch.downloadGridColumns)
        assertEquals(2, tablet12Inch.mediaColumns)
        assertEquals(5, tablet12Inch.fileGridColumns)
        assertEquals(2, tablet12Inch.settingsColumns)
    }

    @Test
    fun singlePrimaryAddUrlButton_isStrictlyMutuallyExclusiveAcrossAllSizes() {
        val testDimensions = listOf(
            320 to 568,
            360 to 780,
            412 to 915,
            448 to 960,
            600 to 960,
            674 to 841,
            720 to 1080,
            840 to 1280,
            1024 to 768,
            1280 to 800,
            1440 to 900
        )

        testDimensions.forEach { (w, h) ->
            val spec = AdaptiveLayoutCalculator.calculate(w, h)
            assertTrue(
                "Expected exactly one primary Add URL button for ${w}x${h}",
                spec.showFloatingAddUrlFab xor spec.showHeaderAddUrlButton
            )
            assertEquals(
                "Bottom sheet should match compact phone width class for ${w}x${h}",
                spec.isCompactPhone,
                spec.useBottomSheetForAddUrl
            )
        }
    }

    @Test
    fun addUrlValidation_handlesEmptyInvalidLongClipboardAndSocialUrls() {
        assertNotNull(UrlValidator.validateUrlError(""))
        assertNotNull(UrlValidator.validateUrlError("   "))
        assertNotNull(UrlValidator.validateUrlError("not-a-url"))
        assertNotNull(UrlValidator.validateUrlError("ftp://files.example.com/archive.zip"))
        assertNotNull(UrlValidator.validateUrlError("javascript:alert(1)"))

        assertNull(UrlValidator.validateUrlError("http://releases.ubuntu.com/24.04/ubuntu.iso"))
        assertNull(UrlValidator.validateUrlError("https://cdn.example.com/videos/4k_demo.mp4"))

        val longUrl = "https://cdn-east-01.example.com/storage/v2/buckets/public-media/objects/" +
            "project_render_final_v12_2160p_hevc.mp4?X-Amz-Algorithm=AWS4-HMAC-SHA256&" +
            "X-Amz-Credential=AKIAEXAMPLE%2F20261209%2Fus-east-1%2Fs3%2Faws4_request&" +
            "X-Amz-Expires=3600&X-Amz-Signature=abcdef0123456789abcdef0123456789"
        assertNull(UrlValidator.validateUrlError(longUrl))
        assertEquals("project_render_final_v12_2160p_hevc.mp4", UrlValidator.inferFilename(longUrl))

        val clipboardText = "Check out this release build: https://downloads.example.org/app-release.apk (v2.1)"
        assertEquals(
            "https://downloads.example.org/app-release.apk",
            UrlValidator.extractUrlFromSharedText(clipboardText)
        )

        val yt = SocialPlatformRecognizer.recognize("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(yt)
        assertEquals(SocialPlatform.YOUTUBE, yt?.platform)

        val ig = SocialPlatformRecognizer.recognize("https://www.instagram.com/reel/C8xYz123AbC/")
        assertNotNull(ig)
        assertEquals(SocialPlatform.INSTAGRAM, ig?.platform)
    }

    @Test
    fun fileManager_classifiesAllFileCategoriesAndSupportsLargestSort() {
        assertEquals(FileCategoryFilter.VIDEO, FileCategoryFilter.classify("clip.mp4", "video/mp4"))
        assertEquals(FileCategoryFilter.VIDEO, FileCategoryFilter.classify("movie.mkv", "application/octet-stream"))
        assertEquals(FileCategoryFilter.AUDIO, FileCategoryFilter.classify("song.flac", "audio/flac"))
        assertEquals(FileCategoryFilter.AUDIO, FileCategoryFilter.classify("voice.m4a", "application/octet-stream"))
        assertEquals(FileCategoryFilter.DOCUMENTS, FileCategoryFilter.classify("manual.pdf", "application/pdf"))
        assertEquals(FileCategoryFilter.DOCUMENTS, FileCategoryFilter.classify("notes.txt", "text/plain"))
        assertEquals(FileCategoryFilter.ARCHIVES, FileCategoryFilter.classify("ubuntu.iso", "application/octet-stream"))
        assertEquals(FileCategoryFilter.ARCHIVES, FileCategoryFilter.classify("bundle.zip", "application/zip"))
        assertEquals(FileCategoryFilter.IMAGES, FileCategoryFilter.classify("photo.png", "image/png"))
        assertEquals(FileCategoryFilter.OTHER, FileCategoryFilter.classify("firmware.bin", "application/octet-stream"))

        assertTrue(FileSortOrder.entries.contains(FileSortOrder.DATE_DESC))
        assertTrue(FileSortOrder.entries.contains(FileSortOrder.NAME_ASC))
        assertTrue(FileSortOrder.entries.contains(FileSortOrder.SIZE_DESC))
    }
}
