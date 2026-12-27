package com.turbo.download.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI

/**
 * Recognizes YouTube and Instagram URLs so Turbo Download Manager can provide transparent,
 * authorized workflows (Open in Original App, Open in Browser, or Import Authorized Local Media)
 * without ever attempting unauthorized stream scraping, DRM bypass, or platform ToS violations.
 */
object SocialPlatformRecognizer {

    const val YOUTUBE_NOTICE_MESSAGE =
        "Direct downloading is not available for this source. Open the video in YouTube or import an authorized media file."

    const val INSTAGRAM_NOTICE_MESSAGE =
        "Direct downloading is not available for this source. Open the link in Instagram or import an authorized media file."

    private const val YOUTUBE_IMPORT_GUIDANCE =
        "You can import videos you own or exported via YouTube Studio / Google Takeout from device storage."

    private const val INSTAGRAM_IMPORT_GUIDANCE =
        "You can import media you own or downloaded via Instagram Data Download from device storage."

    fun recognize(rawUrl: String): SocialPlatformInfo? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        val path = uri.path?.lowercase().orEmpty()

        return when {
            isYouTubeHost(host) -> {
                val kind = when {
                    host == "music.youtube.com" -> SocialLinkKind.YOUTUBE_MUSIC
                    path.startsWith("/shorts/") -> SocialLinkKind.YOUTUBE_SHORTS
                    else -> SocialLinkKind.YOUTUBE_VIDEO
                }
                SocialPlatformInfo(
                    platform = SocialPlatform.YOUTUBE,
                    linkKind = kind,
                    originalUrl = trimmed,
                    message = YOUTUBE_NOTICE_MESSAGE,
                    importGuidance = YOUTUBE_IMPORT_GUIDANCE
                )
            }

            isInstagramHost(host) -> {
                val kind = when {
                    path.startsWith("/reel/") || path.startsWith("/reels/") -> SocialLinkKind.INSTAGRAM_REEL
                    path.startsWith("/tv/") -> SocialLinkKind.INSTAGRAM_TV
                    else -> SocialLinkKind.INSTAGRAM_POST
                }
                SocialPlatformInfo(
                    platform = SocialPlatform.INSTAGRAM,
                    linkKind = kind,
                    originalUrl = trimmed,
                    message = INSTAGRAM_NOTICE_MESSAGE,
                    importGuidance = INSTAGRAM_IMPORT_GUIDANCE
                )
            }

            else -> null
        }
    }

    fun isYouTubeHost(host: String): Boolean {
        val clean = host.lowercase().removePrefix("www.")
        return clean == "youtube.com" ||
            clean == "m.youtube.com" ||
            clean == "music.youtube.com" ||
            clean == "youtu.be" ||
            clean.endsWith(".youtube.com")
    }

    fun isInstagramHost(host: String): Boolean {
        val clean = host.lowercase().removePrefix("www.")
        return clean == "instagram.com" ||
            clean == "m.instagram.com" ||
            clean == "instagr.am" ||
            clean.endsWith(".instagram.com")
    }

    fun buildOpenInOriginalAppIntent(context: Context, info: SocialPlatformInfo): Intent {
        val parsedUri = Uri.parse(info.originalUrl)
        val appIntent = Intent(Intent.ACTION_VIEW, parsedUri).apply {
            setPackage(info.platform.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolveApp = runCatching {
            appIntent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)

        return if (canResolveApp) {
            appIntent
        } else {
            buildOpenInBrowserIntent(info.originalUrl)
        }
    }

    fun buildOpenInBrowserIntent(url: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
