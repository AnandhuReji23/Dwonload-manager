package com.turbo.download.torrent.optimizer

import java.io.File
import java.io.FileOutputStream

enum class StorageSpeedTier(val label: String) {
    CONSTRAINED("Constrained"),
    STANDARD("Standard Flash"),
    FAST("Fast UFS/NVMe")
}

data class DeviceHardwareSnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val isMemoryLow: Boolean = false,
    val cpuCores: Int = 4,
    val storageTier: StorageSpeedTier = StorageSpeedTier.STANDARD
)

/**
 * Adaptive memory, disk-write queue, socket buffer, and worker thread profile for libtorrent4j.
 * Prevents 2 MB flash backpressure while bounding RAM usage safely across budget and flagship devices.
 */
data class TorrentResourceProfile(
    val tierLabel: String,
    val maxQueuedDiskBytes: Int,
    val sendBufferWatermarkBytes: Int,
    val sendBufferWatermarkFactor: Int,
    val recvSocketBufferBytes: Int,
    val sendSocketBufferBytes: Int,
    val aioThreads: Int,
    val hashingThreads: Int,
    val checkingMemUsageBlocks: Int,
    val maxOutRequestQueue: Int,
    val maxAllowedInRequestQueue: Int,
    val connectionSpeed: Int,
    val torrentConnectBoost: Int,
    val maxPeerListSize: Int,
    val recommendedMaxPeersPerTorrent: Int
)

object TorrentResourceProfiler {

    private const val PROBE_BYTES = 64 * 1024

    fun computeProfile(hardware: DeviceHardwareSnapshot): TorrentResourceProfile {
        val cores = hardware.cpuCores.coerceIn(2, 16)
        val availRatio = if (hardware.totalRamMb > 0L) {
            hardware.availableRamMb.toDouble() / hardware.totalRamMb.toDouble()
        } else {
            0.5
        }
        val underMemoryPressure = hardware.isLowRamDevice ||
            hardware.isMemoryLow ||
            hardware.totalRamMb in 1L..3072L ||
            (hardware.availableRamMb in 1L..512L && availRatio < 0.15)

        if (underMemoryPressure) {
            val diskQueue = when (hardware.storageTier) {
                StorageSpeedTier.CONSTRAINED -> 4 * 1024 * 1024
                StorageSpeedTier.STANDARD -> 5 * 1024 * 1024
                StorageSpeedTier.FAST -> 6 * 1024 * 1024
            }
            return TorrentResourceProfile(
                tierLabel = "Low-RAM Safe",
                maxQueuedDiskBytes = diskQueue,
                sendBufferWatermarkBytes = 768 * 1024,
                sendBufferWatermarkFactor = 100,
                recvSocketBufferBytes = 256 * 1024,
                sendSocketBufferBytes = 256 * 1024,
                aioThreads = 2,
                hashingThreads = 1,
                checkingMemUsageBlocks = 96,
                maxOutRequestQueue = 600,
                maxAllowedInRequestQueue = 600,
                connectionSpeed = 24,
                torrentConnectBoost = 16,
                maxPeerListSize = 1000,
                recommendedMaxPeersPerTorrent = 24
            )
        }

        val isHighRam = hardware.totalRamMb >= 6144L && availRatio >= 0.20
        if (isHighRam) {
            val diskQueue = when (hardware.storageTier) {
                StorageSpeedTier.CONSTRAINED -> 10 * 1024 * 1024
                StorageSpeedTier.STANDARD -> 14 * 1024 * 1024
                StorageSpeedTier.FAST -> 20 * 1024 * 1024
            }
            val aio = when (hardware.storageTier) {
                StorageSpeedTier.CONSTRAINED -> 2
                StorageSpeedTier.STANDARD -> (cores / 2).coerceIn(3, 4)
                StorageSpeedTier.FAST -> (cores / 2).coerceIn(4, 6)
            }
            val hashThreads = (cores / 4).coerceIn(2, 3)
            return TorrentResourceProfile(
                tierLabel = "High-RAM Adaptive",
                maxQueuedDiskBytes = diskQueue,
                sendBufferWatermarkBytes = 2 * 1024 * 1024,
                sendBufferWatermarkFactor = 150,
                recvSocketBufferBytes = 512 * 1024,
                sendSocketBufferBytes = 512 * 1024,
                aioThreads = aio,
                hashingThreads = hashThreads,
                checkingMemUsageBlocks = 256,
                maxOutRequestQueue = 1500,
                maxAllowedInRequestQueue = 1500,
                connectionSpeed = 40,
                torrentConnectBoost = 25,
                maxPeerListSize = 2000,
                recommendedMaxPeersPerTorrent = 36
            )
        }

        // Standard Mid-Range (3 GB - 6 GB RAM)
        val diskQueue = when (hardware.storageTier) {
            StorageSpeedTier.CONSTRAINED -> 6 * 1024 * 1024
            StorageSpeedTier.STANDARD -> 10 * 1024 * 1024
            StorageSpeedTier.FAST -> 12 * 1024 * 1024
        }
        val aio = when (hardware.storageTier) {
            StorageSpeedTier.CONSTRAINED -> 2
            StorageSpeedTier.STANDARD -> (cores / 2).coerceIn(2, 4)
            StorageSpeedTier.FAST -> (cores / 2).coerceIn(3, 4)
        }
        return TorrentResourceProfile(
            tierLabel = "Balanced Adaptive",
            maxQueuedDiskBytes = diskQueue,
            sendBufferWatermarkBytes = 1536 * 1024,
            sendBufferWatermarkFactor = 125,
            recvSocketBufferBytes = 384 * 1024,
            sendSocketBufferBytes = 384 * 1024,
            aioThreads = aio,
            hashingThreads = 2,
            checkingMemUsageBlocks = 192,
            maxOutRequestQueue = 1000,
            maxAllowedInRequestQueue = 1000,
            connectionSpeed = 32,
            torrentConnectBoost = 20,
            maxPeerListSize = 1500,
            recommendedMaxPeersPerTorrent = 36
        )
    }

    /**
     * Lightweight, bounded 64 KB sequential write+sync probe on the torrent workspace directory
     * (runs off the main thread once per session) to classify flash storage write responsiveness.
     */
    fun measureStorageTier(workspaceDir: File): StorageSpeedTier {
        return runCatching {
            if (!workspaceDir.exists()) workspaceDir.mkdirs()
            val probeFile = File(workspaceDir, ".turbo_io_probe.tmp")
            val payload = ByteArray(PROBE_BYTES) { 0x5A }
            val startNs = System.nanoTime()
            FileOutputStream(probeFile).use { fos ->
                fos.write(payload)
                fos.fd.sync()
            }
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            probeFile.delete()
            when {
                elapsedMs <= 12L -> StorageSpeedTier.FAST
                elapsedMs <= 45L -> StorageSpeedTier.STANDARD
                else -> StorageSpeedTier.CONSTRAINED
            }
        }.getOrDefault(StorageSpeedTier.STANDARD)
    }
}
