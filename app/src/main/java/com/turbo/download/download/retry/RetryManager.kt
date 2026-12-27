package com.turbo.download.download.retry

import com.turbo.download.download.validation.DownloadException
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

data class RetryDecision(
    val shouldRetry: Boolean,
    val delayMs: Long
)

class RetryManager(
    private val maxRetriesPerSegment: Int = 5,
    private val baseDelayMs: Long = 1000L,
    private val maxDelayMs: Long = 30_000L
) {

    fun decide(attempt: Int, error: DownloadException): RetryDecision {
        if (!error.isRetryable || error.requiresCleanRestart) {
            return RetryDecision(shouldRetry = false, delayMs = 0L)
        }
        if (attempt >= maxRetriesPerSegment) {
            return RetryDecision(shouldRetry = false, delayMs = 0L)
        }

        val serverRetryAfterMs = error.retryAfterSeconds?.let { (it * 1000L).coerceIn(1000L, 60_000L) }
        val exponential = (baseDelayMs * 2.0.pow(attempt.toDouble())).toLong()
        val jitter = Random.nextLong(0L, 450L)
        val computedDelay = min(maxDelayMs, exponential) + jitter

        val delay = if (serverRetryAfterMs != null) {
            maxOf(serverRetryAfterMs, computedDelay)
        } else {
            computedDelay
        }
        return RetryDecision(shouldRetry = true, delayMs = delay)
    }
}
