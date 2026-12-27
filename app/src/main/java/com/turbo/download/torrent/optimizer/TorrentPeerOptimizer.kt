package com.turbo.download.torrent.optimizer

import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.torrent.model.TorrentSettings

data class TorrentSwarmSnapshot(
    val infoHash: String,
    val availablePeers: Int = 0,
    val seeders: Int = 0,
    val connectedPeers: Int = 0,
    val usefulActivePeers: Int = 0,
    val stalledPeers: Int = 0,
    val downloadSpeedBytesPerSec: Long = 0L,
    val rollingDownloadSpeedBytesPerSec: Long = downloadSpeedBytesPerSec,
    val uploadSpeedBytesPerSec: Long = 0L,
    val previousDownloadSpeedBytesPerSec: Long = 0L,
    val previousRollingSpeedBytesPerSec: Long = previousDownloadSpeedBytesPerSec,
    val currentAllocatedPeers: Int = 18,
    val lastEvaluatedPeerLimit: Int = currentAllocatedPeers,
    val priorityWeight: Int = 1,
    val isCellularNetwork: Boolean = false,
    /** Legacy compatibility alias; cellular no longer imposes an artificial 24-peer cap */
    val isMeteredOrWeakNetwork: Boolean = false,
    /** Real Android NetworkCapabilities link downstream estimate in Kbps (0 = unknown) */
    val downstreamBandwidthKbps: Int = 0,
    /** Real average RTT across connected peers in ms (0 = unknown) */
    val averagePeerRttMs: Int = 0,
    /** Real timed-out block requests across connected peers (packet loss / congestion indicator) */
    val timedOutRequests: Int = 0,
    /** Connected peers currently throttled by disk write backpressure (bw_disk) */
    val diskBackpressurePeers: Int = 0,
    val isLowMemoryDevice: Boolean = false,
    val deviceRecommendedMaxPeers: Int = TorrentPeerLimits.MAX_PEERS_PER_TORRENT,
    val recentConnectionErrors: Int = 0,
    val avgUsefulPeerSpeedBytesPerSec: Long = 0L
)

data class PeerAllocationPlan(
    val globalPeerLimit: Int,
    val perTorrentPeerLimits: Map<String, Int>
) {
    val totalAllocatedPeers: Int
        get() = perTorrentPeerLimits.values.sum()
}

/**
 * Dynamic & Manual BitTorrent Peer Connection Optimizer.
 *
 * Strictly enforces TWO independent ceilings:
 * 1. Per-torrent ceiling (AUTO dynamic 5..36 on BOTH Wi-Fi and cellular, or MANUAL 5/6/10/18/32/36 — never > 36).
 * 2. Global peer ceiling across all active torrents (configurable 20..150, default 50).
 *
 * In AUTO mode, peer allocation scales up to 36 on both Wi-Fi and mobile data whenever real
 * network quality, throughput, peer usefulness, latency, and device resources support it,
 * and backs off automatically whenever congestion, latency, disk backpressure, or throughput
 * regression occurs.
 */
class TorrentPeerOptimizer {

    fun computeRollingAverageSpeed(samplesBytesPerSec: Collection<Long>): Long {
        if (samplesBytesPerSec.isEmpty()) return 0L
        var sum = 0L
        var count = 0
        for (sample in samplesBytesPerSec) {
            if (sample >= 0L) {
                sum += sample
                count++
            }
        }
        return if (count > 0) sum / count else 0L
    }

    fun computeRollingEtaSeconds(remainingBytes: Long, rollingSpeedBytesPerSec: Long): Long? {
        if (remainingBytes <= 0L || rollingSpeedBytesPerSec < 1024L) return null
        return (remainingBytes / rollingSpeedBytesPerSec).coerceAtLeast(1L)
    }

    fun computeAllocationPlan(
        settings: TorrentSettings,
        activeSwarms: List<TorrentSwarmSnapshot>
    ): PeerAllocationPlan {
        val globalLimit = TorrentPeerLimits.sanitizeGlobalPeerLimit(settings.globalPeerLimit)
        if (activeSwarms.isEmpty()) {
            return PeerAllocationPlan(globalPeerLimit = globalLimit, perTorrentPeerLimits = emptyMap())
        }

        val activeCount = activeSwarms.size
        val manualCap = TorrentPeerLimits.sanitizeManualPeerCount(settings.manualMaxPeersPerTorrent)

        // Step 1: Compute each torrent's desired peer limit independently
        val desiredByHash = LinkedHashMap<String, Int>(activeCount)
        for (swarm in activeSwarms) {
            val desired = when (settings.peerMode) {
                TorrentPeerMode.MANUAL -> manualCap
                TorrentPeerMode.AUTO -> computeAutoPeersForSwarm(
                    swarm = swarm,
                    activeCount = activeCount,
                    globalLimit = globalLimit
                )
            }
            desiredByHash[swarm.infoHash] = desired.coerceIn(
                TorrentPeerLimits.MIN_PEERS_PER_TORRENT,
                TorrentPeerLimits.MAX_PEERS_PER_TORRENT
            )
        }

        // Step 2: Independently enforce the Global Peer Limit across all active torrents
        val allocated = enforceGlobalCeiling(
            desiredByHash = desiredByHash,
            priorityWeights = activeSwarms.associate { it.infoHash to it.priorityWeight },
            globalLimit = globalLimit
        )

        return PeerAllocationPlan(
            globalPeerLimit = globalLimit,
            perTorrentPeerLimits = allocated
        )
    }

