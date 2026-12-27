package com.turbo.download.torrent.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock

/**
 * Real on-device process memory and CPU utilization snapshot.
 * Never fabricates measurements; reports 0 when unavailable or on first CPU sample delta.
 */
data class DeviceProcessMetrics(
    val appMemoryMb: Float = 0f,
    val deviceAvailableRamMb: Long = 0L,
    val deviceTotalRamMb: Long = 0L,
    val appCpuPercent: Float = 0f,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
) {
    val deviceUsedRamPercent: Float
        get() = if (deviceTotalRamMb > 0L) {
            (((deviceTotalRamMb - deviceAvailableRamMb).toFloat() / deviceTotalRamMb.toFloat()) * 100f)
                .coerceIn(0f, 100f)
        } else {
            0f
        }
}

/**
 * Samples real Android process CPU usage (via Process.getElapsedCpuTime delta)
 * and real process memory footprint (via ActivityManager.getProcessMemoryInfo PSS + device MemoryInfo).
 */
class DeviceSystemMetricsReader(
    private val context: Context?
) {
    private val lock = Any()
    private var lastCpuTimeMs: Long? = null
    private var lastWallTimeMs: Long? = null

    fun resetCpuWindow() {
        synchronized(lock) {
            lastCpuTimeMs = null
            lastWallTimeMs = null
        }
    }

    fun readSnapshot(): DeviceProcessMetrics {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cpuPercent = readAppCpuPercent(cores)
        val (appMemMb, availRamMb, totalRamMb) = readMemoryMetrics()
        return DeviceProcessMetrics(
            appMemoryMb = appMemMb,
            deviceAvailableRamMb = availRamMb,
            deviceTotalRamMb = totalRamMb,
            appCpuPercent = cpuPercent,
            cpuCores = cores
        )
    }

    private fun readAppCpuPercent(cores: Int): Float {
        return synchronized(lock) {
            val nowCpuMs = runCatching { Process.getElapsedCpuTime() }.getOrElse { -1L }
            val nowWallMs = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
            if (nowCpuMs < 0L) return@synchronized 0f

            val prevCpu = lastCpuTimeMs
            val prevWall = lastWallTimeMs
            lastCpuTimeMs = nowCpuMs
            lastWallTimeMs = nowWallMs

            if (prevCpu == null || prevWall == null) {
                return@synchronized 0f
            }
            val wallDeltaMs = nowWallMs - prevWall
            if (wallDeltaMs <= 0L) {
                return@synchronized 0f
            }
            val cpuDeltaMs = (nowCpuMs - prevCpu).coerceAtLeast(0L)
            val normalized = (cpuDeltaMs.toFloat() / (wallDeltaMs.toFloat() * cores.toFloat())) * 100f
            normalized.coerceIn(0f, 100f)
        }
    }

    private fun readMemoryMetrics(): Triple<Float, Long, Long> {
        var appMemoryMb = 0f
        var availRamMb = 0L
        var totalRamMb = 0L

        val ctx = context?.applicationContext
        if (ctx != null) {
            runCatching {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
                    totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)

                    val pidInfos = am.getProcessMemoryInfo(intArrayOf(Process.myPid()))
                    val totalPssKb = pidInfos.firstOrNull()?.totalPss ?: 0
                    if (totalPssKb > 0) {
                        appMemoryMb = totalPssKb / 1024f
                    }
                }
            }
        }

        if (appMemoryMb <= 0f) {
            val runtime = Runtime.getRuntime()
            val jvmUsedBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
            val nativeHeapBytes = runCatching { Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L) }.getOrDefault(0L)
            appMemoryMb = (jvmUsedBytes + nativeHeapBytes).toFloat() / (1024f * 1024f)
        }

        return Triple(appMemoryMb, availRamMb, totalRamMb)
    }
}
