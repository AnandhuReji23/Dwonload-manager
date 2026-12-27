package com.turbo.download.torrent.diagnostics

import com.turbo.download.torrent.model.TorrentMixedMode
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.torrent.model.TorrentSettings
import com.turbo.download.torrent.model.TorrentStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Supported benchmark peer-allocation comparison slots.
 * Selecting a preset NEVER mutates working engine settings automatically.
 */
enum class BenchmarkConfigPreset(
    val id: String,
    val label: String,
    val peerMode: TorrentPeerMode,
    val manualPeers: Int?
) {
    AUTO("AUTO", "AUTO", TorrentPeerMode.AUTO, null),
    PEERS_10("10_PEERS", "10 Peers", TorrentPeerMode.MANUAL, 10),
    PEERS_18("18_PEERS", "18 Peers", TorrentPeerMode.MANUAL, 18),
    PEERS_32("32_PEERS", "32 Peers", TorrentPeerMode.MANUAL, 32),
    PEERS_36("36_PEERS", "36 Peers", TorrentPeerMode.MANUAL, 36);

    fun matchesSettings(settings: TorrentSettings): Boolean {
        return when (peerMode) {
            TorrentPeerMode.AUTO -> settings.peerMode == TorrentPeerMode.AUTO
            TorrentPeerMode.MANUAL -> settings.peerMode == TorrentPeerMode.MANUAL &&
                settings.manualMaxPeersPerTorrent == manualPeers
        }
    }

    companion object {
        fun fromSettings(settings: TorrentSettings): BenchmarkConfigPreset? {
            return entries.firstOrNull { it.matchesSettings(settings) }
        }

        fun describeSettings(settings: TorrentSettings): String {
            return when (settings.peerMode) {
                TorrentPeerMode.AUTO -> "AUTO (dynamic up to 36)"
                TorrentPeerMode.MANUAL -> "Manual ${settings.manualMaxPeersPerTorrent} peers"
            }
        }
    }
}

/**
 * Single real-time sample capturing all 18 live diagnostic measurements.
 * Values come strictly from active Android, NetworkCapabilities, and libtorrent4j telemetry.
 */
data class LiveTorrentDiagnosticSnapshot(
    val timestampMs: Long = 0L,
    val torrentId: Long? = null,
    val torrentName: String = "",
    val infoHash: String = "",
    val torrentStatus: TorrentStatus? = null,
    // 1. Current network type
    val networkType: String = "Offline",
    // 2. Measured network throughput (aggregate active torrent down+up payload B/s) + OS link capacity
    val measuredNetworkThroughputBytesPerSec: Long = 0L,
    val linkDownstreamCapacityKbps: Int = 0,
    // 3. Current transport algorithm
    val transportAlgorithm: TorrentMixedMode = TorrentMixedMode.PREFER_TCP,
    // 4. Connected peers
    val connectedPeers: Int = 0,
    // 5. Useful active peers
    val usefulActivePeers: Int = 0,
    // 6. Stalled peers
    val stalledPeers: Int = 0,
    // 7. Current peer allocation
    val currentPeerAllocation: Int = 0,
    val activeEngineConfigLabel: String = "AUTO (dynamic up to 36)",
    // 8. Average download speed over 15 seconds
    val rolling15sDownloadSpeedBytesPerSec: Long = 0L,
    // Instantaneous download speed for sample averaging
    val instantDownloadSpeedBytesPerSec: Long = 0L,
    // 9. Peak download speed
    val peakDownloadSpeedBytesPerSec: Long = 0L,
    // 10. Average throughput per peer
    val avgThroughputPerPeerBytesPerSec: Long = 0L,
    // 11. Upload speed
    val uploadSpeedBytesPerSec: Long = 0L,
    // 12. Average peer RTT
    val averagePeerRttMs: Int = 0,
    // 13. Request timeouts
    val requestTimeouts: Int = 0,
    // 14. Disk write throughput
    val diskWriteThroughputBytesPerSec: Long = 0L,
    // 15. Pending disk queue
    val pendingDiskQueueBytes: Long = 0L,
    // 16. Memory usage
    val appMemoryMb: Float = 0f,
    val deviceAvailableRamMb: Long = 0L,
    val deviceTotalRamMb: Long = 0L,
    // 17. CPU usage
    val appCpuPercent: Float = 0f,
    val cpuCores: Int = 1,
    // 18. Current torrent progress
    val progressPercent: Int = 0,
    val progressFraction: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L
)