    fun computeAutoPeersForSwarm(
        swarm: TorrentSwarmSnapshot,
        activeCount: Int,
        globalLimit: Int
    ): Int {
        val fairShare = (globalLimit / activeCount.coerceAtLeast(1))
            .coerceIn(TorrentPeerLimits.MIN_PEERS_PER_TORRENT, TorrentPeerLimits.MAX_PEERS_PER_TORRENT)

        val effectiveSpeed = if (swarm.rollingDownloadSpeedBytesPerSec > 0L) {
            swarm.rollingDownloadSpeedBytesPerSec
        } else {
            swarm.downloadSpeedBytesPerSec
        }
        val prevSpeed = if (swarm.previousRollingSpeedBytesPerSec > 0L) {
            swarm.previousRollingSpeedBytesPerSec
        } else {
            swarm.previousDownloadSpeedBytesPerSec
        }

        // Base allocation driven by real swarm availability (works identically on Wi-Fi and cellular)
        val swarmCandidates = maxOf(swarm.availablePeers, swarm.seeders + swarm.connectedPeers)
        var target = when {
            swarmCandidates <= 0 -> minOf(18, fairShare) // Discovery bootstrap before swarm list arrives
            swarmCandidates <= 8 -> maxOf(TorrentPeerLimits.MIN_PEERS_PER_TORRENT, swarmCandidates + 2)
            swarmCandidates <= 16 -> minOf(20, maxOf(12, swarmCandidates + 2))
            swarmCandidates <= 28 -> minOf(28, fairShare)
            else -> minOf(32, fairShare)
        }

        val usefulRatio = if (swarm.connectedPeers > 0) {
            swarm.usefulActivePeers.toDouble() / swarm.connectedPeers.toDouble()
        } else {
            0.0
        }
        val improvingThroughput = effectiveSpeed > prevSpeed + 64_000L
        val healthyLatencyAndLoss = (swarm.averagePeerRttMs == 0 || swarm.averagePeerRttMs < 260) &&
            swarm.timedOutRequests < 4 &&
            swarm.recentConnectionErrors < 3 &&
            swarm.diskBackpressurePeers < 2

        // Throughput & useful-peer driven expansion up to 36 on BOTH Wi-Fi and cellular when real quality supports it
        val strongUsefulSwarm = swarm.usefulActivePeers >= 6 && usefulRatio >= 0.35
        val healthySeederSwarm = swarm.seeders >= 10 && effectiveSpeed >= 256_000L && swarmCandidates > swarm.connectedPeers
        val stagnantZeroSeederSwarm = swarm.seeders == 0 && swarm.availablePeers > 0 && effectiveSpeed < 32_000L && swarm.usefulActivePeers == 0
        if (stagnantZeroSeederSwarm) {
            // Avoid wasting sockets on dead/stagnant swarms with zero seeders
            target = minOf(target, 12)
        } else if ((strongUsefulSwarm || healthySeederSwarm) && healthyLatencyAndLoss) {
            val step = if (improvingThroughput || swarm.seeders >= 12) 6 else 4
            target = (target + step).coerceAtMost(minOf(TorrentPeerLimits.MAX_PEERS_PER_TORRENT, fairShare))
        } else if (swarm.stalledPeers >= 4 && swarm.availablePeers > swarm.connectedPeers + 6 && healthyLatencyAndLoss) {
            // Give libtorrent room to dial fresh candidates while peer_turnover evicts stalled peers
            target = (target + 4).coerceAtMost(minOf(32, fairShare))
        }

        // Upload reciprocity bonus when healthy peer exchange is active and link is not congested
        if (swarm.uploadSpeedBytesPerSec > 128_000L && effectiveSpeed > 256_000L && healthyLatencyAndLoss) {
            target = (target + 2).coerceAtMost(minOf(TorrentPeerLimits.MAX_PEERS_PER_TORRENT, fairShare))
        }

        // Anti-regression guard: do NOT force maximum connections when adding peers hurts rolling throughput
        val increasedLimitPreviously = swarm.currentAllocatedPeers > swarm.lastEvaluatedPeerLimit
        if (increasedLimitPreviously &&
            prevSpeed > 256_000L &&
            effectiveSpeed < (prevSpeed * 0.88).toLong()
        ) {
            target = minOf(target, (swarm.currentAllocatedPeers - 4).coerceAtLeast(TorrentPeerLimits.MIN_PEERS_PER_TORRENT))
        } else if (swarm.currentAllocatedPeers >= 20 &&
            prevSpeed > 256_000L &&
            effectiveSpeed < (prevSpeed * 0.82).toLong()
        ) {
            target = minOf(target, (swarm.currentAllocatedPeers - 3).coerceAtLeast(TorrentPeerLimits.MIN_PEERS_PER_TORRENT))
        }

        // Real network-quality guardrails (driven by measured link bandwidth, latency, packet loss, NOT cellular transport type!)
        if (swarm.downstreamBandwidthKbps in 1..2_999) {
            // Very slow link (< 3 Mbps, e.g., 3G/congested Wi-Fi): avoid splitting tiny bandwidth across 36 sockets
            target = minOf(target, 14)
        } else if (swarm.downstreamBandwidthKbps in 3_000..9_999) {
            // Modest link (3-10 Mbps): 24 peers easily saturates without excessive overhead
            target = minOf(target, 24)
        }

        // High latency + packet loss / request timeouts: reduce concurrency rather than flooding a congested link
        if (swarm.averagePeerRttMs >= 350 && swarm.timedOutRequests >= 4) {
            target = minOf(target, (swarm.currentAllocatedPeers - 4).coerceAtLeast(10))
        } else if (swarm.timedOutRequests >= 6) {
            target = (target - 6).coerceAtLeast(TorrentPeerLimits.MIN_PEERS_PER_TORRENT)
        }

        // Flash disk backpressure: pause scaling or step back when storage write queue is saturated
        if (swarm.diskBackpressurePeers >= 3) {
            target = minOf(target, (swarm.currentAllocatedPeers - 4).coerceAtLeast(12))
        }

        // Device RAM / resource profile ceiling
        val resourceCap = if (swarm.isLowMemoryDevice) {
            minOf(swarm.deviceRecommendedMaxPeers, 24)
        } else {
            swarm.deviceRecommendedMaxPeers.coerceIn(
                TorrentPeerLimits.MIN_PEERS_PER_TORRENT,
                TorrentPeerLimits.MAX_PEERS_PER_TORRENT
            )
        }
        target = minOf(target, resourceCap)

        // Elevated real connection/handshake errors
        if (swarm.recentConnectionErrors >= 4) {
            val penalty = swarm.recentConnectionErrors * 2
            target = (target - penalty).coerceAtLeast(TorrentPeerLimits.MIN_PEERS_PER_TORRENT)
        }

        return target.coerceIn(
            TorrentPeerLimits.MIN_PEERS_PER_TORRENT,
            TorrentPeerLimits.MAX_PEERS_PER_TORRENT
        )
    }

