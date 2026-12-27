package com.turbo.download.download.engine

import com.turbo.download.download.validation.DownloadErrorMapper
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.RemoteFileMetadata
import com.turbo.download.network.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class RangeDetector(
    private val okHttpClient: OkHttpClient,
    private val validator: DownloadValidator = DownloadValidator()
) {

    suspend fun probe(url: String): RemoteFileMetadata = withContext(Dispatchers.IO) {
        val validationError = UrlValidator.validateUrlError(url)
        if (validationError != null) {
            throw IllegalArgumentException(validationError)
        }

        // Step 1: Attempt lightweight HEAD probe
        val headResult = runCatching { executeHead(url) }.getOrNull()

        // Step 2: Confirm actual byte-range support with a real 1-byte Range probe (Range: bytes=0-0)
        // Some servers advertise Accept-Ranges: bytes on HEAD but still return 200 on Range GET,
        // or reject HEAD with 405/403 while fully supporting GET Range requests.
        val rangeProbe = executeZeroByteRangeProbe(headResult?.resolvedUrl ?: url)

        if (rangeProbe != null) {
            val resolvedFilename = if (rangeProbe.filename.isNotBlank()) {
                rangeProbe.filename
            } else {
                headResult?.filename ?: UrlValidator.inferFilename(rangeProbe.resolvedUrl)
            }
            return@withContext rangeProbe.copy(
                originalUrl = url,
                filename = resolvedFilename,
                etag = rangeProbe.etag ?: headResult?.etag,
                lastModified = rangeProbe.lastModified ?: headResult?.lastModified,
                contentLength = if (rangeProbe.contentLength > 0L) {
                    rangeProbe.contentLength
                } else {
                    headResult?.contentLength ?: -1L
                }
            )
        }

        if (headResult != null) {
            return@withContext headResult
        }

        throw DownloadErrorMapper.fromHttpCode(503)
    }

    fun hasRemoteResourceChanged(
        previousEtag: String?,
        previousLastModified: String?,
        previousTotalBytes: Long,
        fresh: RemoteFileMetadata
    ): Boolean {
        if (previousTotalBytes > 0L && fresh.contentLength > 0L && previousTotalBytes != fresh.contentLength) {
            return true
        }
        if (!previousEtag.isNullOrBlank() && !fresh.etag.isNullOrBlank()) {
            if (normalizeValidator(previousEtag) != normalizeValidator(fresh.etag)) {
                return true
            }
        }
        if (!previousLastModified.isNullOrBlank() && !fresh.lastModified.isNullOrBlank()) {
            if (previousLastModified.trim() != fresh.lastModified.trim()) {
                return true
            }
        }
        return false
    }

    private fun executeHead(url: String): RemoteFileMetadata? {
        val request = Request.Builder()
            .url(url)
            .head()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code in listOf(401, 403, 404, 410)) {
                    // Fall through to GET probe in case server blocks HEAD specifically
                    return null
                }
                return null
            }
            val resolvedUrl = response.request.url.toString()
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = response.header("Accept-Ranges")?.lowercase() ?: ""
            val contentDisposition = response.header("Content-Disposition")
            val mimeType = response.header("Content-Type")?.substringBefore(';')?.trim()
                ?.ifBlank { "application/octet-stream" } ?: "application/octet-stream"

            return RemoteFileMetadata(
                originalUrl = url,
                resolvedUrl = resolvedUrl,
                filename = UrlValidator.inferFilename(resolvedUrl, contentDisposition, mimeType),
                mimeType = mimeType,
                contentLength = contentLength,
                supportsRange = acceptRanges.contains("bytes") && contentLength > 0L,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                statusCode = response.code
            )
        }
    }

    private fun executeZeroByteRangeProbe(url: String): RemoteFileMetadata? {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .get()
            .build()

        val call = okHttpClient.newCall(request)
        call.execute().use { response ->
            val code = response.code
            val resolvedUrl = response.request.url.toString()
            val contentDisposition = response.header("Content-Disposition")
            val mimeType = response.header("Content-Type")?.substringBefore(';')?.trim()
                ?.ifBlank { "application/octet-stream" } ?: "application/octet-stream"
            val etag = response.header("ETag")
            val lastModified = response.header("Last-Modified")

            return when (code) {
                206 -> {
                    val contentRange = validator.parseContentRange(response.header("Content-Range"))
                    val totalSize = contentRange?.totalLength
                        ?: response.header("Content-Length")?.toLongOrNull()
                        ?: -1L
                    val verifiedRange = contentRange != null &&
                        contentRange.startByte == 0L &&
                        contentRange.endByte == 0L &&
                        totalSize > 0L
                    RemoteFileMetadata(
                        originalUrl = url,
                        resolvedUrl = resolvedUrl,
                        filename = UrlValidator.inferFilename(resolvedUrl, contentDisposition, mimeType),
                        mimeType = mimeType,
                        contentLength = totalSize,
                        supportsRange = verifiedRange,
                        etag = etag,
                        lastModified = lastModified,
                        statusCode = 206
                    )
                }
                200 -> {
                    // Server ignored Range header and sent full response -> NEVER treat 200 as partial content.
                    // Cancel the call immediately so we don't drain a potentially multi-GB body during probing.
                    val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                    call.cancel()
                    RemoteFileMetadata(
                        originalUrl = url,
                        resolvedUrl = resolvedUrl,
                        filename = UrlValidator.inferFilename(resolvedUrl, contentDisposition, mimeType),
                        mimeType = mimeType,
                        contentLength = contentLength,
                        supportsRange = false,
                        etag = etag,
                        lastModified = lastModified,
                        statusCode = 200
                    )
                }
                416 -> {
                    // Empty 0-byte file or range not satisfiable; try plain GET length
                    RemoteFileMetadata(
                        originalUrl = url,
                        resolvedUrl = resolvedUrl,
                        filename = UrlValidator.inferFilename(resolvedUrl, contentDisposition, mimeType),
                        mimeType = mimeType,
                        contentLength = 0L,
                        supportsRange = false,
                        etag = etag,
                        lastModified = lastModified,
                        statusCode = 416
                    )
                }
                else -> {
                    throw DownloadErrorMapper.fromHttpCode(code, response.header("Retry-After"))
                }
            }
        }
    }

    private fun normalizeValidator(etag: String): String {
        return etag.trim().removePrefix("W/").removePrefix("w/").trim('"')
    }
}
