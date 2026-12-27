package com.turbo.download.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.media.SocialPlatformRecognizer
import com.turbo.download.storage.FileCopyDescriptor
import com.turbo.download.torrent.parser.TorrentMetadataParser

enum class IncomingOriginMethod {
    SHARE_LINK,
    OPEN_WITH,
    SHARE_FILE,
    MANUAL_INPUT
}

sealed class IncomingContentResult {
    data class DownloadableUrl(
        val url: String,
        val suggestedFilename: String,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod
    ) : IncomingContentResult()

    data class SocialPlatformLink(
        val info: SocialPlatformInfo,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod
    ) : IncomingContentResult()

    data class MagnetLink(
        val magnetUri: String,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod
    ) : IncomingContentResult()

    data class TorrentFile(
        val uri: Uri,
        val displayName: String,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod
    ) : IncomingContentResult()

    data class RemoteTorrentUrl(
        val url: String,
        val suggestedFilename: String,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod
    ) : IncomingContentResult()

    data class SharedFiles(
        val files: List<FileCopyDescriptor>,
        val sourceApp: String
    ) : IncomingContentResult()

    data class UnsupportedContent(
        val reason: String,
        val rawSummary: String?,
        val sourceApp: String
    ) : IncomingContentResult()
}

/**
 * Centralized processor for all incoming Android intents (Chrome, Edge, Firefox, Opera, Telegram,
 * WhatsApp, Email, Android Files, YouTube, Instagram, and other apps).
 * Detects HTTP/HTTPS URLs, magnet links, .torrent files (by MIME, extension, or bencode header),
 * social platform links, and shared files without ever auto-starting any download.
 */
