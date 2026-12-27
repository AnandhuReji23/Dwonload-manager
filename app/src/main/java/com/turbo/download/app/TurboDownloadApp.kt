package com.turbo.download.app

import android.app.Application
import com.turbo.download.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TurboDownloadApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Ensure notification channels exist immediately and safely recover any crash-interrupted downloads
        container.notificationManager.createChannels()
        appScope.launch {
            runCatching {
                container.globalScheduler.recoverInterruptedDownloads()
            }
            runCatching {
                container.torrentManager.recoverInterruptedTorrents()
            }
        }
    }
}
