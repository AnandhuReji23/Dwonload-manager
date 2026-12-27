package com.turbo.download.ui

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.turbo.download.di.AppContainer
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.AppThemeMode
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.DownloadedFileItem
import com.turbo.download.domain.model.RemoteFileMetadata
import com.turbo.download.media.AudioOutputFormat
import com.turbo.download.media.AudioQualityPreset
import com.turbo.download.media.InspectedMediaSource
import com.turbo.download.media.MediaCategoryTab
import com.turbo.download.media.MediaConversionTask
import com.turbo.download.media.MediaInspector
import com.turbo.download.media.QualitySelectionMode
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.media.SocialPlatformRecognizer
import com.turbo.download.media.VideoVariantOption
import com.turbo.download.network.IncomingContentResult
import com.turbo.download.network.IncomingOriginMethod
import com.turbo.download.network.NetworkState
import com.turbo.download.network.UrlValidator
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.FileCopyTask
import com.turbo.download.torrent.diagnostics.BenchmarkConfigPreset
import com.turbo.download.torrent.diagnostics.LiveTorrentDiagnosticSnapshot
import com.turbo.download.torrent.diagnostics.TorrentBenchmarkCsvExporter
import com.turbo.download.torrent.diagnostics.TorrentBenchmarkRecorder
import com.turbo.download.torrent.diagnostics.TorrentDiagnosticsUiState
import com.turbo.download.torrent.model.ParsedTorrentMetadata
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.ui.confirmation.ConfirmationPayload
import com.turbo.download.ui.confirmation.DownloadConfirmationUiState
import com.turbo.download.ui.media.MediaUiState
import com.turbo.download.ui.torrent.TorrentConfirmationUiState
import com.turbo.download.ui.torrent.TorrentFilterTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class DownloadFilterTab(val label: String) {
    ALL("All"),
    DOWNLOADING("Downloading"),
    QUEUED("Queued"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

enum class FileSortOrder(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name A-Z"),
    SIZE_DESC("Largest")
}

enum class FileViewMode(val label: String) {
    LIST("List"),
    GRID("Grid")
}

enum class FileCategoryFilter(val label: String) {
    ALL("All"),
    VIDEO("Video"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives"),
    IMAGES("Images"),
    OTHER("Other");

    companion object {
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "3gp", "flv", "wmv")
        private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr")
        private val DOC_EXTS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "epub", "md", "rtf")
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "apk", "xapk")
        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg")

        fun classify(filename: String, mimeType: String): FileCategoryFilter {
            val mime = mimeType.lowercase()
            val ext = filename.substringAfterLast('.', "").lowercase()
            return when {
                mime.startsWith("video/") || ext in VIDEO_EXTS -> VIDEO
                mime.startsWith("audio/") || ext in AUDIO_EXTS -> AUDIO
                mime.startsWith("image/") || ext in IMAGE_EXTS -> IMAGES
                mime.contains("pdf") || mime.startsWith("text/") || mime.contains("document") ||
                    mime.contains("spreadsheet") || mime.contains("presentation") || ext in DOC_EXTS -> DOCUMENTS
                mime.contains("zip") || mime.contains("compressed") || mime.contains("tar") ||
                    mime.contains("android.package-archive") || ext in ARCHIVE_EXTS -> ARCHIVES
                else -> OTHER
            }
        }
    }
}

data class AddDownloadUiState(
    val urlInput: String = "",
    val filenameInput: String = "",
    val expectedSha256Input: String = "",
    val sourceBanner: String? = null,
    val sourceAppName: String? = null,
    val isProbing: Boolean = false,
    val probedMetadata: RemoteFileMetadata? = null,
    val detectedMediaType: DownloadMediaType = DownloadMediaType.FILE,
    val videoVariants: List<VideoVariantOption> = emptyList(),
    val selectedVariantId: String? = null,
    val audioFormatHint: String? = null,
    val recognizedSocialPlatform: SocialPlatformInfo? = null,
    val urlError: String? = null,
    val probeError: String? = null,
    val isSubmitting: Boolean = false
) {
    val selectedVariant: VideoVariantOption?
        get() = videoVariants.firstOrNull { it.id == selectedVariantId } ?: videoVariants.firstOrNull()
}

data class DashboardUiState(
    val totalActiveSpeedBytesPerSec: Long = 0L,
    val activeCount: Int = 0,
    val queuedCount: Int = 0,
    val completedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val activeDownloads: List<DownloadItem> = emptyList(),
    val recentCompleted: List<DownloadItem> = emptyList(),
    val networkState: NetworkState = NetworkState(),
    val freeStorageBytes: Long = 0L
)

class TurboViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val repository = container.repository
    private val scheduler = container.globalScheduler
    private val settingsDataStore = container.settingsDataStore
    private val storageManager = container.storageManager
    private val locationRepository = container.downloadLocationRepository
    private val incomingProcessor = container.incomingContentProcessor
    private val fileCopyManager = container.fileCopyManager
    private val networkMonitor = container.networkMonitor
    private val mediaInspector = container.mediaInspector
    private val localAudioConverter = container.localAudioConverter
    private val torrentManager = container.torrentManager
    private val deviceMetricsReader = container.deviceSystemMetricsReader

    private val benchmarkRecorder = TorrentBenchmarkRecorder()
    private var diagnosticsSamplerJob: Job? = null
    private var isDiagnosticsScreenVisible: Boolean = false

    private val _diagnosticsState = MutableStateFlow(TorrentDiagnosticsUiState())
    val diagnosticsState: StateFlow<TorrentDiagnosticsUiState> = _diagnosticsState.asStateFlow()

    val allDownloads: StateFlow<List<DownloadItem>> = repository.observeAllDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTorrents: StateFlow<List<TorrentItem>> = torrentManager.observeAllTorrents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fileCopyTasks: StateFlow<List<FileCopyTask>> = fileCopyManager.copyTasks

    val conversionTasks: StateFlow<List<MediaConversionTask>> = localAudioConverter.tasks

    val settings: StateFlow<AppSettings> = settingsDataStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val networkState: StateFlow<NetworkState> = networkMonitor.networkState

    val dashboardState: StateFlow<DashboardUiState> = combine(
        allDownloads,
        networkState
    ) { downloads, net ->
        val active = downloads.filter { it.status.isRunning }
        val queued = downloads.filter { it.status == DownloadStatus.QUEUED }
        val completed = downloads.filter { it.status == DownloadStatus.COMPLETED }
        val paused = downloads.filter { it.status == DownloadStatus.PAUSED }
        val failed = downloads.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
        val activeAndQueued = downloads.filter { it.status.isActive }
        DashboardUiState(
            totalActiveSpeedBytesPerSec = active.sumOf { it.currentSpeedBytesPerSec },
            activeCount = active.size,
            queuedCount = queued.size,
            completedCount = completed.size,
            pausedCount = paused.size,
            failedCount = failed.size,
            activeDownloads = activeAndQueued,
            recentCompleted = completed.take(5),
            networkState = net,
            freeStorageBytes = storageManager.getAvailableBytes()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardUiState())

    private val _selectedFilterTab = MutableStateFlow(DownloadFilterTab.ALL)
    val selectedFilterTab: StateFlow<DownloadFilterTab> = _selectedFilterTab.asStateFlow()

    private val _isAddUrlOverlayVisible = MutableStateFlow(false)
    val isAddUrlOverlayVisible: StateFlow<Boolean> = _isAddUrlOverlayVisible.asStateFlow()

    private val _addDownloadState = MutableStateFlow(AddDownloadUiState())
    val addDownloadState: StateFlow<AddDownloadUiState> = _addDownloadState.asStateFlow()

    private val _confirmationState = MutableStateFlow(DownloadConfirmationUiState())
    val confirmationState: StateFlow<DownloadConfirmationUiState> = _confirmationState.asStateFlow()

    private val _openConfirmationEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val openConfirmationEvent: SharedFlow<Unit> = _openConfirmationEvent.asSharedFlow()

    private val _selectedTorrentFilterTab = MutableStateFlow(TorrentFilterTab.ALL)
    val selectedTorrentFilterTab: StateFlow<TorrentFilterTab> = _selectedTorrentFilterTab.asStateFlow()

    private val _isAddTorrentOverlayVisible = MutableStateFlow(false)
    val isAddTorrentOverlayVisible: StateFlow<Boolean> = _isAddTorrentOverlayVisible.asStateFlow()

    private val _torrentConfirmationState = MutableStateFlow(TorrentConfirmationUiState())
    val torrentConfirmationState: StateFlow<TorrentConfirmationUiState> = _torrentConfirmationState.asStateFlow()

    private val _openTorrentConfirmationEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val openTorrentConfirmationEvent: SharedFlow<Unit> = _openTorrentConfirmationEvent.asSharedFlow()

    private val _mediaUiState = MutableStateFlow(MediaUiState())
    val mediaUiState: StateFlow<MediaUiState> = _mediaUiState.asStateFlow()

    private val _fileSortOrder = MutableStateFlow(FileSortOrder.DATE_DESC)
    val fileSortOrder: StateFlow<FileSortOrder> = _fileSortOrder.asStateFlow()

    private val _fileCategoryFilter = MutableStateFlow(FileCategoryFilter.ALL)
    val fileCategoryFilter: StateFlow<FileCategoryFilter> = _fileCategoryFilter.asStateFlow()

    private val _fileViewMode = MutableStateFlow(FileViewMode.LIST)
    val fileViewMode: StateFlow<FileViewMode> = _fileViewMode.asStateFlow()

    private val _fileSearchQuery = MutableStateFlow("")
    val fileSearchQuery: StateFlow<String> = _fileSearchQuery.asStateFlow()

    private val _managedFiles = MutableStateFlow<List<DownloadedFileItem>>(emptyList())
    val managedFiles: StateFlow<List<DownloadedFileItem>> = combine(
        _managedFiles,
        _fileSortOrder,
        _fileCategoryFilter,
        _fileSearchQuery
    ) { files, sort, category, query ->
        val byCategory = if (category == FileCategoryFilter.ALL) {
            files
        } else {
            files.filter { FileCategoryFilter.classify(it.name, it.mimeType) == category }
        }
        val filtered = if (query.isBlank()) {
            byCategory
        } else {
            byCategory.filter { it.name.contains(query.trim(), ignoreCase = true) }
        }
        when (sort) {
            FileSortOrder.DATE_DESC -> filtered.sortedByDescending { it.lastModified }
            FileSortOrder.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
            FileSortOrder.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedVideos: StateFlow<List<DownloadedFileItem>> = _managedFiles
        .map { files ->
            files.filter {
                MediaInspector.classifyMediaType(it.name, it.mimeType) == DownloadMediaType.VIDEO
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            allDownloads.collect { list ->
                val completed = list.filter { it.status == DownloadStatus.COMPLETED }
                _managedFiles.value = storageManager.listCompletedFiles(completed)
            }
        }
    }

    fun observeDownloadDetail(downloadId: Long): StateFlow<DownloadItem?> {
        return repository.observeDownloadById(downloadId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    }

    fun observeTorrentDetail(torrentId: Long): StateFlow<TorrentItem?> {
        return torrentManager.observeTorrentById(torrentId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    }

    fun selectFilterTab(tab: DownloadFilterTab) {
        _selectedFilterTab.value = tab
    }

    fun selectTorrentFilterTab(tab: TorrentFilterTab) {
        _selectedTorrentFilterTab.value = tab
    }

    // --- Unified Incoming Content Processing (Chrome, Edge, Firefox, Telegram, WhatsApp, YouTube, Instagram) ---

    fun handleIncomingIntent(intent: Intent?, referrerUri: Uri?) {
        val result = incomingProcessor.processIntent(intent, referrerUri) ?: return
        viewModelScope.launch {
            val currentLocation = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(currentLocation)

            when (result) {
                // Reuse the unified Add URL overlay for shared remote HTTP/HTTPS URLs — NEVER auto-starts!
                is IncomingContentResult.DownloadableUrl -> {
                    val inferredType = MediaInspector.classifyMediaType(result.suggestedFilename, "")
                    _addDownloadState.value = AddDownloadUiState(
                        urlInput = result.url,
                        filenameInput = result.suggestedFilename,
                        sourceBanner = "Shared from ${result.sourceApp}",
                        sourceAppName = result.sourceApp,
                        detectedMediaType = inferredType
                    )
                    _isAddUrlOverlayVisible.value = true
                    inspectCurrentUrl()
                }

                // Reuse the unified Add URL overlay for shared YouTube / Instagram links (authorized workflow)
                is IncomingContentResult.SocialPlatformLink -> {
                    _addDownloadState.value = AddDownloadUiState(
                        urlInput = result.info.originalUrl,
                        sourceBanner = "Shared from ${result.sourceApp}",
                        sourceAppName = result.sourceApp,
                        recognizedSocialPlatform = result.info
                    )
                    _isAddUrlOverlayVisible.value = true
                }

                // BitTorrent Magnet link -> ALWAYS opens Torrent Confirmation Screen (NEVER auto-starts!)
                is IncomingContentResult.MagnetLink -> {
                    openTorrentConfirmationForMagnet(
                        magnetUri = result.magnetUri,
                        sourceApp = result.sourceApp
                    )
                }

                // Local .torrent file via Open With / Share -> ALWAYS opens Torrent Confirmation Screen
                is IncomingContentResult.TorrentFile -> {
                    openTorrentConfirmationForFileUri(
                        uri = result.uri,
                        sourceApp = result.sourceApp
                    )
                }

                // Remote .torrent URL via Browser Open With / Share -> Inspects .torrent and shows Confirmation Screen
                is IncomingContentResult.RemoteTorrentUrl -> {
                    openTorrentConfirmationForRemoteUrl(
                        url = result.url,
                        sourceApp = result.sourceApp
                    )
                }

                // Local ContentResolver files shared from Telegram / WhatsApp / File Manager stay on Confirmation screen
                is IncomingContentResult.SharedFiles -> {
                    _confirmationState.value = DownloadConfirmationUiState(
                        payload = ConfirmationPayload.SharedFiles(
                            files = result.files,
                            singleFilenameInput = result.files.firstOrNull()?.filename.orEmpty(),
                            sourceApp = result.sourceApp
                        ),
                        destination = currentLocation,
                        destinationHealth = health
                    )
                    _openConfirmationEvent.tryEmit(Unit)
                }

                is IncomingContentResult.UnsupportedContent -> {
                    _confirmationState.value = DownloadConfirmationUiState(
                        payload = ConfirmationPayload.Unsupported(
                            reason = result.reason,
                            rawSummary = result.rawSummary,
                            sourceApp = result.sourceApp
                        ),
                        destination = currentLocation,
                        destinationHealth = health
                    )
                    _openConfirmationEvent.tryEmit(Unit)
                }
            }
        }
    }

    fun onConfirmationFilenameChanged(newFilename: String) {
        _confirmationState.update { state ->
            when (val p = state.payload) {
                is ConfirmationPayload.RemoteUrl -> state.copy(payload = p.copy(filenameInput = newFilename))
                is ConfirmationPayload.SharedFiles -> state.copy(payload = p.copy(singleFilenameInput = newFilename))
                else -> state
            }
        }
    }

    fun onConfirmationVideoVariantSelected(variantId: String) {
        _confirmationState.update { state ->
            val p = state.payload as? ConfirmationPayload.RemoteUrl ?: return@update state
            state.copy(payload = p.copy(selectedVariantId = variantId))
        }
    }

    fun onConfirmationDestinationPicked(treeUri: Uri) {
        viewModelScope.launch {
            val result = locationRepository.selectCustomFolder(treeUri)
            result.fold(
                onSuccess = { config ->
                    val health = locationRepository.evaluateHealth(config)
                    _confirmationState.update { it.copy(destination = config, destinationHealth = health) }
                    _userMessages.tryEmit("Destination set to ${config.locationPath}")
                },
                onFailure = { err ->
                    _userMessages.tryEmit(err.message ?: "Unable to use selected folder.")
                }
            )
        }
    }

    fun onConfirmationUseDefaultLocation() {
        val defaultConfig = DownloadLocationConfig.default()
        val health = locationRepository.evaluateHealth(defaultConfig)
        _confirmationState.update { it.copy(destination = defaultConfig, destinationHealth = health) }
    }

    fun cancelPendingConfirmation() {
        _confirmationState.value = DownloadConfirmationUiState()
    }

    fun confirmPendingTransfer(
        onRemoteDownloadStarted: (Long) -> Unit,
        onSharedFilesCopyStarted: () -> Unit
    ) {
        val state = _confirmationState.value
        val payload = state.payload ?: return
        val destination = state.destination
        val health = locationRepository.evaluateHealth(destination)
        if (!health.isAvailable) {
            _confirmationState.update { it.copy(destinationHealth = health) }
            _userMessages.tryEmit(health.detailMessage)
            return
        }

        when (payload) {
            is ConfirmationPayload.RemoteUrl -> {
                val chosenVariant = payload.selectedVariant
                val downloadUrl = chosenVariant?.url ?: payload.url
                val urlError = UrlValidator.validateUrlError(downloadUrl)
                if (urlError != null) {
                    _userMessages.tryEmit(urlError)
                    return
                }
                val finalName = payload.filenameInput.trim().ifBlank {
                    payload.metadata?.filename ?: UrlValidator.inferFilename(downloadUrl)
                }
                viewModelScope.launch {
                    val result = scheduler.enqueueDownloadWithDuplicateCheck(
                        url = downloadUrl,
                        filename = finalName,
                        mimeType = payload.metadata?.mimeType ?: "application/octet-stream",
                        totalBytes = chosenVariant?.estimatedSizeBytes?.takeIf { it > 0L }
                            ?: payload.metadata?.contentLength ?: -1L,
                        customDestinationTreeUri = if (destination.destinationType == DestinationType.CUSTOM_SAF) {
                            destination.treeUri
                        } else {
                            null
                        },
                        sourcePlatform = payload.sourceApp,
                        mediaType = payload.mediaType,
                        selectedQuality = chosenVariant?.label,
                        resolution = chosenVariant?.takeIf { it.width != null && it.height != null }?.resolutionText,
                        videoCodec = chosenVariant?.codec,
                        audioFormat = payload.audioFormatHint
                    )
                    _confirmationState.value = DownloadConfirmationUiState()
                    if (result.wasDuplicateActive) {
                        _userMessages.tryEmit("Already downloading or queued: $finalName")
                    } else {
                        _userMessages.tryEmit("Download started: $finalName")
                    }
                    onRemoteDownloadStarted(result.downloadId)
                }
            }

            is ConfirmationPayload.SharedFiles -> {
                payload.files.forEachIndexed { idx, descriptor ->
                    val targetName = if (payload.files.size == 1 && idx == 0) {
                        payload.singleFilenameInput.trim().ifBlank { descriptor.filename }
                    } else {
                        descriptor.filename
                    }
                    fileCopyManager.enqueueCopy(
                        descriptor = descriptor,
                        desiredFilename = targetName,
                        sourceApp = payload.sourceApp,
                        destination = destination,
                        onCompleted = { finished ->
                            _userMessages.tryEmit("Saved ${finished.filename} to ${finished.destinationLabel}")
                        }
                    )
                }
                _confirmationState.value = DownloadConfirmationUiState()
                _userMessages.tryEmit(
                    if (payload.files.size > 1) "Copying ${payload.files.size} files..." else "Copying file..."
                )
                onSharedFilesCopyStarted()
            }

            is ConfirmationPayload.SocialPlatform,
            is ConfirmationPayload.Unsupported -> {
                _confirmationState.value = DownloadConfirmationUiState()
            }
        }
    }

    fun cancelFileCopy(taskId: Long) {
        fileCopyManager.cancelCopy(taskId)
    }

    fun dismissFileCopy(taskId: Long) {
        fileCopyManager.dismissTask(taskId)
    }

    // --- Media Studio Actions ---

    fun selectMediaCategory(tab: MediaCategoryTab) {
        _mediaUiState.update { it.copy(selectedCategory = tab, urlError = null) }
    }

    fun onMediaUrlInputChanged(value: String) {
        _mediaUiState.update { it.copy(urlInput = value, urlError = null) }
    }

    fun inspectMediaUrl() {
        val url = _mediaUiState.value.urlInput.trim()
        val error = UrlValidator.validateUrlError(url)
        if (error != null) {
            _mediaUiState.update { it.copy(urlError = error) }
            return
        }
        viewModelScope.launch {
            _mediaUiState.update {
                it.copy(isInspectingUrl = true, urlError = null, inspectedSource = null, selectedVariantId = null)
            }
            val result = mediaInspector.inspectRemoteMediaUrl(url)
            result.fold(
                onSuccess = { source ->
                    val defaultVariantId = when (source) {
                        is InspectedMediaSource.DirectMedia -> pickDefaultVariant(source.videoVariants)?.id
                        is InspectedMediaSource.SocialLink -> null
                    }
                    _mediaUiState.update {
                        it.copy(
                            isInspectingUrl = false,
                            inspectedSource = source,
                            selectedVariantId = defaultVariantId
                        )
                    }
                },
                onFailure = { err ->
                    _mediaUiState.update {
                        it.copy(
                            isInspectingUrl = false,
                            urlError = err.message ?: "Unable to inspect media URL."
                        )
                    }
                }
            )
        }
    }

    fun selectMediaVariant(variantId: String) {
        _mediaUiState.update { it.copy(selectedVariantId = variantId) }
    }

    fun openInspectedMediaConfirmation() {
        val media = _mediaUiState.value.inspectedSource as? InspectedMediaSource.DirectMedia ?: return
        viewModelScope.launch {
            val location = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(location)
            _confirmationState.value = DownloadConfirmationUiState(
                payload = ConfirmationPayload.RemoteUrl(
                    url = media.originalUrl,
                    filenameInput = media.title,
                    sourceApp = "Media Studio",
                    originMethod = IncomingOriginMethod.MANUAL_INPUT,
                    isProbing = false,
                    metadata = media.metadata,
                    probeError = null,
                    mediaType = media.mediaType,
                    videoVariants = media.videoVariants,
                    selectedVariantId = _mediaUiState.value.selectedVariantId ?: media.videoVariants.firstOrNull()?.id,
                    audioFormatHint = media.audioFormatHint,
                    isSourceLossless = media.isSourceLossless
                ),
                destination = location,
                destinationHealth = health
            )
            _openConfirmationEvent.tryEmit(Unit)
        }
    }

    fun inspectLocalMediaUri(uri: Uri) {
        viewModelScope.launch {
            _mediaUiState.update {
                it.copy(
                    selectedCategory = MediaCategoryTab.CONVERT,
                    isInspectingLocalFile = true,
                    localFileError = null,
                    localTrackMetadata = null
                )
            }
            val result = mediaInspector.inspectLocalMediaUri(uri)
            result.fold(
                onSuccess = { meta ->
                    val preferredFmt = runCatching {
                        AudioOutputFormat.valueOf(settings.value.preferredAudioFormat)
                    }.getOrDefault(AudioOutputFormat.ORIGINAL)

                    _mediaUiState.update {
                        it.copy(
                            isInspectingLocalFile = false,
                            localTrackMetadata = meta,
                            localFileError = if (!meta.hasAudioTrack) {
                                "This file does not contain an audio track to extract."
                            } else null,
                            selectedOutputFormat = preferredFmt,
                            outputBaseNameInput = meta.displayName.substringBeforeLast('.')
                        )
                    }
                },
                onFailure = { err ->
                    _mediaUiState.update {
                        it.copy(
                            isInspectingLocalFile = false,
                            localFileError = err.message ?: "Unable to read selected media file."
                        )
                    }
                }
            )
        }
    }

    fun selectAudioOutputFormat(format: AudioOutputFormat) {
        _mediaUiState.update { it.copy(selectedOutputFormat = format) }
    }

    fun selectAudioQualityPreset(preset: AudioQualityPreset) {
        _mediaUiState.update { it.copy(selectedQualityPreset = preset) }
    }

    fun onConvertBaseNameChanged(name: String) {
        _mediaUiState.update { it.copy(outputBaseNameInput = name) }
    }

    fun isAudioFormatSupported(format: AudioOutputFormat): Pair<Boolean, String?> {
        return localAudioConverter.isFormatSupportedOnDevice(format)
    }

    fun startLocalAudioConversion() {
        val state = _mediaUiState.value
        val track = state.localTrackMetadata ?: return
        viewModelScope.launch {
            val destination = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(destination)
            if (!health.isAvailable) {
                _userMessages.tryEmit(health.detailMessage)
                return@launch
            }
            localAudioConverter.startConversion(
                source = track,
                outputFormat = state.selectedOutputFormat,
                qualityPreset = state.selectedQualityPreset,
                desiredBaseFilename = state.outputBaseNameInput,
                destination = destination,
                onCompleted = { finished ->
                    _userMessages.tryEmit("Audio saved: ${finished.outputFilename}")
                }
            )
            _userMessages.tryEmit("Started local audio conversion (${state.selectedOutputFormat.label})")
        }
    }

    fun cancelLocalConversion(taskId: Long) {
        localAudioConverter.cancelConversion(taskId)
    }

    fun dismissLocalConversion(taskId: Long) {
        localAudioConverter.dismissTask(taskId)
    }

    // --- Unified Responsive Add URL Overlay & Manual Entry ---

    fun openAddUrlOverlay() {
        _addDownloadState.value = AddDownloadUiState()
        _isAddUrlOverlayVisible.value = true
    }

    fun dismissAddUrlOverlay() {
        _isAddUrlOverlayVisible.value = false
        _addDownloadState.update { it.copy(isSubmitting = false) }
    }

    fun resetAddDownloadForm() {
        _addDownloadState.value = AddDownloadUiState()
    }

    fun clearAddUrlInput() {
        _addDownloadState.value = AddDownloadUiState()
    }

    fun onUrlInputChanged(value: String) {
        val trimmed = value.trim()
        val social = SocialPlatformRecognizer.recognize(trimmed)
        val validUrl = UrlValidator.isValidHttpUrl(trimmed)
        val inferred = if (validUrl && social == null) UrlValidator.inferFilename(trimmed) else ""
        val validationErr = if (trimmed.isNotEmpty() && !validUrl) {
            UrlValidator.validateUrlError(trimmed)
        } else {
            null
        }
        _addDownloadState.update { state ->
            state.copy(
                urlInput = value,
                filenameInput = if (validUrl && social == null) inferred else if (trimmed.isEmpty()) "" else state.filenameInput,
                probedMetadata = null,
                videoVariants = emptyList(),
                selectedVariantId = null,
                audioFormatHint = null,
                recognizedSocialPlatform = social,
                urlError = validationErr,
                probeError = null
            )
        }
    }

    fun onFilenameInputChanged(value: String) {
        _addDownloadState.update { it.copy(filenameInput = value) }
    }

    fun onExpectedSha256Changed(value: String) {
        _addDownloadState.update { it.copy(expectedSha256Input = value) }
    }

    fun onAddUrlVariantSelected(variantId: String) {
        _addDownloadState.update { it.copy(selectedVariantId = variantId) }
    }

    fun inspectCurrentUrl() {
        val currentUrl = _addDownloadState.value.urlInput.trim()
        val validationError = UrlValidator.validateUrlError(currentUrl)
        if (validationError != null) {
            _addDownloadState.update { it.copy(urlError = validationError) }
            return
        }

        SocialPlatformRecognizer.recognize(currentUrl)?.let { socialInfo ->
            _addDownloadState.update {
                it.copy(
                    isProbing = false,
                    recognizedSocialPlatform = socialInfo,
                    probedMetadata = null,
                    probeError = null,
                    urlError = null
                )
            }
            return
        }

        viewModelScope.launch {
            _addDownloadState.update {
                it.copy(
                    isProbing = true,
                    probeError = null,
                    urlError = null,
                    recognizedSocialPlatform = null
                )
            }
            val result = mediaInspector.inspectRemoteMediaUrl(currentUrl)
            result.fold(
                onSuccess = { source ->
                    _addDownloadState.update { state ->
                        if (state.urlInput.trim() != currentUrl) return@update state
                        when (source) {
                            is InspectedMediaSource.SocialLink -> state.copy(
                                isProbing = false,
                                recognizedSocialPlatform = source.info,
                                probedMetadata = null,
                                probeError = null
                            )
                            is InspectedMediaSource.DirectMedia -> {
                                val preferredVariant = pickDefaultVariant(source.videoVariants)
                                state.copy(
                                    isProbing = false,
                                    probedMetadata = source.metadata,
                                    detectedMediaType = source.mediaType,
                                    videoVariants = source.videoVariants,
                                    selectedVariantId = preferredVariant?.id,
                                    audioFormatHint = source.audioFormatHint,
                                    filenameInput = source.title.ifBlank { state.filenameInput },
                                    probeError = null
                                )
                            }
                        }
                    }
                },
                onFailure = { error ->
                    _addDownloadState.update { state ->
                        if (state.urlInput.trim() != currentUrl) return@update state
                        state.copy(
                            isProbing = false,
                            probeError = error.message ?: "Could not inspect remote file metadata."
                        )
                    }
                }
            )
        }
    }

    fun confirmAndStartDownload(onStarted: (Long) -> Unit) {
        val state = _addDownloadState.value
        if (state.isSubmitting) return
        val rawUrl = state.urlInput.trim()
        val error = UrlValidator.validateUrlError(rawUrl)
        if (error != null) {
            _addDownloadState.update { it.copy(urlError = error) }
            return
        }

        SocialPlatformRecognizer.recognize(rawUrl)?.let { socialInfo ->
            _addDownloadState.update { it.copy(recognizedSocialPlatform = socialInfo) }
            return
        }

        viewModelScope.launch {
            _addDownloadState.update { it.copy(isSubmitting = true) }
            val location = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(location)
            if (!health.isAvailable) {
                _addDownloadState.update { it.copy(isSubmitting = false) }
                _userMessages.tryEmit(health.detailMessage)
                return@launch
            }

            val chosenVariant = state.selectedVariant
            val downloadUrl = chosenVariant?.url ?: rawUrl
            val meta = state.probedMetadata
            val finalName = state.filenameInput.trim().ifBlank {
                meta?.filename ?: UrlValidator.inferFilename(downloadUrl)
            }
            val mime = meta?.mimeType ?: "application/octet-stream"
            val mediaType = if (state.probedMetadata != null) {
                state.detectedMediaType
            } else {
                MediaInspector.classifyMediaType(finalName, mime)
            }

            val result = scheduler.enqueueDownloadWithDuplicateCheck(
                url = downloadUrl,
                filename = finalName,
                mimeType = mime,
                totalBytes = chosenVariant?.estimatedSizeBytes?.takeIf { it > 0L }
                    ?: meta?.contentLength ?: -1L,
                expectedSha256 = state.expectedSha256Input.trim().takeIf { it.isNotBlank() },
                customDestinationTreeUri = if (location.destinationType == DestinationType.CUSTOM_SAF) {
                    location.treeUri
                } else {
                    null
                },
                sourcePlatform = state.sourceAppName ?: "Direct URL",
                mediaType = mediaType,
                selectedQuality = chosenVariant?.label,
                resolution = chosenVariant?.takeIf { it.width != null && it.height != null }?.resolutionText,
                videoCodec = chosenVariant?.codec,
                audioFormat = state.audioFormatHint
            )
            _isAddUrlOverlayVisible.value = false
            _addDownloadState.value = AddDownloadUiState()
            if (result.wasDuplicateActive) {
                _userMessages.tryEmit("Already downloading or queued: $finalName")
            } else {
                _userMessages.tryEmit("Download started: $finalName")
            }
            onStarted(result.downloadId)
        }
    }

    // --- Download & Queue Actions ---

    fun pauseDownload(downloadId: Long) {
        viewModelScope.launch { scheduler.pauseDownload(downloadId) }
    }

    fun resumeDownload(downloadId: Long) {
        viewModelScope.launch { scheduler.resumeDownload(downloadId) }
    }

    fun retryDownload(downloadId: Long) {
        viewModelScope.launch { scheduler.retryDownload(downloadId) }
    }

    fun cancelDownload(downloadId: Long) {
        viewModelScope.launch { scheduler.cancelDownload(downloadId) }
    }

    fun deleteDownload(downloadId: Long, deleteFile: Boolean = false) {
        viewModelScope.launch {
            scheduler.deleteDownloadRecord(downloadId, deleteFile)
            _userMessages.tryEmit(if (deleteFile) "Download and file deleted." else "Removed from download list.")
        }
    }

    fun setDownloadPriority(downloadId: Long, priority: DownloadPriority) {
        viewModelScope.launch {
            scheduler.setDownloadPriority(downloadId, priority)
            _userMessages.tryEmit("Priority updated to ${priority.label}")
        }
    }

    fun reorderQueuedDownload(downloadId: Long, moveUp: Boolean) {
        viewModelScope.launch {
            scheduler.reorderQueuedDownload(downloadId, moveUp)
        }
    }

    fun pauseAll() {
        viewModelScope.launch {
            scheduler.pauseAll()
            _userMessages.tryEmit("All active downloads paused.")
        }
    }

    fun resumeAll() {
        viewModelScope.launch {
            scheduler.resumeAll()
            _userMessages.tryEmit("Resuming downloads...")
        }
    }

    fun cancelAllActive() {
        viewModelScope.launch {
            scheduler.cancelAllActive()
            _userMessages.tryEmit("Active downloads cancelled.")
        }
    }

    // --- Settings Actions ---

    fun setConnectionMode(mode: ConnectionMode) {
        viewModelScope.launch { settingsDataStore.setConnectionMode(mode) }
    }

    fun setManualConnectionCount(count: Int) {
        viewModelScope.launch { settingsDataStore.setManualConnectionCount(count) }
    }

    fun setMaximumActiveDownloads(max: Int) {
        viewModelScope.launch { settingsDataStore.setMaximumActiveDownloads(max) }
    }

    fun setPreferredVideoQuality(quality: String) {
        viewModelScope.launch { settingsDataStore.setPreferredVideoQuality(quality) }
    }

    fun setPreferredAudioFormat(format: String) {
        viewModelScope.launch { settingsDataStore.setPreferredAudioFormat(format) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setWifiOnly(enabled) }
    }

    fun setNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setNotificationEnabled(enabled) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsDataStore.setThemeMode(mode) }
    }

    // --- BitTorrent Settings Actions (Exclusively in Settings) ---

    fun setTorrentPeerMode(mode: TorrentPeerMode) {
        viewModelScope.launch { settingsDataStore.setTorrentPeerMode(mode) }
    }

    fun setTorrentManualPeerCount(count: Int) {
        viewModelScope.launch { settingsDataStore.setTorrentManualPeerCount(count) }
    }

    fun setTorrentMaxActive(max: Int) {
        viewModelScope.launch { settingsDataStore.setTorrentMaxActive(max) }
    }

    fun setTorrentGlobalPeerLimit(limit: Int) {
        viewModelScope.launch { settingsDataStore.setTorrentGlobalPeerLimit(limit) }
    }

    fun setTorrentDownloadSpeedLimit(bytesPerSec: Long) {
        viewModelScope.launch { settingsDataStore.setTorrentDownloadSpeedLimit(bytesPerSec) }
    }

    fun setTorrentUploadSpeedLimit(bytesPerSec: Long) {
        viewModelScope.launch { settingsDataStore.setTorrentUploadSpeedLimit(bytesPerSec) }
    }

    fun setTorrentSeedingEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setTorrentSeedingEnabled(enabled) }
    }

    fun setTorrentPauseSeedingAfterComplete(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setTorrentPauseSeedingAfterComplete(enabled) }
    }

    fun setTorrentSequentialDefault(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setTorrentSequentialDefault(enabled) }
    }

    fun setTorrentDefaultPriority(priority: DownloadPriority) {
        viewModelScope.launch { settingsDataStore.setTorrentDefaultPriority(priority) }
    }

    // --- BitTorrent Add, Confirmation & Queue Actions ---

    fun openAddTorrentOverlay() {
        _isAddTorrentOverlayVisible.value = true
    }

    fun dismissAddTorrentOverlay() {
        _isAddTorrentOverlayVisible.value = false
    }

    fun handleManualTorrentInput(input: String) {
        val trimmed = input.trim()
        _isAddTorrentOverlayVisible.value = false
        if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            openTorrentConfirmationForMagnet(trimmed, "Manual Input")
        } else {
            openTorrentConfirmationForRemoteUrl(trimmed, "Manual Input")
        }
    }

    fun openTorrentConfirmationForFileUri(uri: Uri, sourceApp: String = "Device Files") {
        viewModelScope.launch {
            val location = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(location)
            val torrentPrefs = settings.value.torrentSettings
            _torrentConfirmationState.value = TorrentConfirmationUiState(
                isLoadingMetadata = true,
                destination = location,
                destinationHealth = health,
                priority = torrentPrefs.defaultPriority,
                sequentialDownload = torrentPrefs.sequentialDownloadDefault,
                sourceApp = sourceApp
            )
            _openTorrentConfirmationEvent.tryEmit(Unit)

            val result = torrentManager.inspectTorrentContentUri(uri)
            applyParsedTorrentToConfirmation(result, location)
        }
    }

    fun openTorrentConfirmationForRemoteUrl(url: String, sourceApp: String = "Browser") {
        viewModelScope.launch {
            val location = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(location)
            val torrentPrefs = settings.value.torrentSettings
            _torrentConfirmationState.value = TorrentConfirmationUiState(
                isLoadingMetadata = true,
                destination = location,
                destinationHealth = health,
                priority = torrentPrefs.defaultPriority,
                sequentialDownload = torrentPrefs.sequentialDownloadDefault,
                sourceApp = sourceApp
            )
            _openTorrentConfirmationEvent.tryEmit(Unit)

            val result = torrentManager.inspectRemoteTorrentUrl(url)
            applyParsedTorrentToConfirmation(result, location)
        }
    }

    fun openTorrentConfirmationForMagnet(magnetUri: String, sourceApp: String = "External App") {
        viewModelScope.launch {
            val location = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(location)
            val torrentPrefs = settings.value.torrentSettings
            val quick = torrentManager.parseMagnetQuick(magnetUri)
            quick.fold(
                onSuccess = { parsed ->
                    val conflict = storageManager.hasExistingDestinationName(parsed.name, location)
                    _torrentConfirmationState.value = TorrentConfirmationUiState(
                        isLoadingMetadata = false,
                        metadata = parsed,
                        selectedFileIndices = parsed.files.map { it.index }.toSet(),
                        destination = location,
                        destinationHealth = health,
                        hasExistingConflict = conflict,
                        priority = torrentPrefs.defaultPriority,
                        sequentialDownload = torrentPrefs.sequentialDownloadDefault,
                        sourceApp = sourceApp
                    )
                },
                onFailure = { err ->
                    _torrentConfirmationState.value = TorrentConfirmationUiState(
                        isLoadingMetadata = false,
                        destination = location,
                        destinationHealth = health,
                        sourceApp = sourceApp,
                        errorMessage = err.message ?: "Invalid magnet link."
                    )
                }
            )
            _openTorrentConfirmationEvent.tryEmit(Unit)
        }
    }

    fun fetchMagnetMetadataInConfirmation() {
        val current = _torrentConfirmationState.value
        val magnet = current.metadata?.magnetUri ?: return
        if (current.isFetchingMagnet) return
        viewModelScope.launch {
            _torrentConfirmationState.update { it.copy(isFetchingMagnet = true, errorMessage = null) }
            val result = torrentManager.fetchMagnetMetadataForConfirmation(magnet)
            result.fold(
                onSuccess = { parsed ->
                    val conflict = storageManager.hasExistingDestinationName(parsed.name, current.destination)
                    _torrentConfirmationState.update { state ->
                        state.copy(
                            isFetchingMagnet = false,
                            metadata = parsed,
                            selectedFileIndices = parsed.files.map { it.index }.toSet(),
                            hasExistingConflict = conflict
                        )
                    }
                    if (parsed.files.isEmpty()) {
                        _userMessages.tryEmit("Swarm metadata not yet received. You can still add and resolve peers automatically.")
                    } else {
                        _userMessages.tryEmit("Loaded ${parsed.files.size} file(s) from swarm.")
                    }
                },
                onFailure = { err ->
                    _torrentConfirmationState.update {
                        it.copy(
                            isFetchingMagnet = false,
                            errorMessage = err.message ?: "Unable to fetch magnet metadata right now."
                        )
                    }
                }
            )
        }
    }

    fun toggleTorrentConfirmationFile(index: Int) {
        _torrentConfirmationState.update { state ->
            val updated = state.selectedFileIndices.toMutableSet().apply {
                if (index in this) remove(index) else add(index)
            }
            state.copy(selectedFileIndices = updated)
        }
    }

    fun selectAllTorrentConfirmationFiles(selectAll: Boolean) {
        _torrentConfirmationState.update { state ->
            val all = if (selectAll) {
                state.metadata?.files?.map { it.index }?.toSet().orEmpty()
            } else {
                emptySet()
            }
            state.copy(selectedFileIndices = all)
        }
    }

    fun onTorrentConfirmationDestinationPicked(treeUri: Uri) {
        viewModelScope.launch {
            val result = locationRepository.selectCustomFolder(treeUri)
            result.fold(
                onSuccess = { config ->
                    val health = locationRepository.evaluateHealth(config)
                    val conflict = _torrentConfirmationState.value.metadata?.let {
                        storageManager.hasExistingDestinationName(it.name, config)
                    } ?: false
                    _torrentConfirmationState.update {
                        it.copy(destination = config, destinationHealth = health, hasExistingConflict = conflict)
                    }
                    _userMessages.tryEmit("Torrent destination set to ${config.locationPath}")
                },
                onFailure = { err ->
                    _userMessages.tryEmit(err.message ?: "Unable to use selected folder.")
                }
            )
        }
    }

    fun onTorrentConfirmationUseDefaultLocation() {
        val defaultConfig = DownloadLocationConfig.default()
        val health = locationRepository.evaluateHealth(defaultConfig)
        val conflict = _torrentConfirmationState.value.metadata?.let {
            storageManager.hasExistingDestinationName(it.name, defaultConfig)
        } ?: false
        _torrentConfirmationState.update {
            it.copy(destination = defaultConfig, destinationHealth = health, hasExistingConflict = conflict)
        }
    }

    fun onTorrentConfirmationPriorityChanged(priority: DownloadPriority) {
        _torrentConfirmationState.update { it.copy(priority = priority) }
    }

    fun onTorrentConfirmationSequentialChanged(enabled: Boolean) {
        _torrentConfirmationState.update { it.copy(sequentialDownload = enabled) }
    }

    fun cancelTorrentConfirmation() {
        _torrentConfirmationState.value = TorrentConfirmationUiState()
    }

    fun confirmAndAddTorrent(onAdded: (Long) -> Unit) {
        val state = _torrentConfirmationState.value
        val metadata = state.metadata ?: return
        if (state.isSubmitting) return
        val health = locationRepository.evaluateHealth(state.destination)
        if (!health.isAvailable) {
            _torrentConfirmationState.update { it.copy(destinationHealth = health) }
            _userMessages.tryEmit(health.detailMessage)
            return
        }
        viewModelScope.launch {
            _torrentConfirmationState.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching {
                torrentManager.enqueueConfirmedTorrent(
                    metadata = metadata,
                    selectedFileIndices = state.selectedFileIndices,
                    destination = state.destination,
                    priority = state.priority,
                    sequentialDownload = state.sequentialDownload,
                    sourceApp = state.sourceApp
                )
            }.fold(
                onSuccess = { res ->
                    _torrentConfirmationState.value = TorrentConfirmationUiState()
                    if (res.wasDuplicate) {
                        _userMessages.tryEmit("Torrent already exists: ${metadata.name}")
                    } else {
                        _userMessages.tryEmit("Added torrent: ${metadata.name}")
                    }
                    onAdded(res.torrentId)
                },
                onFailure = { err ->
                    _torrentConfirmationState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.message ?: "Unable to add torrent."
                        )
                    }
                }
            )
        }
    }

    fun pauseTorrent(id: Long) {
        viewModelScope.launch { torrentManager.pauseTorrent(id) }
    }

    fun resumeTorrent(id: Long) {
        viewModelScope.launch { torrentManager.resumeTorrent(id) }
    }

    fun stopTorrent(id: Long) {
        viewModelScope.launch { torrentManager.stopTorrent(id) }
    }

    fun retryTorrent(id: Long) {
        viewModelScope.launch { torrentManager.retryTorrent(id) }
    }

    fun removeTorrent(id: Long, deleteFiles: Boolean) {
        viewModelScope.launch {
            torrentManager.removeTorrent(id, deleteFiles)
            _userMessages.tryEmit(
                if (deleteFiles) "Torrent and downloaded files deleted." else "Removed torrent from list."
            )
        }
    }

    fun pauseAllTorrents() {
        viewModelScope.launch {
            torrentManager.pauseAll()
            _userMessages.tryEmit("All active torrents paused.")
        }
    }

    fun resumeAllTorrents() {
        viewModelScope.launch {
            torrentManager.resumeAll()
            _userMessages.tryEmit("Resuming torrents...")
        }
    }

    fun cancelAllActiveTorrents() {
        viewModelScope.launch {
            torrentManager.cancelAllActive()
            _userMessages.tryEmit("Active torrents stopped.")
        }
    }

    fun setTorrentPriority(id: Long, priority: DownloadPriority) {
        viewModelScope.launch {
            torrentManager.setTorrentPriority(id, priority)
            _userMessages.tryEmit("Torrent priority set to ${priority.label}")
        }
    }

    fun reorderQueuedTorrent(id: Long, moveUp: Boolean) {
        viewModelScope.launch { torrentManager.reorderQueuedTorrent(id, moveUp) }
    }

    fun updateTorrentFileSelection(id: Long, selectedIndices: Set<Int>) {
        viewModelScope.launch { torrentManager.updateFileSelection(id, selectedIndices) }
    }

    fun setTorrentSequential(id: Long, enabled: Boolean) {
        viewModelScope.launch { torrentManager.setSequentialDownload(id, enabled) }
    }

    fun forceRecheckTorrent(id: Long) {
        viewModelScope.launch {
            torrentManager.forceRecheck(id)
            _userMessages.tryEmit("Verifying piece integrity (SHA-1)...")
        }
    }

    private fun applyParsedTorrentToConfirmation(
        result: Result<ParsedTorrentMetadata>,
        location: DownloadLocationConfig
    ) {
        result.fold(
            onSuccess = { parsed ->
                val conflict = storageManager.hasExistingDestinationName(parsed.name, location)
                _torrentConfirmationState.update { state ->
                    state.copy(
                        isLoadingMetadata = false,
                        metadata = parsed,
                        selectedFileIndices = parsed.files.map { it.index }.toSet(),
                        hasExistingConflict = conflict,
                        errorMessage = null
                    )
                }
            },
            onFailure = { err ->
                _torrentConfirmationState.update { state ->
                    state.copy(
                        isLoadingMetadata = false,
                        errorMessage = err.message ?: "Unable to read .torrent file."
                    )
                }
            }
        )
    }

    // --- Live Torrent Performance Diagnostics & Benchmarking (Never mutates engine settings automatically) ---

    fun prepareDiagnosticsForTorrent(torrentId: Long?) {
        val currentSettings = settings.value.torrentSettings
        val matchingPreset = BenchmarkConfigPreset.fromSettings(currentSettings)
        _diagnosticsState.update { state ->
            state.copy(
                selectedTorrentId = if (!state.isRecording && torrentId != null) torrentId else state.selectedTorrentId,
                selectedPreset = if (!state.isRecording && matchingPreset != null) matchingPreset else state.selectedPreset,
                activeTorrentSettings = currentSettings
            )
        }
    }

    fun setDiagnosticsScreenVisible(visible: Boolean) {
        isDiagnosticsScreenVisible = visible
        if (visible) {
            if (!benchmarkRecorder.isRecording) {
                deviceMetricsReader.resetCpuWindow()
            }
            ensureDiagnosticsSamplerRunning()
        } else if (!benchmarkRecorder.isRecording) {
            diagnosticsSamplerJob?.cancel()
            diagnosticsSamplerJob = null
        }
    }

    fun selectDiagnosticsTorrent(torrentId: Long) {
        if (benchmarkRecorder.isRecording) return
        _diagnosticsState.update { it.copy(selectedTorrentId = torrentId) }
        viewModelScope.launch { sampleDiagnosticsOnce() }
    }

    fun selectBenchmarkPreset(preset: BenchmarkConfigPreset) {
        if (benchmarkRecorder.isRecording) return
        // Strictly updates UI benchmark slot selection only; never changes working engine settings
        _diagnosticsState.update { it.copy(selectedPreset = preset) }
    }

    fun setBenchmarkTargetDuration(seconds: Int?) {
        if (benchmarkRecorder.isRecording) return
        _diagnosticsState.update { it.copy(targetDurationSeconds = seconds) }
    }

    fun startBenchmarkRecording() {
        if (benchmarkRecorder.isRecording) return
        val torrents = allTorrents.value
        val state = _diagnosticsState.value
        val selectedTorrent = torrents.firstOrNull { it.id == state.selectedTorrentId }
            ?: torrents.firstOrNull { it.status.isRunning }
            ?: torrents.firstOrNull()
        if (selectedTorrent == null) {
            _userMessages.tryEmit("Add and select a torrent before starting a benchmark.")
            return
        }
        val activeSettings = settings.value.torrentSettings
        val activeLabel = BenchmarkConfigPreset.describeSettings(activeSettings)
        val matchesPreset = state.selectedPreset.matchesSettings(activeSettings)
        val netState = networkMonitor.currentState()

        // Lock automatic transport algorithm changes while recording so engine settings stay constant
        torrentManager.setBenchmarkRecordingActive(true)
        benchmarkRecorder.startRecording(
            preset = state.selectedPreset,
            activeEngineConfigLabel = activeLabel,
            settingsMatchedPreset = matchesPreset,
            torrentId = selectedTorrent.id,
            torrentName = selectedTorrent.name,
            infoHash = selectedTorrent.infoHash,
            networkType = netState.networkLabel,
            startedAtMs = System.currentTimeMillis()
        )

        _diagnosticsState.update {
            it.copy(
                selectedTorrentId = selectedTorrent.id,
                activeTorrentSettings = activeSettings,
                isRecording = true,
                recordingElapsedSeconds = 0,
                recordingSampleCount = 0
            )
        }
        ensureDiagnosticsSamplerRunning()
        _userMessages.tryEmit("Recording ${state.selectedPreset.label} benchmark on ${netState.networkLabel}...")
    }

    fun stopAndSaveBenchmarkRecording() {
        if (!benchmarkRecorder.isRecording) return
        torrentManager.setBenchmarkRecordingActive(false)
        val finalized = benchmarkRecorder.stopAndFinalize(System.currentTimeMillis())
        if (finalized == null) {
            _diagnosticsState.update {
                it.copy(isRecording = false, recordingElapsedSeconds = 0, recordingSampleCount = 0)
            }
            _userMessages.tryEmit("No live samples recorded yet.")
        } else {
            _diagnosticsState.update { state ->
                val updatedResults = state.results + finalized
                val fastest = TorrentBenchmarkRecorder.findFastestStableResult(updatedResults)
                state.copy(
                    isRecording = false,
                    recordingElapsedSeconds = 0,
                    recordingSampleCount = 0,
                    sessionTorrentId = state.sessionTorrentId ?: finalized.torrentId,
                    sessionTorrentName = state.sessionTorrentName ?: finalized.torrentName,
                    sessionNetworkType = state.sessionNetworkType ?: finalized.networkType,
                    results = updatedResults,
                    fastestStableResult = fastest
                )
            }
            _userMessages.tryEmit("Saved ${finalized.preset.label} benchmark (${finalized.sampleCount} samples).")
        }
        if (!isDiagnosticsScreenVisible) {
            diagnosticsSamplerJob?.cancel()
            diagnosticsSamplerJob = null
        }
    }

    fun clearBenchmarkResults() {
        if (benchmarkRecorder.isRecording) return
        _diagnosticsState.update {
            it.copy(
                results = emptyList(),
                fastestStableResult = null,
                sessionTorrentId = null,
                sessionTorrentName = null,
                sessionNetworkType = null
            )
        }
        _userMessages.tryEmit("Benchmark session cleared.")
    }

    fun defaultBenchmarkCsvFilename(): String = TorrentBenchmarkCsvExporter.defaultFileName()

    fun exportBenchmarkCsvToUri(uri: Uri) {
        val results = _diagnosticsState.value.results
        if (results.isEmpty()) {
            _userMessages.tryEmit("No benchmark results to export.")
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val csv = TorrentBenchmarkCsvExporter.toCsv(results)
                    val out = container.applicationContext.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Unable to open destination file.")
                    out.use { stream ->
                        stream.write(csv.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
            }
            outcome.fold(
                onSuccess = { _userMessages.tryEmit("Exported ${results.size} benchmark run(s) to CSV.") },
                onFailure = { err -> _userMessages.tryEmit(err.message ?: "Unable to save benchmark CSV.") }
            )
        }
    }

    fun buildShareBenchmarkCsvIntent(): Intent? {
        val results = _diagnosticsState.value.results
        if (results.isEmpty()) {
            _userMessages.tryEmit("No benchmark results to share.")
            return null
        }
        return runCatching {
            val ctx = container.applicationContext
            val csv = TorrentBenchmarkCsvExporter.toCsv(results)
            val file = File(ctx.cacheDir, TorrentBenchmarkCsvExporter.defaultFileName())
            file.writeText(csv, Charsets.UTF_8)
            val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, "Turbo Download Manager - Torrent Benchmark CSV")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.onFailure {
            _userMessages.tryEmit("Unable to prepare benchmark CSV for sharing.")
        }.getOrNull()
    }

    private fun ensureDiagnosticsSamplerRunning() {
        if (diagnosticsSamplerJob?.isActive == true) return
        diagnosticsSamplerJob = viewModelScope.launch {
            while (isActive && (isDiagnosticsScreenVisible || benchmarkRecorder.isRecording)) {
                sampleDiagnosticsOnce()
                delay(1_000L)
            }
        }
    }

    private suspend fun sampleDiagnosticsOnce() {
        val now = System.currentTimeMillis()
        val torrents = allTorrents.value
        val currentState = _diagnosticsState.value
        val activeTorrentSettings = settings.value.torrentSettings

        val resolvedTorrent = torrents.firstOrNull { it.id == currentState.selectedTorrentId }
            ?: torrents.firstOrNull { it.status.isRunning }
            ?: torrents.firstOrNull()

        val net = withContext(Dispatchers.IO) { networkMonitor.currentState() }
        val deviceMetrics = withContext(Dispatchers.IO) { deviceMetricsReader.readSnapshot() }

        val activeAggregateThroughput = torrents
            .filter { it.status.isRunning }
            .sumOf { it.downloadSpeedBytesPerSec + it.uploadSpeedBytesPerSec }

        val activeTransport = resolvedTorrent?.activeMixedMode ?: torrentManager.getActiveMixedMode()
        val activeConfigLabel = BenchmarkConfigPreset.describeSettings(activeTorrentSettings)

        val snapshot = LiveTorrentDiagnosticSnapshot(
            timestampMs = now,
            torrentId = resolvedTorrent?.id,
            torrentName = resolvedTorrent?.name.orEmpty(),
            infoHash = resolvedTorrent?.infoHash.orEmpty(),
            torrentStatus = resolvedTorrent?.status,
            networkType = net.networkLabel,
            measuredNetworkThroughputBytesPerSec = activeAggregateThroughput,
            linkDownstreamCapacityKbps = net.downstreamBandwidthKbps,
            transportAlgorithm = activeTransport,
            connectedPeers = resolvedTorrent?.connectedPeers ?: 0,
            usefulActivePeers = resolvedTorrent?.usefulActivePeers ?: 0,
            stalledPeers = resolvedTorrent?.stalledPeers ?: 0,
            currentPeerAllocation = resolvedTorrent?.allocatedMaxPeers ?: 0,
            activeEngineConfigLabel = activeConfigLabel,
            rolling15sDownloadSpeedBytesPerSec = resolvedTorrent?.rollingDownloadSpeedBytesPerSec ?: 0L,
            instantDownloadSpeedBytesPerSec = resolvedTorrent?.downloadSpeedBytesPerSec ?: 0L,
            peakDownloadSpeedBytesPerSec = resolvedTorrent?.peakDownloadSpeedBytesPerSec ?: 0L,
            avgThroughputPerPeerBytesPerSec = resolvedTorrent?.avgUsefulPeerSpeedBytesPerSec ?: 0L,
            uploadSpeedBytesPerSec = resolvedTorrent?.uploadSpeedBytesPerSec ?: 0L,
            averagePeerRttMs = resolvedTorrent?.averagePeerRttMs ?: 0,
            requestTimeouts = resolvedTorrent?.timedOutRequests ?: 0,
            diskWriteThroughputBytesPerSec = resolvedTorrent?.diskWriteBytesPerSec ?: 0L,
            pendingDiskQueueBytes = resolvedTorrent?.pendingDiskBytes ?: 0L,
            appMemoryMb = deviceMetrics.appMemoryMb,
            deviceAvailableRamMb = deviceMetrics.deviceAvailableRamMb,
            deviceTotalRamMb = deviceMetrics.deviceTotalRamMb,
            appCpuPercent = deviceMetrics.appCpuPercent,
            cpuCores = deviceMetrics.cpuCores,
            progressPercent = resolvedTorrent?.progressPercent ?: 0,
            progressFraction = resolvedTorrent?.progress ?: 0f,
            downloadedBytes = resolvedTorrent?.downloadedBytes ?: 0L,
            totalBytes = resolvedTorrent?.effectiveTotalBytes ?: 0L
        )

        var recordedSamples = currentState.recordingSampleCount
        if (benchmarkRecorder.isRecording) {
            recordedSamples = benchmarkRecorder.recordSample(snapshot)
        }

        _diagnosticsState.update { state ->
            state.copy(
                selectedTorrentId = resolvedTorrent?.id,
                liveSnapshot = snapshot,
                activeTorrentSettings = activeTorrentSettings,
                recordingElapsedSeconds = if (benchmarkRecorder.isRecording) recordedSamples else 0,
                recordingSampleCount = if (benchmarkRecorder.isRecording) recordedSamples else 0
            )
        }

        val targetSec = _diagnosticsState.value.targetDurationSeconds
        if (benchmarkRecorder.isRecording && targetSec != null && recordedSamples >= targetSec) {
            stopAndSaveBenchmarkRecording()
        }
    }

    override fun onCleared() {
        super.onCleared()
        diagnosticsSamplerJob?.cancel()
        if (benchmarkRecorder.isRecording) {
            benchmarkRecorder.cancelRecording()
        }
        torrentManager.setBenchmarkRecordingActive(false)
    }

    // --- File Manager Actions ---

    fun setFileSortOrder(order: FileSortOrder) {
        _fileSortOrder.value = order
    }

    fun setFileCategoryFilter(category: FileCategoryFilter) {
        _fileCategoryFilter.value = category
    }

    fun setFileViewMode(mode: FileViewMode) {
        _fileViewMode.value = mode
    }

    fun setFileSearchQuery(query: String) {
        _fileSearchQuery.value = query
    }

    fun buildOpenFileIntent(uriString: String, mimeType: String): Intent? {
        return storageManager.buildOpenIntent(uriString, mimeType)
    }

    fun buildShareFileIntent(uriString: String, mimeType: String, filename: String): Intent? {
        return storageManager.buildShareIntent(uriString, mimeType, filename)
    }

    fun renameManagedFile(file: DownloadedFileItem, newName: String) {
        viewModelScope.launch {
            val result = storageManager.renameCompletedFile(file.uriString, newName)
            if (result != null) {
                val (updatedName, updatedUri) = result
                file.downloadId?.let { id ->
                    repository.updateFileReference(id, updatedName, updatedUri)
                }
                refreshManagedFiles()
                _userMessages.tryEmit("Renamed to $updatedName")
            } else {
                _userMessages.tryEmit("Could not rename file.")
            }
        }
    }

    fun deleteManagedFile(file: DownloadedFileItem) {
        viewModelScope.launch {
            val deleted = storageManager.deleteCompletedFile(file.uriString)
            if (deleted) {
                file.downloadId?.let { id ->
                    repository.deleteDownload(id)
                }
                refreshManagedFiles()
                _userMessages.tryEmit("Deleted ${file.name}")
            } else {
                _userMessages.tryEmit("Unable to delete ${file.name}")
            }
        }
    }

    fun notifyMessage(message: String) {
        _userMessages.tryEmit(message)
    }

    private fun pickDefaultVariant(variants: List<VideoVariantOption>): VideoVariantOption? {
        if (variants.isEmpty()) return null
        return when (settings.value.preferredVideoQuality) {
            "RECOMMENDED" -> MediaInspector.selectVariantForMode(variants, QualitySelectionMode.RECOMMENDED)
            "1080P" -> variants.firstOrNull { it.height in 1000..1150 } ?: variants.first()
            "720P" -> variants.firstOrNull { it.height in 700..760 } ?: variants.first()
            else -> MediaInspector.selectVariantForMode(variants, QualitySelectionMode.HIGHEST_AVAILABLE)
        }
    }

    private suspend fun refreshManagedFiles() {
        val completed = allDownloads.value.filter { it.status == DownloadStatus.COMPLETED }
        _managedFiles.value = storageManager.listCompletedFiles(completed)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TurboViewModel(container) as T
        }
    }
}
