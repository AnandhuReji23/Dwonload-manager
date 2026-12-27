package com.turbo.download.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes == 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < units.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return when {
            unitIdx == 0 -> "${bytes} B"
            value >= 100.0 -> String.format(Locale.US, "%.0f %s", value, units[unitIdx])
            value >= 10.0 -> String.format(Locale.US, "%.1f %s", value, units[unitIdx])
            else -> String.format(Locale.US, "%.2f %s", value, units[unitIdx])
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(etaSeconds: Long?): String {
        if (etaSeconds == null || etaSeconds < 0L) return "--"
        if (etaSeconds == 0L) return "< 1s"
        val hours = etaSeconds / 3600L
        val minutes = (etaSeconds % 3600L) / 60L
        val seconds = etaSeconds % 60L
        return when {
            hours > 99L -> "> 99h"
            hours > 0L -> String.format(Locale.US, "%dh %02dm", hours, minutes)
            minutes > 0L -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    fun formatElapsed(elapsedMs: Long): String {
        val totalSeconds = (elapsedMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
            else -> String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatTimestamp(epochMs: Long): String {
        val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        return fmt.format(Date(epochMs))
    }

    fun shortFileType(filename: String, mimeType: String): String {
        val ext = filename.substringAfterLast('.', "").uppercase(Locale.US)
        if (ext.isNotBlank() && ext.length <= 5 && ext != filename.uppercase(Locale.US)) {
            return ext
        }
        return mimeType.substringAfter('/').substringBefore(';').uppercase(Locale.US).take(5).ifBlank { "FILE" }
    }
}
