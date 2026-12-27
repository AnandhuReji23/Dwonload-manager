package com.turbo.download.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.turbo.download.app.TurboDownloadApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE = "com.turbo.download.action.PAUSE"
        const val ACTION_RESUME = "com.turbo.download.action.RESUME"
        const val ACTION_CANCEL = "com.turbo.download.action.CANCEL"
        const val ACTION_PAUSE_ALL = "com.turbo.download.action.PAUSE_ALL"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TurboDownloadApp ?: return
        val downloadId = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.Default).launch {
            try {
                val scheduler = app.container.globalScheduler
                when (intent.action) {
                    ACTION_PAUSE -> if (downloadId > 0L) scheduler.pauseDownload(downloadId)
                    ACTION_RESUME -> if (downloadId > 0L) scheduler.resumeDownload(downloadId)
                    ACTION_CANCEL -> if (downloadId > 0L) scheduler.cancelDownload(downloadId)
                    ACTION_PAUSE_ALL -> scheduler.pauseAll()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
