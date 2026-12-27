package com.turbo.download.network

import android.net.Uri
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object UrlValidator {

    private val URL_REGEX = Regex(
        """https?://[^\s<>"'{}|\\^`\[\]]+""",
        RegexOption.IGNORE_CASE
    )

    private val ILLEGAL_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    fun extractUrlFromSharedText(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()
        if (isValidHttpUrl(trimmed)) return trimmed
        val match = URL_REGEX.find(trimmed)?.value ?: return null
        val cleaned = match.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'')
        return if (isValidHttpUrl(cleaned)) cleaned else null
    }

    fun isValidHttpUrl(candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        val trimmed = candidate.trim()
        val parsed = trimmed.toHttpUrlOrNull() ?: return false
        val scheme = parsed.scheme.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return false
        if (parsed.host.isBlank()) return false
        return true
    }

    fun validateUrlError(candidate: String?): String? {
        if (candidate.isNullOrBlank()) return "Enter an HTTP or HTTPS download URL."
        val trimmed = candidate.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return "URL must start with http:// or https://."
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return "Invalid URL format. Check host name and syntax."
        if (parsed.host.isBlank()) return "URL is missing a valid host name."
        return null
    }

    fun inferFilename(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null
    ): String {
        val fromHeader = parseContentDispositionFilename(contentDisposition)
        if (!fromHeader.isNullOrBlank()) {
            return sanitizeFilename(fromHeader)
        }

        val parsed = url.toHttpUrlOrNull()
        val lastSegment = parsed?.pathSegments
            ?.lastOrNull { it.isNotBlank() }
            ?.let { raw ->
                runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }.getOrDefault(raw)
            }

        if (!lastSegment.isNullOrBlank() && lastSegment != "/") {
            val sanitized = sanitizeFilename(lastSegment)
            if (sanitized.contains('.')) return sanitized
            val ext = extensionForMimeType(mimeType)
            return if (ext != null) "$sanitized.$ext" else sanitized
        }

        val hostPrefix = parsed?.host?.replace(".", "_")?.take(24) ?: "download"
        val ext = extensionForMimeType(mimeType) ?: "bin"
        return sanitizeFilename("${hostPrefix}_${System.currentTimeMillis() % 100_000}.$ext")
    }

    fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null

        // RFC 5987: filename*=UTF-8''encoded_name
        val extMatch = Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE).find(header)
        if (extMatch != null) {
            val raw = extMatch.groupValues[1].trim().trim('"')
            val parts = raw.split("''", limit = 2)
            val encoded = if (parts.size == 2) parts[1] else raw
            val decoded = runCatching {
                URLDecoder.decode(encoded, StandardCharsets.UTF_8.name())
            }.getOrDefault(encoded)
            if (decoded.isNotBlank()) return decoded
        }

        // Standard: filename="example.zip" or filename=example.zip
        val stdMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(header)
        if (stdMatch != null) {
            val value = stdMatch.groupValues[1].trim()
            if (value.isNotBlank()) return value
        }

        return null
    }

    fun sanitizeFilename(raw: String): String {
        val base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "_")
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .trim()
            .trimStart('.')
            .take(180)
        return if (base.isBlank()) "download_${System.currentTimeMillis() % 100_000}.bin" else base
    }

    fun isSafeOpenWithUri(uri: Uri?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    fun extensionForMimeType(mimeType: String?): String? {
        val clean = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: return null
        return when (clean) {
            "application/pdf" -> "pdf"
            "application/zip" -> "zip"
            "application/x-7z-compressed" -> "7z"
            "application/x-rar-compressed" -> "rar"
            "application/gzip" -> "gz"
            "application/x-tar" -> "tar"
            "application/vnd.android.package-archive" -> "apk"
            "video/mp4" -> "mp4"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            "audio/mpeg" -> "mp3"
            "audio/flac" -> "flac"
            "audio/wav" -> "wav"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "text/plain" -> "txt"
            "text/csv" -> "csv"
            "application/json" -> "json"
            "application/epub+zip" -> "epub"
            else -> null
        }
    }
}