/**
 * Aggregated real measurements recorded for a single configuration during a benchmark session.
 */
data class BenchmarkConfigResult(
    val runId: Long,
    val preset: BenchmarkConfigPreset,
    val activeEngineConfigLabel: String,
    val settingsMatchedPreset: Boolean,
    val torrentId: Long,
    val torrentName: String,
    val infoHash: String,
    val networkType: String,
    val networkChangedDuringRun: Boolean,
    val linkDownstreamCapacityKbps: Int,
    val transportAlgorithm: TorrentMixedMode,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationSeconds: Int,
    val sampleCount: Int,
    val avgDownloadSpeedBytesPerSec: Long,
    val avgRolling15sDownloadSpeedBytesPerSec: Long,
    val peakDownloadSpeedBytesPerSec: Long,
    val avgNetworkThroughputBytesPerSec: Long,
    val avgThroughputPerPeerBytesPerSec: Long,
    val avgUploadSpeedBytesPerSec: Long,
    val avgConnectedPeers: Float,
    val avgUsefulPeers: Float,
    val avgStalledPeers: Float,
    val avgPeerAllocation: Float,
    val avgPeerRttMs: Int,
    val maxRequestTimeouts: Int,
    val avgRequestTimeouts: Float,
    val avgDiskWriteBytesPerSec: Long,
    val maxPendingDiskQueueBytes: Long,
    val avgAppMemoryMb: Float,
    val avgAppCpuPercent: Float,
    val startProgressPercent: Int,
    val endProgressPercent: Int
)

/**
 * Stateful recorder that collects real 1-second diagnostic samples without modifying engine settings
 * or fabricating values.
 */
class TorrentBenchmarkRecorder {

    private var activeRunId: Long = 0L
    private var activePreset: BenchmarkConfigPreset? = null
    private var activeEngineConfigLabel: String = ""
    private var activeSettingsMatchedPreset: Boolean = true
    private var activeTorrentId: Long = 0L
    private var activeTorrentName: String = ""
    private var activeInfoHash: String = ""
    private var activeInitialNetwork: String = ""
    private var startedAtMs: Long = 0L
    private val samples = mutableListOf<LiveTorrentDiagnosticSnapshot>()

    val isRecording: Boolean
        get() = activePreset != null

    val currentSampleCount: Int
        get() = samples.size

    fun startRecording(
        preset: BenchmarkConfigPreset,
        activeEngineConfigLabel: String,
        settingsMatchedPreset: Boolean,
        torrentId: Long,
        torrentName: String,
        infoHash: String,
        networkType: String,
        startedAtMs: Long = System.currentTimeMillis()
    ) {
        samples.clear()
        this.activeRunId = startedAtMs
        this.activePreset = preset
        this.activeEngineConfigLabel = activeEngineConfigLabel
        this.activeSettingsMatchedPreset = settingsMatchedPreset
        this.activeTorrentId = torrentId
        this.activeTorrentName = torrentName
        this.activeInfoHash = infoHash
        this.activeInitialNetwork = networkType
        this.startedAtMs = startedAtMs
    }

    fun recordSample(sample: LiveTorrentDiagnosticSnapshot): Int {
        if (!isRecording) return 0
        samples.add(sample)
        return samples.size
    }

    fun cancelRecording() {
        samples.clear()
        activePreset = null
    }

