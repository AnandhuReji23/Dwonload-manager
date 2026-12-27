package com.turbo.download.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.turbo.download.service.TurboDownloadService

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // Use WorkManager rather than direct background startForegroundService (Android 12+ compliant)
                TurboDownloadService.enqueueRecoveryWork(context)
            }
        }
    }
}
