package com.turbo.download.ui

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.media.SocialPlatformRecognizer
import com.turbo.download.ui.adaptive.AdaptiveLayoutCalculator
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.adaptive.TurboNavigationType
import com.turbo.download.ui.adaptive.rememberReducedMotion
import com.turbo.download.ui.adaptive.turboPressScale
import com.turbo.download.ui.adddownload.AddDownloadScreen
import com.turbo.download.ui.adddownload.AddUrlOverlay
import com.turbo.download.ui.confirmation.DownloadConfirmationScreen
import com.turbo.download.ui.details.DownloadDetailsScreen
import com.turbo.download.ui.downloads.DownloadsTabScreen
import com.turbo.download.ui.filemanager.FileManagerScreen
import com.turbo.download.ui.media.MediaScreen
import com.turbo.download.ui.settings.SettingsScreen
import com.turbo.download.ui.settings.StorageSettingsViewModel
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.TurboDownloadTheme
import com.turbo.download.ui.torrent.AddTorrentOverlay
import com.turbo.download.ui.torrent.TorrentConfirmationScreen
import com.turbo.download.ui.torrent.TorrentDetailsScreen
import com.turbo.download.ui.torrent.TorrentDiagnosticsScreen
import com.turbo.download.ui.torrent.TorrentsTabScreen

object TurboRoutes {
    const val DOWNLOADS = "downloads"
    const val MEDIA = "media"
    const val TORRENTS = "torrents"
    const val FILES = "files"
    const val SETTINGS = "settings"
    const val ADD_DOWNLOAD = "add_download"
    const val CONFIRMATION = "download_confirmation"
    const val DETAILS = "details/{downloadId}"
    const val TORRENT_CONFIRMATION = "torrent_confirmation"
    const val TORRENT_DETAILS = "torrent_details/{torrentId}"
    const val TORRENT_DIAGNOSTICS = "torrent_diagnostics"