    private fun enforceGlobalCeiling(
        desiredByHash: Map<String, Int>,
        priorityWeights: Map<String, Int>,
        globalLimit: Int
    ): Map<String, Int> {
        val totalDesired = desiredByHash.values.sum()
        if (totalDesired <= globalLimit) {
            return desiredByHash
        }

        // Proportionally scale down respecting priority weights, ensuring every active torrent gets >= 1 peer
        val result = LinkedHashMap<String, Int>(desiredByHash.size)
        val totalWeight = desiredByHash.entries.sumOf { (hash, desired) ->
            val pFactor = when (priorityWeights[hash] ?: 1) {
                2 -> 1.25
                0 -> 0.80
                else -> 1.0
            }
            desired * pFactor
        }.coerceAtLeast(1.0)

        var remaining = globalLimit
        val sortedEntries = desiredByHash.entries.sortedByDescending { priorityWeights[it.key] ?: 1 }
        sortedEntries.forEachIndexed { idx, (hash, desired) ->
            val slotsLeft = sortedEntries.size - idx - 1
            val pFactor = when (priorityWeights[hash] ?: 1) {
                2 -> 1.25
                0 -> 0.80
                else -> 1.0
            }
            val scaled = ((desired * pFactor / totalWeight) * globalLimit).toInt()
            val maxAllowed = (remaining - slotsLeft).coerceAtLeast(1)
            val assigned = scaled
                .coerceAtLeast(1)
                .coerceAtMost(desired)
                .coerceAtMost(TorrentPeerLimits.MAX_PEERS_PER_TORRENT)
                .coerceAtMost(maxAllowed)
            result[hash] = assigned
            remaining -= assigned
        }

        // Distribute any leftover budget up to each torrent's desired ceiling (never exceeding global or per-torrent limits)
        if (remaining > 0) {
            for ((hash, desired) in sortedEntries) {
                if (remaining <= 0) break
                val current = result[hash] ?: 0
                val headroom = (desired - current).coerceAtLeast(0)
                if (headroom > 0) {
                    val add = minOf(headroom, remaining)
                    result[hash] = current + add
                    remaining -= add
                }
            }
        }

        return result
    }
}
