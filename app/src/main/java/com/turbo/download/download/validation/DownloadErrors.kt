package com.turbo.download.download.validation

import com.turbo.download.storage.InsufficientStorageException
import com.turbo.download.storage.StorageDestinationUnavailableException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

sealed class DownloadException(
    val userMessage: String,
    val isRetryable: Boolean,
    val isRateLimited: Boolean = false,
    val httpCode: Int? = null,
    val requiresCleanRestart: Boolean = false,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null
) : IOException(userMessage, cause) {

    class HttpError(
        code: Int,
        message: String,
        retryable: Boolean,
        rateLimited: Boolean = false,
        retryAfterSec: Long? = null,
        requiresRestart: Boolean = false
    ) : DownloadException(
        userMessage = message,
        isRetryable = retryable,
        isRateLimited = rateLimited,
        httpCode = code,
        requiresCleanRestart = requiresRestart,
        retryAfterSeconds = retryAfterSec
    )

    class RangeNotSupported(message: String) : DownloadException(
        userMessage = message,
        isRetryable = false
    )

    class ResourceChanged(message: String) : DownloadException(
        userMessage = message,
        isRetryable = false,
        requiresCleanRestart = true
    )

    class NetworkFailure(message: String, cause: Throwable? = null) : DownloadException(
        userMessage = message,
        isRetryable = true,
        cause = cause
    )

    class SslFailure(message: String, cause: Throwable? = null) : DownloadException(
        userMessage = message,
        isRetryable = false,
        cause = cause
    )

    class StorageFailure(message: String, cause: Throwable? = null) : DownloadException(
        userMessage = message,
        isRetryable = false,
        cause = cause
    )

    class IntegrityFailure(message: String) : DownloadException(
        userMessage = message,
        isRetryable = false,
        requiresCleanRestart = true
    )
}

object DownloadErrorMapper {

    fun fromHttpCode(code: Int, retryAfterHeader: String? = null): DownloadException.HttpError {
        val retryAfter = retryAfterHeader?.trim()?.toLongOrNull()
        return when (code) {
            401 -> DownloadException.HttpError(
                code = 401,
                message = "Authentication required (HTTP 401). Sign in or provide an authorized link.",
                retryable = false
            )
            403 -> DownloadException.HttpError(
                code = 403,
                message = "Access denied or expired signed URL (HTTP 403).",
                retryable = false
            )
            404 -> DownloadException.HttpError(
                code = 404,
                message = "File not found on server (HTTP 404).",
                retryable = false
            )
            408 -> DownloadException.HttpError(
                code = 408,
                message = "Server request timed out (HTTP 408).",
                retryable = true
            )
            410 -> DownloadException.HttpError(
                code = 410,
                message = "Download link has expired and is no longer available (HTTP 410).",
                retryable = false
            )
            412 -> DownloadException.HttpError(
                code = 412,
                message = "Remote file changed on server (HTTP 412). Restarting download cleanly.",
                retryable = false,
                requiresRestart = true
            )
            416 -> DownloadException.HttpError(
                code = 416,
                message = "Requested byte range not satisfiable (HTTP 416). File size may have changed.",
                retryable = false,
                requiresRestart = true
            )
            429 -> DownloadException.HttpError(
                code = 429,
                message = "Server rate limit exceeded (HTTP 429). Reducing connections and backing off.",
                retryable = true,
                rateLimited = true,
                retryAfterSec = retryAfter
            )
            500 -> DownloadException.HttpError(
                code = 500,
                message = "Internal server error (HTTP 500).",
                retryable = true
            )
            502 -> DownloadException.HttpError(
                code = 502,
                message = "Bad gateway from upstream server (HTTP 502).",
                retryable = true
            )
            503 -> DownloadException.HttpError(
                code = 503,
                message = "Server temporarily unavailable or overloaded (HTTP 503).",
                retryable = true,
                rateLimited = true,
                retryAfterSec = retryAfter
            )
            504 -> DownloadException.HttpError(
                code = 504,
                message = "Gateway timeout (HTTP 504).",
                retryable = true
            )
            in 500..599 -> DownloadException.HttpError(
                code = code,
                message = "Server error (HTTP $code).",
                retryable = true
            )
            else -> DownloadException.HttpError(
                code = code,
                message = "Unexpected HTTP error (HTTP $code).",
                retryable = false
            )
        }
    }

    fun fromThrowable(throwable: Throwable): DownloadException {
        if (throwable is DownloadException) return throwable
        return when (throwable) {
            is StorageDestinationUnavailableException -> DownloadException.StorageFailure(
                message = throwable.message ?: "Selected download folder is unavailable.",
                cause = throwable
            )
            is InsufficientStorageException -> DownloadException.StorageFailure(
                message = throwable.message ?: "Insufficient device storage.",
                cause = throwable
            )
            is SSLHandshakeException, is SSLException -> DownloadException.SslFailure(
                message = "Secure SSL/TLS certificate validation failed. Connection blocked for safety.",
                cause = throwable
            )
            is UnknownHostException -> DownloadException.NetworkFailure(
                message = "DNS resolution failed. Check server address or internet connection.",
                cause = throwable
            )
            is SocketTimeoutException -> DownloadException.NetworkFailure(
                message = "Connection timed out while transferring data.",
                cause = throwable
            )
            is ConnectException -> DownloadException.NetworkFailure(
                message = "Unable to connect to remote server.",
                cause = throwable
            )
            is SocketException -> DownloadException.NetworkFailure(
                message = "Network connection interrupted.",
                cause = throwable
            )
            is SecurityException -> DownloadException.StorageFailure(
                message = "Permission denied accessing destination storage.",
                cause = throwable
            )
            is IOException -> DownloadException.NetworkFailure(
                message = throwable.message ?: "I/O error during download.",
                cause = throwable
            )
            else -> DownloadException.StorageFailure(
                message = throwable.message ?: "Unexpected download error.",
                cause = throwable
            )
        }
    }
}
