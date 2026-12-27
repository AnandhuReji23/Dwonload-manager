package com.turbo.download.download.optimizer

import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.network.NetworkState

data class OptimizationInput(
    val currentConnections: Int,
    val currentSpeedBytesPerSec: Long,
    val previousSpeedBytesPerSec: Long,
    val recentFailures: Int,
    val rateLimitedEvents: Int,
    val remainingBytes: Long,
    val networkState: NetworkState,
    val availableBudget: Int
)

class ConnectionOptimizer {

    /**
     * Selects the initial connection count for a download based on Dynamic or Manual mode.
     * In Dynamic mode, starts conservatively and scales up only when throughput measurements justify it.
     */
    fun chooseInitialConnections(
        settings: AppSettings,
        totalBytes: Long,
        supportsRange: Boolean,
        networkState: NetworkState,
        availableBudget: Int
    ): Int {
        if (!supportsRange || totalBytes <= 0L) return 1

        val sizeCappedMax = maxConnectionsForFileSize(totalBytes)
        val hardCap = minOf(
            ConnectionLimits.MAX_CONNECTIONS_PER_FILE,
            sizeCappedMax,
            availableBudget.coerceAtLeast(1)
        )

        if (settings.connectionMode == ConnectionMode.MANUAL) {
            val manualTarget = ConnectionLimits.sanitizeManualCount(settings.manualConnectionCount)
            return manualTarget.coerceIn(1, hardCap)
        }

        // Dynamic mode: conservative start tuned by device memory, network type, and file size
        val isLowRam = isLowRamRuntime()
        val conservativeStart = when {
            totalBytes < 1L * 1024L * 1024L -> 2
            totalBytes < 10L * 1024L * 1024L -> if (networkState.isWifi && !isLowRam) 4 else 2
            totalBytes < 100L * 1024L * 1024L -> if (networkState.isWifi && !isLowRam) 6 else 4
            else -> if (networkState.isWifi && !isLowRam) 8 else 4
        }

        return conservativeStart.coerceIn(1, hardCap)
    }

    /**
     * Adaptive runtime scaling for Dynamic mode.
     * Returns the updated target connection count (always between 1 and 32).
     */
    fun evaluateDynamicAdjustment(input: OptimizationInput): Int {
        val current = input.currentConnections.coerceIn(1, ConnectionLimits.MAX_CONNECTIONS_PER_FILE)
        val hardCap = minOf(
            ConnectionLimits.MAX_CONNECTIONS_PER_FILE,
            maxConnectionsForFileSize(input.remainingBytes),
            input.availableBudget.coerceAtLeast(1)
        )

        // Immediate scale-down on rate limiting (HTTP 429 / 503)
        if (input.rateLimitedEvents > 0) {
            return (current / 2).coerceAtLeast(1)
        }

        // Scale down on repeated connection errors or offline/unstable network
        if (!input.networkState.isConnected || input.recentFailures >= 2) {
            return (current - 2).coerceAtLeast(1)
        }

        // Scale down if throughput degraded substantially (> 22% drop)
        if (input.previousSpeedBytesPerSec > 64L * 1024L &&
            input.currentSpeedBytesPerSec < (input.previousSpeedBytesPerSec * 78L) / 100L
        ) {
            return (current - 1).coerceAtLeast(1)
        }

        // Scale up conservatively only when throughput improved and system resources permit
        val isLowRam = isLowRamRuntime()
        val maxDynamicForDevice = when {
            isLowRam -> 8
            !input.networkState.isWifi -> 12
            else -> ConnectionLimits.MAX_CONNECTIONS_PER_FILE
        }
        val effectiveCap = minOf(hardCap, maxDynamicForDevice)

        val improved = input.previousSpeedBytesPerSec == 0L ||
            input.currentSpeedBytesPerSec >= (input.previousSpeedBytesPerSec * 108L) / 100L

        if (improved && input.recentFailures == 0 && current < effectiveCap && input.remainingBytes > 2L * 1024L * 1024L) {
            val step = if (current < 8) 2 else 4
            return (current + step).coerceAtMost(effectiveCap)
        }

        return current.coerceIn(1, effectiveCap.coerceAtLeast(1))
    }

    private fun maxConnectionsForFileSize(bytes: Long): Int {
        return when {
            bytes <= 0L -> 1
            bytes < 512L * 1024L -> 1
            bytes < 2L * 1024L * 1024L -> 4
            bytes < 8L * 1024L * 1024L -> 8
            bytes < 32L * 1024L * 1024L -> 16
            else -> ConnectionLimits.MAX_CONNECTIONS_PER_FILE
        }
    }

    private fun isLowRamRuntime(): Boolean {
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
        return maxHeapMb < 192L
    }
}