    fun stopAndFinalize(endedAtMs: Long = System.currentTimeMillis()): BenchmarkConfigResult? {
        val preset = activePreset ?: return null
        val captured = samples.toList()
        samples.clear()
        activePreset = null

        if (captured.isEmpty()) return null

        val count = captured.size.toLong()
        val countFloat = captured.size.toFloat()

        val avgDown = captured.sumOf { it.instantDownloadSpeedBytesPerSec } / count
        val avgRolling15s = captured.sumOf { it.rolling15sDownloadSpeedBytesPerSec } / count
        val peakDown = captured.maxOf {
            max(it.instantDownloadSpeedBytesPerSec, it.peakDownloadSpeedBytesPerSec)
        }
        val avgNetThroughput = captured.sumOf { it.measuredNetworkThroughputBytesPerSec } / count
        val usefulSamples = captured.filter { it.avgThroughputPerPeerBytesPerSec > 0L }
        val avgPerPeer = if (usefulSamples.isNotEmpty()) {
            usefulSamples.sumOf { it.avgThroughputPerPeerBytesPerSec } / usefulSamples.size.toLong()
        } else {
            0L
        }
        val avgUp = captured.sumOf { it.uploadSpeedBytesPerSec } / count
        val avgConnected = captured.sumOf { it.connectedPeers }.toFloat() / countFloat
        val avgUseful = captured.sumOf { it.usefulActivePeers }.toFloat() / countFloat
        val avgStalled = captured.sumOf { it.stalledPeers }.toFloat() / countFloat
        val avgAlloc = captured.sumOf { it.currentPeerAllocation }.toFloat() / countFloat

        val rttSamples = captured.filter { it.averagePeerRttMs > 0 }
        val avgRtt = if (rttSamples.isNotEmpty()) {
            (rttSamples.sumOf { it.averagePeerRttMs.toLong() }.toDouble() / rttSamples.size).roundToInt()
        } else {
            0
        }

        val maxTimeouts = captured.maxOf { it.requestTimeouts }
        val avgTimeouts = captured.sumOf { it.requestTimeouts }.toFloat() / countFloat
        val avgDiskWrite = captured.sumOf { it.diskWriteThroughputBytesPerSec } / count
        val maxPendingDisk = captured.maxOf { it.pendingDiskQueueBytes }
        val avgMemMb = captured.map { it.appMemoryMb.toDouble() }.average().toFloat()
        val avgCpuPct = captured.map { it.appCpuPercent.toDouble() }.average().toFloat()
        val startProgress = captured.first().progressPercent
        val endProgress = captured.last().progressPercent
        val networkChanged = captured.any { it.networkType != activeInitialNetwork }
        val linkCap = captured.last().linkDownstreamCapacityKbps
        val transport = captured.last().transportAlgorithm
        val durationSec = max(1, ((endedAtMs - startedAtMs) / 1000L).toInt())

        return BenchmarkConfigResult(
            runId = activeRunId,
            preset = preset,
            activeEngineConfigLabel = activeEngineConfigLabel,
            settingsMatchedPreset = activeSettingsMatchedPreset,
            torrentId = activeTorrentId,
            torrentName = activeTorrentName,
            infoHash = activeInfoHash,
            networkType = activeInitialNetwork,
            networkChangedDuringRun = networkChanged,
            linkDownstreamCapacityKbps = linkCap,
            transportAlgorithm = transport,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            durationSeconds = durationSec,
            sampleCount = captured.size,
            avgDownloadSpeedBytesPerSec = avgDown,
            avgRolling15sDownloadSpeedBytesPerSec = avgRolling15s,
            peakDownloadSpeedBytesPerSec = peakDown,
            avgNetworkThroughputBytesPerSec = avgNetThroughput,
            avgThroughputPerPeerBytesPerSec = avgPerPeer,
            avgUploadSpeedBytesPerSec = avgUp,
            avgConnectedPeers = avgConnected,
            avgUsefulPeers = avgUseful,
            avgStalledPeers = avgStalled,
            avgPeerAllocation = avgAlloc,
            avgPeerRttMs = avgRtt,
            maxRequestTimeouts = maxTimeouts,
            avgRequestTimeouts = avgTimeouts,
            avgDiskWriteBytesPerSec = avgDiskWrite,
            maxPendingDiskQueueBytes = maxPendingDisk,
            avgAppMemoryMb = avgMemMb,
            avgAppCpuPercent = avgCpuPct,
            startProgressPercent = startProgress,
            endProgressPercent = endProgress
        )
    }