class IncomingContentProcessor(
    context: Context
) {
    private val appContext = context.applicationContext

    fun processIntent(intent: Intent?, referrerUri: Uri? = null): IncomingContentResult? {
        if (intent == null) return null
        val action = intent.action ?: return null
        if (action == Intent.ACTION_MAIN) return null

        val sourceApp = resolveSourceAppName(intent, referrerUri)

        return when (action) {
            Intent.ACTION_SEND -> handleActionSend(intent, sourceApp)
            Intent.ACTION_SEND_MULTIPLE -> handleActionSendMultiple(intent, sourceApp)
            Intent.ACTION_VIEW -> handleActionView(intent, sourceApp)
            else -> null
        }
    }

    private fun handleActionSend(intent: Intent, sourceApp: String): IncomingContentResult {
        // 1. Check for shared file stream (including .torrent files from Telegram, WhatsApp, Email, Files)
        val streamUri = extractSingleStreamUri(intent)
        if (streamUri != null) {
            if (isTorrentUri(streamUri, intent.type)) {
                val descriptor = inspectSharedUri(streamUri, intent.type)
                return IncomingContentResult.TorrentFile(
                    uri = streamUri,
                    displayName = descriptor?.filename ?: inferTorrentDisplayName(streamUri),
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.SHARE_FILE
                )
            }
            return buildSharedFilesResult(listOf(streamUri), intent.type, sourceApp)
        }

        // 2. Check for shared text / URL / magnet link
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(appContext)?.toString()

        // 2a. Magnet link inside shared text
        val extractedMagnet = TorrentMetadataParser.extractMagnetFromText(sharedText)
        if (extractedMagnet != null) {
            return IncomingContentResult.MagnetLink(
                magnetUri = extractedMagnet,
                sourceApp = sourceApp,
                originMethod = IncomingOriginMethod.SHARE_LINK
            )
        }

        // 2b. HTTP/HTTPS URL (including remote .torrent URLs)
        val extractedUrl = UrlValidator.extractUrlFromSharedText(sharedText)
        if (extractedUrl != null) {
            if (isRemoteTorrentUrl(extractedUrl, intent.type)) {
                return IncomingContentResult.RemoteTorrentUrl(
                    url = extractedUrl,
                    suggestedFilename = UrlValidator.inferFilename(extractedUrl, mimeType = "application/x-bittorrent"),
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.SHARE_LINK
                )
            }
            SocialPlatformRecognizer.recognize(extractedUrl)?.let { socialInfo ->
                return IncomingContentResult.SocialPlatformLink(
                    info = socialInfo,
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.SHARE_LINK
                )
            }
            return IncomingContentResult.DownloadableUrl(
                url = extractedUrl,
                suggestedFilename = UrlValidator.inferFilename(extractedUrl),
                sourceApp = sourceApp,
                originMethod = IncomingOriginMethod.SHARE_LINK
            )
        }

        val reason = when {
            sharedText.isNullOrBlank() -> "No downloadable URL, magnet link, or accessible file was included in the shared content."
            sharedText.contains("tg://", ignoreCase = true) || sharedText.contains("whatsapp://", ignoreCase = true) ->
                "Private app links cannot be downloaded directly. Share a direct HTTP/HTTPS URL, magnet link, or share the file itself."
            else -> "Shared text does not contain a valid HTTP, HTTPS, or magnet link."
        }
        return IncomingContentResult.UnsupportedContent(
            reason = reason,
            rawSummary = sharedText?.trim()?.take(180),
            sourceApp = sourceApp
        )
    }

    private fun handleActionSendMultiple(intent: Intent, sourceApp: String): IncomingContentResult {
        val uris = extractMultipleStreamUris(intent)
        if (uris.isNotEmpty()) {
            val firstTorrent = uris.firstOrNull { isTorrentUri(it, intent.type) }
            if (firstTorrent != null && uris.size == 1) {
                val descriptor = inspectSharedUri(firstTorrent, intent.type)
                return IncomingContentResult.TorrentFile(
                    uri = firstTorrent,
                    displayName = descriptor?.filename ?: inferTorrentDisplayName(firstTorrent),
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.SHARE_FILE
                )
            }
            return buildSharedFilesResult(uris, intent.type, sourceApp)
        }
        return IncomingContentResult.UnsupportedContent(
            reason = "No readable shared files were provided.",
            rawSummary = null,
            sourceApp = sourceApp
        )
    }

    private fun handleActionView(intent: Intent, sourceApp: String): IncomingContentResult {
        val uri = intent.data
        if (uri == null) {
            return IncomingContentResult.UnsupportedContent(
                reason = "Incoming link is empty.",
                rawSummary = null,
                sourceApp = sourceApp
            )
        }

        // 1. Magnet URI (magnet:?xt=urn:btih:...)
        if (uri.scheme.equals("magnet", ignoreCase = true)) {
            return IncomingContentResult.MagnetLink(
                magnetUri = uri.toString(),
                sourceApp = sourceApp,
                originMethod = IncomingOriginMethod.OPEN_WITH
            )
        }

        // 2. HTTP/HTTPS Open With link (check remote .torrent URL first!)
        if (UrlValidator.isSafeOpenWithUri(uri)) {
            val urlString = uri.toString()
            if (isRemoteTorrentUrl(urlString, intent.type)) {
                return IncomingContentResult.RemoteTorrentUrl(
                    url = urlString,
                    suggestedFilename = UrlValidator.inferFilename(urlString, mimeType = "application/x-bittorrent"),
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.OPEN_WITH
                )
            }
            SocialPlatformRecognizer.recognize(urlString)?.let { socialInfo ->
                return IncomingContentResult.SocialPlatformLink(
                    info = socialInfo,
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.OPEN_WITH
                )
            }
            return IncomingContentResult.DownloadableUrl(
                url = urlString,
                suggestedFilename = UrlValidator.inferFilename(urlString, mimeType = intent.type),
                sourceApp = sourceApp,
                originMethod = IncomingOriginMethod.OPEN_WITH
            )
        }

        // 3. Content URI or File URI opened via Open With (.torrent detection via MIME, name, or header peek!)
        if (uri.scheme.equals("content", ignoreCase = true) || uri.scheme.equals("file", ignoreCase = true)) {
            if (isTorrentUri(uri, intent.type)) {
                val descriptor = inspectSharedUri(uri, intent.type)
                return IncomingContentResult.TorrentFile(
                    uri = uri,
                    displayName = descriptor?.filename ?: inferTorrentDisplayName(uri),
                    sourceApp = sourceApp,
                    originMethod = IncomingOriginMethod.OPEN_WITH
                )
            }
            return buildSharedFilesResult(listOf(uri), intent.type, sourceApp)
        }

        return IncomingContentResult.UnsupportedContent(
            reason = "Unsupported link scheme '${uri.scheme ?: "unknown"}'. HTTP/HTTPS, magnet links, .torrent files, and shared content files are supported.",
            rawSummary = uri.toString().take(180),
            sourceApp = sourceApp
        )
    }

    fun isTorrentUri(uri: Uri, intentMimeType: String?): Boolean {
        val intentMime = intentMimeType?.lowercase().orEmpty()
        if (intentMime == "application/x-bittorrent" || intentMime == "application/bittorrent") {
            return true
        }
        val resolverMime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()?.lowercase().orEmpty()
        if (resolverMime == "application/x-bittorrent" || resolverMime == "application/bittorrent") {
            return true
        }
        val path = uri.lastPathSegment.orEmpty()
        if (path.endsWith(".torrent", ignoreCase = true)) {
            return true
        }
        val displayName = queryDisplayName(uri)
        if (displayName != null && displayName.endsWith(".torrent", ignoreCase = true)) {
            return true
        }
        // Fallback header sniff for browsers/apps sending .torrent as application/octet-stream
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(256)
                val read = stream.read(header)
                read > 12 && TorrentMetadataParser.looksLikeBencodeTorrent(header.copyOf(read))
            } ?: false
        }.getOrDefault(false)
    }

    fun isRemoteTorrentUrl(url: String, intentMimeType: String?): Boolean {
        if (intentMimeType.equals("application/x-bittorrent", ignoreCase = true)) return true
        val pathWithoutQuery = url.substringBefore('?').substringBefore('#')
        return pathWithoutQuery.endsWith(".torrent", ignoreCase = true)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    private fun inferTorrentDisplayName(uri: Uri): String {
        val name = queryDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "download.torrent"
        return UrlValidator.sanitizeFilename(name)
    }

    private fun buildSharedFilesResult(
        uris: List<Uri>,
        fallbackMimeType: String?,
        sourceApp: String
    ): IncomingContentResult {
        val descriptors = uris.mapNotNull { uri -> inspectSharedUri(uri, fallbackMimeType) }
        if (descriptors.isEmpty()) {
            return IncomingContentResult.UnsupportedContent(
                reason = "Unable to read the shared file. The sender app may not have granted read permission.",
                rawSummary = uris.firstOrNull()?.toString()?.take(180),
                sourceApp = sourceApp
            )
        }
        return IncomingContentResult.SharedFiles(
            files = descriptors,
            sourceApp = sourceApp
        )
    }

    fun inspectSharedUri(uri: Uri, fallbackMimeType: String? = null): FileCopyDescriptor? {
        if (!uri.scheme.equals("content", ignoreCase = true) && !uri.scheme.equals("file", ignoreCase = true)) {
            return null
        }
        val resolver = appContext.contentResolver
        val resolvedMime = runCatching { resolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: fallbackMimeType?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: "application/octet-stream"

        var displayName: String? = null
        var sizeBytes = -1L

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
                    if (nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        // Verify readability via ContentResolver without reading whole file into memory
        val isReadable = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (sizeBytes < 0L && afd.length >= 0L) {
                    sizeBytes = afd.length
                }
                true
            } ?: resolver.openInputStream(uri)?.use { true } ?: false
        }.getOrDefault(false)

        if (!isReadable) return null

        val inferredName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: run {
                val ext = UrlValidator.extensionForMimeType(resolvedMime) ?: "bin"
                "shared_file_${System.currentTimeMillis() % 100_000}.$ext"
            }

        return FileCopyDescriptor(
            sourceUri = uri,
            filename = UrlValidator.sanitizeFilename(inferredName),
            mimeType = resolvedMime,
            sizeBytes = sizeBytes
        )
    }

    fun resolveSourceAppName(intent: Intent, referrerUri: Uri?): String {
        val pkgFromReferrer = referrerUri?.takeIf { it.scheme == "android-app" }?.host
        val extraReferrer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_REFERRER, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_REFERRER)
        }
        val pkgFromExtra = extraReferrer?.takeIf { it.scheme == "android-app" }?.host
        val pkgFromName = intent.getStringExtra(Intent.EXTRA_REFERRER_NAME)
            ?.removePrefix("android-app://")
            ?.substringBefore('/')

        val pkg = listOfNotNull(pkgFromReferrer, pkgFromExtra, pkgFromName)
            .firstOrNull { it.isNotBlank() }

        return friendlyAppNameForPackage(pkg)
    }

    fun friendlyAppNameForPackage(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "External App"
        return when (packageName.lowercase()) {
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary" -> "Google Chrome"
            "com.microsoft.emmx", "com.microsoft.emmx.beta" -> "Microsoft Edge"
            "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix" -> "Mozilla Firefox"
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "org.telegram.plus" -> "Telegram"
            "com.whatsapp" -> "WhatsApp"
            "com.whatsapp.w4b" -> "WhatsApp Business"
            "com.brave.browser" -> "Brave Browser"
            "com.sec.android.app.sbrowser" -> "Samsung Internet"
            "com.opera.browser", "com.opera.mini.native" -> "Opera"
            "com.google.android.apps.nbu.files", "com.android.documentsui", "com.google.android.documentsui" -> "Android Files"
            "com.google.android.gm" -> "Gmail"
            "com.microsoft.office.outlook" -> "Outlook"
            else -> runCatching {
                val pm = appContext.packageManager
                val appInfo = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault("External App")
        }
    }

    private fun extractSingleStreamUri(intent: Intent): Uri? {
        val fromExtra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (fromExtra != null) return fromExtra

        val clip = intent.clipData ?: return null
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri
            if (uri != null) return uri
        }
        return null
    }

    private fun extractMultipleStreamUris(intent: Intent): List<Uri> {
        val result = LinkedHashSet<Uri>()
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }
        list?.let { result.addAll(it) }

        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { result.add(it) }
            }
        }
        return result.toList()
    }
}