    fun details(downloadId: Long): String = "details/$downloadId"
    fun torrentDetails(torrentId: Long): String = "torrent_details/$torrentId"
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(TurboRoutes.DOWNLOADS, "Downloads", Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload),
    TopLevelDestination(TurboRoutes.MEDIA, "Media", Icons.Filled.PermMedia, Icons.Outlined.PermMedia),
    TopLevelDestination(TurboRoutes.TORRENTS, "Torrents", Icons.Filled.Hub, Icons.Outlined.Hub),
    TopLevelDestination(TurboRoutes.FILES, "Files", Icons.Filled.Folder, Icons.Outlined.Folder),
    TopLevelDestination(TurboRoutes.SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
fun TurboAppRoot(
    viewModel: TurboViewModel,
    storageSettingsViewModel: StorageSettingsViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val reducedMotion = rememberReducedMotion()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storageUiState by storageSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val allTorrents by viewModel.allTorrents.collectAsStateWithLifecycle()
    val diagnosticsState by viewModel.diagnosticsState.collectAsStateWithLifecycle()
    val selectedTorrentTab by viewModel.selectedTorrentFilterTab.collectAsStateWithLifecycle()
    val isAddTorrentOverlayVisible by viewModel.isAddTorrentOverlayVisible.collectAsStateWithLifecycle()
    val torrentConfirmationState by viewModel.torrentConfirmationState.collectAsStateWithLifecycle()
    val fileCopyTasks by viewModel.fileCopyTasks.collectAsStateWithLifecycle()
    val conversionTasks by viewModel.conversionTasks.collectAsStateWithLifecycle()
    val selectedFilterTab by viewModel.selectedFilterTab.collectAsStateWithLifecycle()
    val isAddUrlOverlayVisible by viewModel.isAddUrlOverlayVisible.collectAsStateWithLifecycle()
    val addDownloadState by viewModel.addDownloadState.collectAsStateWithLifecycle()
    val confirmationState by viewModel.confirmationState.collectAsStateWithLifecycle()
    val mediaUiState by viewModel.mediaUiState.collectAsStateWithLifecycle()
    val managedFiles by viewModel.managedFiles.collectAsStateWithLifecycle()
    val downloadedVideos by viewModel.downloadedVideos.collectAsStateWithLifecycle()
    val fileSortOrder by viewModel.fileSortOrder.collectAsStateWithLifecycle()
    val fileCategoryFilter by viewModel.fileCategoryFilter.collectAsStateWithLifecycle()
    val fileViewMode by viewModel.fileViewMode.collectAsStateWithLifecycle()
    val fileSearchQuery by viewModel.fileSearchQuery.collectAsStateWithLifecycle()

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (!granted) {
            viewModel.notifyMessage("Notifications disabled. You can re-enable them in Settings.")
        }
    }

    // SAF folder picker for Settings & Add URL overlay
    val settingsFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            storageSettingsViewModel.onCustomFolderSelected(treeUri) { msg ->
                viewModel.notifyMessage(msg)
            }
        }
    }

    // SAF folder picker for Download Confirmation screen
    val confirmationFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onConfirmationDestinationPicked(treeUri)
        }
    }

    // SAF folder picker for Torrent Confirmation screen
    val torrentConfirmationFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onTorrentConfirmationDestinationPicked(treeUri)
        }
    }

    // SAF .torrent file picker (OpenDocument)
    val torrentFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openTorrentConfirmationForFileUri(uri, "Device Files")
        }
    }

    // Zero-permission SAF CSV export for BitTorrent benchmark results
    val benchmarkCsvSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBenchmarkCsvToUri(uri)
        }
    }

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Zero-permission SAF OpenDocument picker for authorized local video/audio import & conversion
    val localMediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.dismissAddUrlOverlay()
            viewModel.cancelPendingConfirmation()
            viewModel.inspectLocalMediaUri(uri)
            navigateToTopLevel(TurboRoutes.MEDIA)
        }
    }

    val launchLocalMediaPicker = {
        localMediaPickerLauncher.launch(arrayOf("video/*", "audio/*"))
    }

    val requestNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Navigate automatically to DownloadConfirmationScreen for shared local files or Media Studio reviews
    LaunchedEffect(Unit) {
        viewModel.openConfirmationEvent.collect {
            navController.navigate(TurboRoutes.CONFIRMATION) {
                launchSingleTop = true
            }
        }
    }

    // Navigate automatically to TorrentConfirmationScreen for Open With / Share .torrent or magnet links
    LaunchedEffect(Unit) {
        viewModel.openTorrentConfirmationEvent.collect {
            navController.navigate(TurboRoutes.TORRENT_CONFIRMATION) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(confirmationState.payload) {
        if (confirmationState.payload != null &&
            navController.currentDestination?.route != TurboRoutes.CONFIRMATION
        ) {
            navController.navigate(TurboRoutes.CONFIRMATION) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.userMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showTopLevelChrome = currentRoute in TOP_LEVEL_DESTINATIONS.map { it.route }

    LaunchedEffect(currentRoute, isAddUrlOverlayVisible) {
        if (currentRoute == TurboRoutes.SETTINGS || isAddUrlOverlayVisible) {
            storageSettingsViewModel.refreshStorageHealth()
        }
    }

    val openFileSafely: (String, String) -> Unit = { uriString, mimeType ->
        val intent = viewModel.buildOpenFileIntent(uriString, mimeType)
        if (intent != null) {
            runCatching { context.startActivity(intent) }
                .onFailure { viewModel.notifyMessage("No compatible app found to open this file.") }
        } else {
            viewModel.notifyMessage("File is no longer available on device.")
        }
    }

    val shareFileSafely: (String, String, String) -> Unit = { uriString, mimeType, filename ->
        val intent = viewModel.buildShareFileIntent(uriString, mimeType, filename)
        if (intent != null) {
            runCatching { context.startActivity(intent) }
                .onFailure { viewModel.notifyMessage("Unable to open share sheet for this file.") }
        } else {
            viewModel.notifyMessage("File is no longer available to share.")
        }
    }

    val openInOriginalAppSafely: (SocialPlatformInfo) -> Unit = { info ->
        val intent = SocialPlatformRecognizer.buildOpenInOriginalAppIntent(context, info)
        runCatching { context.startActivity(intent) }
            .onFailure { viewModel.notifyMessage("Unable to open ${info.platform.displayName} or browser.") }
    }

    val openUrlInBrowserSafely: (String) -> Unit = { url ->
        val intent = SocialPlatformRecognizer.buildOpenInBrowserIntent(url)
        runCatching { context.startActivity(intent) }
            .onFailure { viewModel.notifyMessage("No browser found to open this link.") }
    }

    TurboDownloadTheme(themeMode = settings.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val adaptive = remember(maxWidth, maxHeight) {
                AdaptiveLayoutCalculator.calculate(
                    widthDp = maxWidth.value.toInt(),
                    heightDp = maxHeight.value.toInt()
                )
            }

            CompositionLocalProvider(LocalTurboAdaptiveSpec provides adaptive) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Adaptive Side Navigation for Foldables & Tablets
                    if (showTopLevelChrome) {
                        when (adaptive.navigationType) {
                            TurboNavigationType.NAVIGATION_RAIL -> {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.testTag("adaptive_navigation_rail")
                                ) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { navigateToTopLevel(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            },
                                            label = { Text(dest.label) },
                                            modifier = Modifier.testTag("nav_${dest.route}")
                                        )
                                    }
                                }
                                VerticalDivider(color = LocalTurboColors.current.cardBorder)
                            }

                            TurboNavigationType.PERMANENT_SIDEBAR -> {
                                TurboPermanentSidebar(
                                    currentRoute = currentRoute,
                                    onNavigate = navigateToTopLevel
                                )
                                VerticalDivider(color = LocalTurboColors.current.cardBorder)
                            }

                            TurboNavigationType.BOTTOM_BAR -> Unit
                        }
                    }

                    Scaffold(
                        modifier = Modifier.weight(1f),
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        floatingActionButton = {
                            // SINGLE primary CTA on compact phones ONLY (zero duplicate buttons!)
                            if (currentRoute == TurboRoutes.DOWNLOADS && adaptive.showFloatingAddUrlFab) {
                                val fabInteraction = remember { MutableInteractionSource() }
                                ExtendedFloatingActionButton(
                                    onClick = viewModel::openAddUrlOverlay,
                                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                    text = {
                                        Text(
                                            text = "Add URL",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    },
                                    interactionSource = fabInteraction,
                                    shape = RoundedCornerShape(18.dp),
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .turboPressScale(fabInteraction)
                                        .testTag("fab_add_download")
                                )
                            } else if (currentRoute == TurboRoutes.TORRENTS && adaptive.showFloatingAddUrlFab) {
                                val fabInteraction = remember { MutableInteractionSource() }
                                ExtendedFloatingActionButton(
                                    onClick = viewModel::openAddTorrentOverlay,
                                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                    text = {
                                        Text(
                                            text = "Add Torrent",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    },
                                    interactionSource = fabInteraction,
                                    shape = RoundedCornerShape(18.dp),
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .turboPressScale(fabInteraction)
                                        .testTag("fab_add_torrent")
                                )
                            }
                        },
                        bottomBar = {
                            if (adaptive.navigationType == TurboNavigationType.BOTTOM_BAR && showTopLevelChrome) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.testTag("adaptive_bottom_nav")
                                ) {
                                    TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateToTopLevel(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            },
                                            label = { Text(dest.label) },
                                            modifier = Modifier.testTag("nav_${dest.route}")
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        NavHost(
                            navController = navController,
                            startDestination = TurboRoutes.DOWNLOADS,
                            enterTransition = {
                                if (reducedMotion) EnterTransition.None else fadeIn(tween(170))
                            },
                            exitTransition = {
                                if (reducedMotion) ExitTransition.None else fadeOut(tween(140))
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            composable(TurboRoutes.DOWNLOADS) {
                                DownloadsTabScreen(
                                    dashboardState = dashboardState,
                                    allDownloads = allDownloads,
                                    fileCopyTasks = fileCopyTasks,
                                    conversionTasks = conversionTasks,
                                    selectedTab = selectedFilterTab,
                                    onSelectTab = viewModel::selectFilterTab,
                                    onAddDownloadClick = viewModel::openAddUrlOverlay,
                                    onDownloadClick = { id -> navController.navigate(TurboRoutes.details(id)) },
                                    onPause = viewModel::pauseDownload,
                                    onResume = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeDownload(id)
                                    },
                                    onRetry = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.retryDownload(id)
                                    },
                                    onCancel = viewModel::cancelDownload,
                                    onDeleteRecord = { id -> viewModel.deleteDownload(id, deleteFile = false) },
                                    onOpenFile = { item ->
                                        item.destinationUri?.let { openFileSafely(it, item.mimeType) }
                                    },
                                    onShareFile = { item ->
                                        item.destinationUri?.let { shareFileSafely(it, item.mimeType, item.filename) }
                                    },
                                    onCopyUrlFeedback = {
                                        viewModel.notifyMessage("Download URL copied to clipboard.")
                                    },
                                    onSetPriority = viewModel::setDownloadPriority,
                                    onReorderQueued = viewModel::reorderQueuedDownload,
                                    onPauseAll = viewModel::pauseAll,
                                    onResumeAll = {
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeAll()
                                    },
                                    onCancelAll = viewModel::cancelAllActive,
                                    onCancelFileCopy = viewModel::cancelFileCopy,
                                    onDismissFileCopy = viewModel::dismissFileCopy,
                                    onOpenCopiedFile = { task ->
                                        task.destinationUri?.let { openFileSafely(it, task.mimeType) }
                                    },
                                    onCancelConversion = viewModel::cancelLocalConversion,
                                    onDismissConversion = viewModel::dismissLocalConversion,
                                    onOpenConvertedFile = { task ->
                                        task.destinationUri?.let { openFileSafely(it, task.mimeType) }
                                    },
                                    onShareConvertedFile = { task ->
                                        task.destinationUri?.let { shareFileSafely(it, task.mimeType, task.outputFilename) }
                                    }
                                )
                            }

                            composable(TurboRoutes.MEDIA) {
                                MediaScreen(
                                    state = mediaUiState,
                                    conversionTasks = conversionTasks,
                                    downloadedVideos = downloadedVideos,
                                    destinationLabel = storageUiState.locationConfig.locationPath,
                                    formatSupportLookup = viewModel::isAudioFormatSupported,
                                    onSelectCategory = viewModel::selectMediaCategory,
                                    onUrlInputChange = viewModel::onMediaUrlInputChanged,
                                    onInspectUrl = viewModel::inspectMediaUrl,
                                    onSelectVariant = viewModel::selectMediaVariant,
                                    onProceedToDownloadConfirmation = viewModel::openInspectedMediaConfirmation,
                                    onOpenInOriginalApp = openInOriginalAppSafely,
                                    onOpenInBrowser = openUrlInBrowserSafely,
                                    onPickLocalVideoOrAudio = launchLocalMediaPicker,
                                    onSelectDownloadedVideoForConvert = { item ->
                                        runCatching { Uri.parse(item.uriString) }.getOrNull()?.let { uri ->
                                            viewModel.inspectLocalMediaUri(uri)
                                        }
                                    },
                                    onSelectOutputFormat = viewModel::selectAudioOutputFormat,
                                    onSelectQualityPreset = viewModel::selectAudioQualityPreset,
                                    onOutputBaseNameChange = viewModel::onConvertBaseNameChanged,
                                    onStartConversion = viewModel::startLocalAudioConversion,
                                    onCancelConversion = viewModel::cancelLocalConversion,
                                    onDismissConversion = viewModel::dismissLocalConversion,
                                    onOpenConvertedFile = { task ->
                                        task.destinationUri?.let { openFileSafely(it, task.mimeType) }
                                    },
                                    onShareConvertedFile = { task ->
                                        task.destinationUri?.let { shareFileSafely(it, task.mimeType, task.outputFilename) }
                                    }
                                )
                            }

                            composable(TurboRoutes.TORRENTS) {
                                TorrentsTabScreen(
                                    allTorrents = allTorrents,
                                    selectedTab = selectedTorrentTab,
                                    onSelectTab = viewModel::selectTorrentFilterTab,
                                    onAddTorrentClick = viewModel::openAddTorrentOverlay,
                                    onTorrentClick = { id -> navController.navigate(TurboRoutes.torrentDetails(id)) },
                                    onPause = viewModel::pauseTorrent,
                                    onResume = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeTorrent(id)
                                    },
                                    onStop = viewModel::stopTorrent,
                                    onRetry = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.retryTorrent(id)
                                    },
                                    onRemove = viewModel::removeTorrent,
                                    onSetPriority = viewModel::setTorrentPriority,
                                    onReorderQueued = viewModel::reorderQueuedTorrent,
                                    onPauseAll = viewModel::pauseAllTorrents,
                                    onResumeAll = {
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeAllTorrents()
                                    },
                                    onCancelAll = viewModel::cancelAllActiveTorrents,
                                    onOpenDiagnostics = {
                                        viewModel.prepareDiagnosticsForTorrent(null)
                                        navController.navigate(TurboRoutes.TORRENT_DIAGNOSTICS)
                                    }
                                )
                            }

                            composable(TurboRoutes.FILES) {
                                FileManagerScreen(
                                    files = managedFiles,
                                    sortOrder = fileSortOrder,
                                    categoryFilter = fileCategoryFilter,
                                    viewMode = fileViewMode,
                                    searchQuery = fileSearchQuery,
                                    downloadLocationLabel = storageUiState.locationConfig.locationPath,
                                    onSortChange = viewModel::setFileSortOrder,
                                    onCategoryFilterChange = viewModel::setFileCategoryFilter,
                                    onViewModeChange = viewModel::setFileViewMode,
                                    onSearchChange = viewModel::setFileSearchQuery,
                                    onOpenFile = { file -> openFileSafely(file.uriString, file.mimeType) },
                                    onShareFile = { file -> shareFileSafely(file.uriString, file.mimeType, file.name) },
                                    onRenameFile = viewModel::renameManagedFile,
                                    onDeleteFile = viewModel::deleteManagedFile,
                                    onOpenDownloadLocation = {
                                        val openDownloads = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(openDownloads) }
                                            .onFailure {
                                                viewModel.notifyMessage(
                                                    "Downloads saved in ${storageUiState.locationConfig.locationPath}"
                                                )
                                            }
                                    }
                                )
                            }

                            composable(TurboRoutes.SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    storageUiState = storageUiState,
                                    hasNotificationPermission = hasNotificationPermission,
                                    onSetConnectionMode = viewModel::setConnectionMode,
                                    onSetManualConnectionCount = viewModel::setManualConnectionCount,
                                    onSetMaxActiveDownloads = viewModel::setMaximumActiveDownloads,
                                    onSetPreferredVideoQuality = viewModel::setPreferredVideoQuality,
                                    onSetPreferredAudioFormat = viewModel::setPreferredAudioFormat,
                                    onSetWifiOnly = viewModel::setWifiOnly,
                                    onSetNotificationsEnabled = viewModel::setNotificationEnabled,
                                    onRequestNotificationPermission = requestNotificationsIfNeeded,
                                    onPickDownloadFolder = { settingsFolderLauncher.launch(null) },
                                    onResetDownloadFolder = {
                                        storageSettingsViewModel.restoreDefaultLocation { msg ->
                                            viewModel.notifyMessage(msg)
                                        }
                                    },
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onSetTorrentPeerMode = viewModel::setTorrentPeerMode,
                                    onSetTorrentManualPeerCount = viewModel::setTorrentManualPeerCount,
                                    onSetTorrentMaxActive = viewModel::setTorrentMaxActive,
                                    onSetTorrentGlobalPeerLimit = viewModel::setTorrentGlobalPeerLimit,
                                    onSetTorrentDownloadSpeedLimit = viewModel::setTorrentDownloadSpeedLimit,
                                    onSetTorrentUploadSpeedLimit = viewModel::setTorrentUploadSpeedLimit,
                                    onSetTorrentSeedingEnabled = viewModel::setTorrentSeedingEnabled,
                                    onSetTorrentPauseSeedingAfterComplete = viewModel::setTorrentPauseSeedingAfterComplete,
                                    onSetTorrentSequentialDefault = viewModel::setTorrentSequentialDefault,
                                    onSetTorrentDefaultPriority = viewModel::setTorrentDefaultPriority
                                )
                            }

                            composable(TurboRoutes.CONFIRMATION) {
                                DownloadConfirmationScreen(
                                    state = confirmationState,
                                    onFilenameChange = viewModel::onConfirmationFilenameChanged,
                                    onSelectVideoVariant = viewModel::onConfirmationVideoVariantSelected,
                                    onChangeLocation = { confirmationFolderLauncher.launch(null) },
                                    onUseDefaultLocation = viewModel::onConfirmationUseDefaultLocation,
                                    onOpenInOriginalApp = openInOriginalAppSafely,
                                    onOpenUrlInBrowser = openUrlInBrowserSafely,
                                    onImportAuthorizedLocalMedia = launchLocalMediaPicker,
                                    onConfirm = {
                                        requestNotificationsIfNeeded()
                                        viewModel.confirmPendingTransfer(
                                            onRemoteDownloadStarted = { downloadId ->
                                                navController.popBackStack()
                                                navController.navigate(TurboRoutes.details(downloadId))
                                            },
                                            onSharedFilesCopyStarted = {
                                                navController.popBackStack()
                                                navigateToTopLevel(TurboRoutes.DOWNLOADS)
                                            }
                                        )
                                    },
                                    onCancel = {
                                        viewModel.cancelPendingConfirmation()
                                        navController.popBackStack()
                                    }
                                )
                            }

                            composable(TurboRoutes.ADD_DOWNLOAD) {
                                AddDownloadScreen(
                                    state = addDownloadState,
                                    settings = settings,
                                    onBack = { navController.popBackStack() },
                                    onUrlChange = viewModel::onUrlInputChanged,
                                    onFilenameChange = viewModel::onFilenameInputChanged,
                                    onExpectedSha256Change = viewModel::onExpectedSha256Changed,
                                    onInspectUrl = viewModel::inspectCurrentUrl,
                                    onPickDestinationFolder = { settingsFolderLauncher.launch(null) },
                                    onConfirmStart = {
                                        requestNotificationsIfNeeded()
                                        viewModel.confirmAndStartDownload { downloadId ->
                                            navController.popBackStack()
                                            navController.navigate(TurboRoutes.details(downloadId))
                                        }
                                    }
                                )
                            }

                            composable(
                                route = TurboRoutes.DETAILS,
                                arguments = listOf(navArgument("downloadId") { type = NavType.LongType })
                            ) { backStackEntry ->
                                val downloadId = backStackEntry.arguments?.getLong("downloadId") ?: -1L
                                val detailFlow = remember(downloadId) {
                                    viewModel.observeDownloadDetail(downloadId)
                                }
                                val item by detailFlow.collectAsStateWithLifecycle()
                                DownloadDetailsScreen(
                                    item = item,
                                    onBack = { navController.popBackStack() },
                                    onPause = viewModel::pauseDownload,
                                    onResume = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeDownload(id)
                                    },
                                    onRetry = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.retryDownload(id)
                                    },
                                    onCancel = viewModel::cancelDownload,
                                    onDelete = { id ->
                                        viewModel.deleteDownload(id, deleteFile = false)
                                        navController.popBackStack()
                                    },
                                    onOpenFile = { dl ->
                                        dl.destinationUri?.let { openFileSafely(it, dl.mimeType) }
                                    },
                                    onShareFile = { dl ->
                                        dl.destinationUri?.let { shareFileSafely(it, dl.mimeType, dl.filename) }
                                    },
                                    onCopyUrlFeedback = { viewModel.notifyMessage("Download URL copied to clipboard.") }
                                )
                            }

                            composable(TurboRoutes.TORRENT_CONFIRMATION) {
                                TorrentConfirmationScreen(
                                    state = torrentConfirmationState,
                                    onToggleFileSelection = viewModel::toggleTorrentConfirmationFile,
                                    onSelectAllFiles = viewModel::selectAllTorrentConfirmationFiles,
                                    onFetchMagnetMetadata = viewModel::fetchMagnetMetadataInConfirmation,
                                    onChangeLocation = { torrentConfirmationFolderLauncher.launch(null) },
                                    onUseDefaultLocation = viewModel::onTorrentConfirmationUseDefaultLocation,
                                    onPriorityChange = viewModel::onTorrentConfirmationPriorityChanged,
                                    onSequentialChange = viewModel::onTorrentConfirmationSequentialChanged,
                                    onConfirmAdd = {
                                        requestNotificationsIfNeeded()
                                        viewModel.confirmAndAddTorrent { torrentId ->
                                            navController.popBackStack()
                                            navigateToTopLevel(TurboRoutes.TORRENTS)
                                            navController.navigate(TurboRoutes.torrentDetails(torrentId))
                                        }
                                    },
                                    onCancel = {
                                        viewModel.cancelTorrentConfirmation()
                                        navController.popBackStack()
                                    }
                                )
                            }

                            composable(
                                route = TurboRoutes.TORRENT_DETAILS,
                                arguments = listOf(navArgument("torrentId") { type = NavType.LongType })
                            ) { backStackEntry ->
                                val torrentId = backStackEntry.arguments?.getLong("torrentId") ?: -1L
                                val detailFlow = remember(torrentId) {
                                    viewModel.observeTorrentDetail(torrentId)
                                }
                                val torrentItem by detailFlow.collectAsStateWithLifecycle()
                                TorrentDetailsScreen(
                                    item = torrentItem,
                                    onBack = { navController.popBackStack() },
                                    onPause = viewModel::pauseTorrent,
                                    onResume = { id ->
                                        requestNotificationsIfNeeded()
                                        viewModel.resumeTorrent(id)
                                    },
                                    onStop = viewModel::stopTorrent,
                                    onForceRecheck = viewModel::forceRecheckTorrent,
                                    onRemove = viewModel::removeTorrent,
                                    onSetPriority = viewModel::setTorrentPriority,
                                    onSetSequential = viewModel::setTorrentSequential,
                                    onUpdateFileSelection = viewModel::updateTorrentFileSelection,
                                    onCopyHashFeedback = { viewModel.notifyMessage("Info hash copied to clipboard.") },
                                    onOpenDiagnostics = { selectedId ->
                                        viewModel.prepareDiagnosticsForTorrent(selectedId)
                                        navController.navigate(TurboRoutes.TORRENT_DIAGNOSTICS)
                                    }
                                )
                            }

                            composable(TurboRoutes.TORRENT_DIAGNOSTICS) {
                                TorrentDiagnosticsScreen(
                                    uiState = diagnosticsState,
                                    torrents = allTorrents,
                                    onScreenVisibilityChanged = viewModel::setDiagnosticsScreenVisible,
                                    onBack = { navController.popBackStack() },
                                    onSelectTorrent = viewModel::selectDiagnosticsTorrent,
                                    onSelectPreset = viewModel::selectBenchmarkPreset,
                                    onSelectTargetDuration = viewModel::setBenchmarkTargetDuration,
                                    onStartRecording = viewModel::startBenchmarkRecording,
                                    onStopAndSaveRecording = viewModel::stopAndSaveBenchmarkRecording,
                                    onClearResults = viewModel::clearBenchmarkResults,
                                    onOpenSettings = { navigateToTopLevel(TurboRoutes.SETTINGS) },
                                    onSaveCsvClick = {
                                        benchmarkCsvSaveLauncher.launch(viewModel.defaultBenchmarkCsvFilename())
                                    },
                                    onShareCsvClick = {
                                        val shareIntent = viewModel.buildShareBenchmarkCsvIntent()
                                        if (shareIntent != null) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(shareIntent, "Share Benchmark CSV")
                                                )
                                            }.onFailure {
                                                viewModel.notifyMessage("No app available to share CSV.")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Unified Responsive Add URL Overlay (ModalBottomSheet on phones, Centered Dialog on tablets/foldables)
                AddUrlOverlay(
                    visible = isAddUrlOverlayVisible,
                    state = addDownloadState,
                    destination = storageUiState.locationConfig,
                    destinationHealth = storageUiState.storageHealth,
                    onDismiss = viewModel::dismissAddUrlOverlay,
                    onUrlChange = viewModel::onUrlInputChanged,
                    onClearUrl = viewModel::clearAddUrlInput,
                    onFilenameChange = viewModel::onFilenameInputChanged,
                    onFetchInfo = viewModel::inspectCurrentUrl,
                    onSelectVideoVariant = viewModel::onAddUrlVariantSelected,
                    onChangeLocation = { settingsFolderLauncher.launch(null) },
                    onUseDefaultLocation = {
                        storageSettingsViewModel.restoreDefaultLocation { msg ->
                            viewModel.notifyMessage(msg)
                        }
                    },
                    onOpenInOriginalApp = { info ->
                        viewModel.dismissAddUrlOverlay()
                        openInOriginalAppSafely(info)
                    },
                    onOpenInBrowser = { url ->
                        viewModel.dismissAddUrlOverlay()
                        openUrlInBrowserSafely(url)
                    },
                    onImportLocalMedia = launchLocalMediaPicker,
                    onStartDownload = {
                        requestNotificationsIfNeeded()
                        viewModel.confirmAndStartDownload { downloadId ->
                            if (currentRoute != TurboRoutes.DOWNLOADS) {
                                navigateToTopLevel(TurboRoutes.DOWNLOADS)
                            }
                            navController.navigate(TurboRoutes.details(downloadId))
                        }
                    }
                )

                // Responsive Add Torrent Overlay (.torrent SAF file picker or Magnet / .torrent URL)
                AddTorrentOverlay(
                    visible = isAddTorrentOverlayVisible,
                    onDismiss = viewModel::dismissAddTorrentOverlay,
                    onSubmitMagnetOrUrl = viewModel::handleManualTorrentInput,
                    onPickTorrentFile = {
                        torrentFilePickerLauncher.launch(
                            arrayOf("application/x-bittorrent", "application/octet-stream", "*/*")
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun TurboPermanentSidebar(
    currentRoute: String?,
    onNavigate: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .width(236.dp)
            .fillMaxHeight()
            .testTag("adaptive_permanent_sidebar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Column {
                    Text(
                        text = "Turbo Download",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Manager",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(
                color = LocalTurboColors.current.cardBorder,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            TOP_LEVEL_DESTINATIONS.forEach { dest ->
                val selected = currentRoute == dest.route
                NavigationDrawerItem(
                    label = {
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    selected = selected,
                    onClick = { onNavigate(dest.route) },
                    icon = {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nav_${dest.route}")
                )
            }
        }
    }
}