    companion object {
        /**
         * Identifies the fastest stable configuration purely from real recorded results.
         * Requires at least 2 recorded configurations and positive measured download throughput.
         */
        fun findFastestStableResult(results: List<BenchmarkConfigResult>): BenchmarkConfigResult? {
            if (results.size < 2) return null
            val valid = results.filter {
                it.sampleCount > 0 && (it.avgRolling15sDownloadSpeedBytesPerSec > 0L || it.avgDownloadSpeedBytesPerSec > 0L)
            }
            if (valid.isEmpty()) return null
            return valid.maxByOrNull { stabilityAdjustedScore(it) }
        }

        internal fun stabilityAdjustedScore(result: BenchmarkConfigResult): Double {
            val baseSpeed = if (result.avgRolling15sDownloadSpeedBytesPerSec > 0L) {
                result.avgRolling15sDownloadSpeedBytesPerSec.toDouble()
            } else {
                result.avgDownloadSpeedBytesPerSec.toDouble()
            }
            // Modest real stability factor: penalize severe timeouts or heavy peer stall ratios
            val timeoutFactor = when {
                result.avgRequestTimeouts >= 8f -> 0.82
                result.avgRequestTimeouts >= 4f -> 0.90
                result.avgRequestTimeouts >= 2f -> 0.96
                else -> 1.0
            }
            val stallRatio = if (result.avgConnectedPeers > 0f) {
                result.avgStalledPeers / result.avgConnectedPeers
            } else {
                0f
            }
            val stallFactor = when {
                stallRatio >= 0.70f -> 0.88
                stallRatio >= 0.50f -> 0.94
                else -> 1.0
            }
            return baseSpeed * timeoutFactor * stallFactor
        }
    }
}

/**
 * RFC-4180 compliant CSV exporter for real-device BitTorrent benchmark results.
 */
object TorrentBenchmarkCsvExporter {

    private val CSV_HEADERS = listOf(
        "timestamp_utc",
        "preset",
        "active_engine_config",
        "settings_matched_preset",
        "torrent_name",
        "info_hash",
        "network_type",
        "network_changed_during_run",
        "link_capacity_kbps",
        "transport_algorithm",
        "duration_seconds",
        "samples",
        "avg_download_bytes_per_sec",
        "avg_15s_download_bytes_per_sec",
        "peak_download_bytes_per_sec",
        "avg_network_throughput_bytes_per_sec",
        "avg_throughput_per_peer_bytes_per_sec",
        "avg_upload_bytes_per_sec",
        "avg_connected_peers",
        "avg_useful_peers",
        "avg_stalled_peers",
        "avg_peer_allocation",
        "avg_peer_rtt_ms",
        "max_request_timeouts",
        "avg_request_timeouts",
        "avg_disk_write_bytes_per_sec",
        "max_pending_disk_queue_bytes",
        "avg_app_memory_mb",
        "avg_app_cpu_percent",
        "start_progress_percent",
        "end_progress_percent"
    )

    fun toCsv(results: List<BenchmarkConfigResult>): String {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()
        sb.append(CSV_HEADERS.joinToString(",")).append("\r\n")
        for (r in results) {
            val fields = listOf(
                isoFormat.format(Date(r.startedAtMs)),
                r.preset.label,
                r.activeEngineConfigLabel,
                r.settingsMatchedPreset.toString(),
                r.torrentName,
                r.infoHash,
                r.networkType,
                r.networkChangedDuringRun.toString(),
                r.linkDownstreamCapacityKbps.toString(),
                r.transportAlgorithm.label,
                r.durationSeconds.toString(),
                r.sampleCount.toString(),
                r.avgDownloadSpeedBytesPerSec.toString(),
                r.avgRolling15sDownloadSpeedBytesPerSec.toString(),
                r.peakDownloadSpeedBytesPerSec.toString(),
                r.avgNetworkThroughputBytesPerSec.toString(),
                r.avgThroughputPerPeerBytesPerSec.toString(),
                r.avgUploadSpeedBytesPerSec.toString(),
                String.format(Locale.US, "%.2f", r.avgConnectedPeers),
                String.format(Locale.US, "%.2f", r.avgUsefulPeers),
                String.format(Locale.US, "%.2f", r.avgStalledPeers),
                String.format(Locale.US, "%.2f", r.avgPeerAllocation),
                r.avgPeerRttMs.toString(),
                r.maxRequestTimeouts.toString(),
                String.format(Locale.US, "%.2f", r.avgRequestTimeouts),
                r.avgDiskWriteBytesPerSec.toString(),
                r.maxPendingDiskQueueBytes.toString(),
                String.format(Locale.US, "%.2f", r.avgAppMemoryMb),
                String.format(Locale.US, "%.2f", r.avgAppCpuPercent),
                r.startProgressPercent.toString(),
                r.endProgressPercent.toString()
            )
            sb.append(fields.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun defaultFileName(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        return "turbo_torrent_benchmark_${fmt.format(Date(nowMs))}.csv"
    }

    internal fun escapeCsvField(raw: String): String {
        val needsQuoting = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuoting) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }
}
