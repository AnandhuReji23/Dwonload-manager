package com.turbo.download.di

import android.content.Context
import com.turbo.download.data.database.TurboDatabase
import com.turbo.download.data.repository.DownloadRepositoryImpl
import com.turbo.download.download.engine.DownloadEngine
import com.turbo.download.download.engine.RangeDetector
import com.turbo.download.download.optimizer.ConnectionOptimizer
import com.turbo.download.download.retry.RetryManager
import com.turbo.download.download.scheduler.GlobalDownloadScheduler
import com.turbo.download.download.scheduler.SegmentScheduler
import com.turbo.download.download.segments.SegmentManager
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.repository.DownloadRepository
import com.turbo.download.media.LocalAudioConverter
import com.turbo.download.media.MediaInspector
import com.turbo.download.network.HttpClientProvider
import com.turbo.download.network.IncomingContentProcessor
import com.turbo.download.network.NetworkMonitor
import com.turbo.download.notification.DownloadNotificationManager
import com.turbo.download.service.TurboDownloadService
import com.turbo.download.settings.SettingsDataStore
import com.turbo.download.storage.DownloadLocationRepository
import com.turbo.download.storage.FileCopyManager
import com.turbo.download.storage.StorageManager
import com.turbo.download.torrent.diagnostics.DeviceSystemMetricsReader
import com.turbo.download.torrent.engine.Libtorrent4jBackend
import com.turbo.download.torrent.engine.TorrentEngineBackend
import com.turbo.download.torrent.engine.TorrentManager
import com.turbo.download.torrent.optimizer.TorrentPeerOptimizer
import com.turbo.download.torrent.repository.TorrentRepository
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val applicationContext: Context get() = appContext

    val database: TurboDatabase by lazy { TurboDatabase.create(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val okHttpClient: OkHttpClient by lazy { HttpClientProvider.createClient() }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val storageManager: StorageManager by lazy { StorageManager(appContext) }
    val notificationManager: DownloadNotificationManager by lazy { DownloadNotificationManager(appContext) }

    val downloadLocationRepository: DownloadLocationRepository by lazy {
        DownloadLocationRepository(
            context = appContext,
            settingsDataStore = settingsDataStore,
            storageManager = storageManager
        )
    }

    val incomingContentProcessor: IncomingContentProcessor by lazy {
        IncomingContentProcessor(appContext)
    }

    val repository: DownloadRepository by lazy {
        DownloadRepositoryImpl(
            downloadDao = database.downloadDao(),
            segmentDao = database.segmentDao()
        )
    }

    val fileCopyManager: FileCopyManager by lazy {
        FileCopyManager(
            context = appContext,
            storageManager = storageManager,
            repository = repository
        )
    }

    val validator: DownloadValidator by lazy { DownloadValidator() }
    val rangeDetector: RangeDetector by lazy { RangeDetector(okHttpClient, validator) }
    val segmentManager: SegmentManager by lazy { SegmentManager() }
    val connectionOptimizer: ConnectionOptimizer by lazy { ConnectionOptimizer() }
    val retryManager: RetryManager by lazy { RetryManager() }
    val segmentScheduler: SegmentScheduler by lazy { SegmentScheduler() }

    val mediaInspector: MediaInspector by lazy {
        MediaInspector(
            context = appContext,
            okHttpClient = okHttpClient,
            rangeDetector = rangeDetector
        )
    }

    val localAudioConverter: LocalAudioConverter by lazy {
        LocalAudioConverter(
            context = appContext,
            segmentScheduler = segmentScheduler,
            storageManager = storageManager,
            repository = repository
        )
    }

    val downloadEngine: DownloadEngine by lazy {
        DownloadEngine(
            repository = repository,
            okHttpClient = okHttpClient,
            storageManager = storageManager,
            networkMonitor = networkMonitor,
            segmentScheduler = segmentScheduler,
            rangeDetector = rangeDetector,
            segmentManager = segmentManager,
            connectionOptimizer = connectionOptimizer,
            validator = validator,
            retryManager = retryManager
        )
    }

    val globalScheduler: GlobalDownloadScheduler by lazy {
        GlobalDownloadScheduler(
            repository = repository,
            engine = downloadEngine,
            rangeDetector = rangeDetector,
            settingsDataStore = settingsDataStore,
            storageManager = storageManager,
            networkMonitor = networkMonitor,
            onActiveDownloadsChanged = { hasActive ->
                if (hasActive) {
                    TurboDownloadService.startService(appContext)
                } else {
                    TurboDownloadService.stopIfIdle(appContext)
                }
            }
        )
    }

    // --- Separate BitTorrent Engine Stack ---

    val torrentRepository: TorrentRepository by lazy {
        TorrentRepository(database.torrentDao())
    }

    val torrentBackend: TorrentEngineBackend by lazy {
        var cachedStorageTier: com.turbo.download.torrent.optimizer.StorageSpeedTier? = null
        Libtorrent4jBackend(
            resourceProfileProvider = {
                val memInfo = android.app.ActivityManager.MemoryInfo()
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val isLowRam = runCatching { am?.isLowRamDevice == true }.getOrDefault(false)
                runCatching { am?.getMemoryInfo(memInfo) }
                val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
                val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
                val tier = cachedStorageTier ?: com.turbo.download.torrent.optimizer.TorrentResourceProfiler
                    .measureStorageTier(storageManager.getTorrentTempDir())
                    .also { cachedStorageTier = it }
                com.turbo.download.torrent.optimizer.TorrentResourceProfiler.computeProfile(
                    com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot(
                        totalRamMb = totalRamMb,
                        availableRamMb = availRamMb,
                        isLowRamDevice = isLowRam,
                        isMemoryLow = memInfo.lowMemory,
                        cpuCores = Runtime.getRuntime().availableProcessors(),
                        storageTier = tier
                    )
                )
            }
        )
    }

    val torrentPeerOptimizer: TorrentPeerOptimizer by lazy {
        TorrentPeerOptimizer()
    }

    val deviceSystemMetricsReader: DeviceSystemMetricsReader by lazy {
        DeviceSystemMetricsReader(appContext)
    }

    val torrentManager: TorrentManager by lazy {
        TorrentManager(
            context = appContext,
            torrentRepository = torrentRepository,
            downloadRepository = repository,
            settingsDataStore = settingsDataStore,
            storageManager = storageManager,
            networkMonitor = networkMonitor,
            okHttpClient = okHttpClient,
            backend = torrentBackend,
            peerOptimizer = torrentPeerOptimizer,
            onActiveTorrentsChanged = { hasActive ->
                if (hasActive) {
                    TurboDownloadService.startService(appContext)
                } else {
                    TurboDownloadService.stopIfIdle(appContext)
                }
            }
        )
    }
}
