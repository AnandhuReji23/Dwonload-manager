package com.turbo.download.torrent.optimizer

import com.turbo.download.torrent.model.TorrentMixedMode

data class TransportTelemetrySample(
    val isWifi: Boolean,
    val isCellular: Boolean,
    val downstreamBandwidthKbps: Int,
    val tcpPeers: Int,
    val utpPeers: Int,
    val usefulActivePeers: Int,
    val averagePeerRttMs: Int,
    val timedOutRequests: Int,
    val recentConnectionErrors: Int,
    val rollingDownloadSpeedBytesPerSec: Long,
    val previousRollingSpeedBytesPerSec: Long,
    val avgUsefulPeerSpeedBytesPerSec: Long
)

data class MixedModeDecision(
    val selectedMode: TorrentMixedMode,
    val changed: Boolean,
    val reason: String
)

/**
 * Evaluates libtorrent's supported mixed-mode congestion algorithms:
 * - PREFER_TCP: does not throttle TCP connections when uTP detects latency spikes.
 * - PEER_PROPORTIONAL: scales TCP throughput proportionally with uTP under shared-link congestion.
 *
 * Strictly avoids unnecessary mid-download algorithm thrashing using:
 * 1. Minimum dwell time (90 seconds) between changes.
 * 2. Consecutive degraded evaluation windows (3 windows) before switching.
 * 3. Maximum 1 adaptive switch per network transport session (reset on Wi-Fi <-> Cellular handoff).
 */
class TorrentTransportTuner(
    private val minSwitchCooldownMs: Long = 90_000L,
    private val requiredConsecutiveTriggers: Int = 3
) {
    private var currentMode: TorrentMixedMode = TorrentMixedMode.PEER_PROPORTIONAL
    private var initialized: Boolean = false
    private var lastNetworkWasCellular: Boolean? = null
    private var lastSwitchTimeMs: Long = 0L
    private var switchesInCurrentNetwork: Int = 0
    private var consecutiveSwitchVotes: Int = 0

    fun activeMode(): TorrentMixedMode = currentMode

    fun selectInitialMode(isWifi: Boolean, isCellular: Boolean, downstreamBandwidthKbps: Int): TorrentMixedMode {
        // High-bandwidth clean Wi-Fi or 5G links (> 50 Mbps) generally benefit from avoiding uTP-induced TCP throttling;
        // slower/shared links start with peer_proportional to avoid bufferbloat/packet-loss collapse.
        val initial = if (downstreamBandwidthKbps in 1..49_999 && isCellular) {
            TorrentMixedMode.PEER_PROPORTIONAL
        } else if (isWifi || downstreamBandwidthKbps >= 50_000) {
            TorrentMixedMode.PREFER_TCP
        } else {
            TorrentMixedMode.PEER_PROPORTIONAL
        }
        currentMode = initial
        initialized = true
        lastNetworkWasCellular = isCellular
        switchesInCurrentNetwork = 0
        consecutiveSwitchVotes = 0
        return initial
    }

    fun evaluate(sample: TransportTelemetrySample, nowMs: Long): MixedModeDecision {
        if (!initialized) {
            val initial = selectInitialMode(sample.isWifi, sample.isCellular, sample.downstreamBandwidthKbps)
            lastSwitchTimeMs = nowMs
            return MixedModeDecision(initial, changed = false, reason = "Initial network-profile selection")
        }

        // Reset adaptive switch budget if transport changed (e.g., Wi-Fi <-> Cellular handoff)
        if (lastNetworkWasCellular != null && lastNetworkWasCellular != sample.isCellular) {
            lastNetworkWasCellular = sample.isCellular
            switchesInCurrentNetwork = 0
            consecutiveSwitchVotes = 0
            lastSwitchTimeMs = nowMs
            return MixedModeDecision(currentMode, changed = false, reason = "Network handoff stabilized before re-evaluating")
        }

        // Avoid unnecessary changes during an active download: enforce dwell cooldown & single switch cap per network
        if (switchesInCurrentNetwork >= 1 || (nowMs - lastSwitchTimeMs) < minSwitchCooldownMs) {
            return MixedModeDecision(currentMode, changed = false, reason = "Holding mode for active transfer stability")
        }

        val totalTransportPeers = sample.tcpPeers + sample.utpPeers
        if (totalTransportPeers < 4) {
            consecutiveSwitchVotes = 0
            return MixedModeDecision(currentMode, changed = false, reason = "Insufficient peer sample")
        }

        val highLatency = sample.averagePeerRttMs >= 260
        val elevatedLoss = sample.timedOutRequests >= 6 || sample.recentConnectionErrors >= 5
        val throughputDropped = sample.previousRollingSpeedBytesPerSec > 256_000L &&
            sample.rollingDownloadSpeedBytesPerSec < (sample.previousRollingSpeedBytesPerSec * 0.80).toLong()

        val desiredMode: TorrentMixedMode
        val triggerReason: String

        if (currentMode == TorrentMixedMode.PREFER_TCP) {
            // Switch from prefer_tcp -> peer_proportional if uTP is heavily present AND latency/loss/degradation show congestion
            val utpSignificant = sample.utpPeers >= sample.tcpPeers && sample.utpPeers >= 3
            if ((elevatedLoss || (highLatency && throughputDropped)) && utpSignificant) {
                desiredMode = TorrentMixedMode.PEER_PROPORTIONAL
                triggerReason = "High latency/loss (${sample.averagePeerRttMs}ms, ${sample.timedOutRequests} timeouts) on uTP-heavy swarm"
            } else {
                desiredMode = currentMode
                triggerReason = "prefer_tcp performing cleanly"
            }
        } else {
            // Switch from peer_proportional -> prefer_tcp if TCP seeders dominate with low latency/loss yet per-peer rate is restrained
            val tcpDominant = sample.tcpPeers > sample.utpPeers && sample.tcpPeers >= 4
            val cleanLink = sample.averagePeerRttMs in 1..180 && sample.timedOutRequests <= 2 && sample.recentConnectionErrors <= 2
            val restrainedRate = sample.usefulActivePeers >= 4 && sample.avgUsefulPeerSpeedBytesPerSec in 1L..160_000L
            if (tcpDominant && cleanLink && restrainedRate) {
                desiredMode = TorrentMixedMode.PREFER_TCP
                triggerReason = "Low-latency TCP-dominant swarm (${sample.tcpPeers} TCP vs ${sample.utpPeers} uTP) with restrained per-peer rate"
            } else {
                desiredMode = currentMode
                triggerReason = "peer_proportional performing cleanly"
            }
        }

        if (desiredMode == currentMode) {
            consecutiveSwitchVotes = 0
            return MixedModeDecision(currentMode, changed = false, reason = triggerReason)
        }

        consecutiveSwitchVotes++
        return if (consecutiveSwitchVotes >= requiredConsecutiveTriggers) {
            currentMode = desiredMode
            lastSwitchTimeMs = nowMs
            switchesInCurrentNetwork++
            consecutiveSwitchVotes = 0
            MixedModeDecision(currentMode, changed = true, reason = triggerReason)
        } else {
            MixedModeDecision(
                selectedMode = currentMode,
                changed = false,
                reason = "Confirming $desiredMode ($consecutiveSwitchVotes/$requiredConsecutiveTriggers): $triggerReason"
            )
        }
    }

    fun reset() {
        initialized = false
        lastNetworkWasCellular = null
        lastSwitchTimeMs = 0L
        switchesInCurrentNetwork = 0
        consecutiveSwitchVotes = 0
    }
}
