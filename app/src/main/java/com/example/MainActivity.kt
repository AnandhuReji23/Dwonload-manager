package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.turbo.download.app.TurboDownloadApp
import com.turbo.download.ui.TurboAppRoot
import com.turbo.download.ui.TurboViewModel
import com.turbo.download.ui.settings.StorageSettingsViewModel

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: TurboViewModel
    private lateinit var storageSettingsViewModel: StorageSettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as TurboDownloadApp
        viewModel = ViewModelProvider(
            this,
            TurboViewModel.Factory(app.container)
        )[TurboViewModel::class.java]

        storageSettingsViewModel = ViewModelProvider(
            this,
            StorageSettingsViewModel.Factory(app.container.downloadLocationRepository)
        )[StorageSettingsViewModel::class.java]

        // Route every incoming Chrome / Edge / Firefox / Telegram / WhatsApp intent
        // through the unified IncomingContentProcessor into the mandatory Confirmation screen
        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent, referrer)
        }

        setContent {
            TurboAppRoot(
                viewModel = viewModel,
                storageSettingsViewModel = storageSettingsViewModel
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent, referrer)
    }
}
