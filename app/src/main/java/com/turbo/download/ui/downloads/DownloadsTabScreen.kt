package com.turbo.download.ui.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.media.MediaConversionTask
import com.turbo.download.storage.FileCopyTask
import com.turbo.download.ui.DashboardUiState
import com.turbo.download.ui.DownloadFilterTab
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.adaptive.turboPressScale
import com.turbo.download.ui.components.DownloadCard
import com.turbo.download.ui.components.EmptyStateCard
import com.turbo.download.ui.components.FileCopyTaskCard
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.components.MediaConversionTaskCard
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsTabScreen(
    dashboardState: DashboardUiState,
    allDownloads: List<DownloadItem>,
    fileCopyTasks: List<FileCopyTask> = emptyList(),
    conversionTasks: List<MediaConversionTask> = emptyList(),
    selectedTab: DownloadFilterTab,
    onSelectTab: (DownloadFilterTab) -> Unit,
    onAddDownloadClick: () -> Unit,
    onDownloadClick: (Long) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onOpenFile: (DownloadItem) -> Unit,
    onShareFile: (DownloadItem) -> Unit,
    onCopyUrlFeedback: () -> Unit = {},
    onSetPriority: (Long, DownloadPriority) -> Unit,
    onReorderQueued: (Long, Boolean) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit,
    onCancelFileCopy: (Long) -> Unit = {},
    onDismissFileCopy: (Long) -> Unit = {},
    onOpenCopiedFile: (FileCopyTask) -> Unit = {},
    onCancelConversion: (Long) -> Unit = {},
    onDismissConversion: (Long) -> Unit = {},
    onOpenConvertedFile: (MediaConversionTask) -> Unit = {},
    onShareConvertedFile: (MediaConversionTask) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    var showCancelAllDialog by remember { mutableStateOf(false) }

    val downloadingList = remember(allDownloads) { allDownloads.filter { it.status.isRunning } }
    val queuedList = remember(allDownloads) {
        allDownloads.filter { it.status == DownloadStatus.QUEUED }
            .sortedWith(
                compareByDescending<DownloadItem> { it.priority.weight }
                    .thenBy { it.queueOrder }
                    .thenBy { it.createdAt }
            )
    }
    val pausedList = remember(allDownloads) { allDownloads.filter { it.status == DownloadStatus.PAUSED } }
    val completedList = remember(allDownloads) { allDownloads.filter { it.status == DownloadStatus.COMPLETED } }
    val failedList = remember(allDownloads) {
        allDownloads.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
    }

    val queueIndexMap = remember(queuedList) {
        queuedList.mapIndexed { idx, item -> item.id to (idx + 1) }.toMap()
    }

    val displayed = when (selectedTab) {
        DownloadFilterTab.ALL -> allDownloads
        DownloadFilterTab.DOWNLOADING -> downloadingList
        DownloadFilterTab.QUEUED -> queuedList
        DownloadFilterTab.PAUSED -> pausedList
        DownloadFilterTab.COMPLETED -> completedList
        DownloadFilterTab.FAILED -> failedList
    }

    val counts = mapOf(
        DownloadFilterTab.ALL to allDownloads.size,
        DownloadFilterTab.DOWNLOADING to downloadingList.size,
        DownloadFilterTab.QUEUED to queuedList.size,
        DownloadFilterTab.PAUSED to pausedList.size,
        DownloadFilterTab.COMPLETED to completedList.size,
        DownloadFilterTab.FAILED to failedList.size
    )

    if (showCancelAllDialog) {
        AlertDialog(
            onDismissRequest = { showCancelAllDialog = false },
            title = { Text("Cancel All Active Downloads?") },
            text = {
                Text("This will stop all currently downloading and queued transfers and remove their temporary partial files.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelAllDialog = false
                        onCancelAll()
                    },
                    modifier = Modifier.testTag("confirm_cancel_all_dialog_button")
                ) {
                    Text("Cancel All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelAllDialog = false }) {
                    Text("Keep Running")
                }
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.maxContentWidth),
            contentPadding = PaddingValues(
                start = adaptive.horizontalPadding,
                end = adaptive.horizontalPadding,
                top = 16.dp,
                bottom = if (adaptive.showFloatingAddUrlFab) 104.dp else 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
        ) {
            // Top Branding Toolbar (Single Add URL CTA: shown here ONLY on tablets/foldables; phones use Extended FAB!)
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Turbo Download",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Multi-threaded transfer & queue command hub",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (adaptive.showHeaderAddUrlButton) {
                        Spacer(modifier = Modifier.width(12.dp))
                        val interactionSource = remember { MutableInteractionSource() }
                        Button(
                            onClick = onAddDownloadClick,
                            interactionSource = interactionSource,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            modifier = Modifier
                                .turboPressScale(interactionSource)
                                .testTag("dashboard_add_download_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Add URL",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Add URL",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Live Throughput Telemetry Hero + Adaptive Tablet KPI Grid
            item(key = "hero_telemetry") {
                if (adaptive.isTabletOrFoldable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing),
                        verticalAlignment = Alignment.Top
                    ) {
                        LiveThroughputCard(
                            totalSpeedBytesPerSec = dashboardState.totalActiveSpeedBytesPerSec,
                            activeCount = dashboardState.activeCount,
                            queuedCount = dashboardState.queuedCount,
                            completedCount = dashboardState.completedCount,
                            networkLabel = dashboardState.networkState.networkLabel,
                            isConnected = dashboardState.networkState.isConnected,
                            freeStorageBytes = dashboardState.freeStorageBytes,
                            modifier = Modifier.weight(1.35f)
                        )
                        TabletKpiGrid(
                            activeCount = dashboardState.activeCount,
                            queuedCount = dashboardState.queuedCount,
                            completedCount = dashboardState.completedCount,
                            freeStorageBytes = dashboardState.freeStorageBytes,
                            onSelectTab = onSelectTab,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    LiveThroughputCard(
                        totalSpeedBytesPerSec = dashboardState.totalActiveSpeedBytesPerSec,
                        activeCount = dashboardState.activeCount,
                        queuedCount = dashboardState.queuedCount,
                        completedCount = dashboardState.completedCount,
                        networkLabel = dashboardState.networkState.networkLabel,
                        isConnected = dashboardState.networkState.isConnected,
                        freeStorageBytes = dashboardState.freeStorageBytes
                    )
                }
            }

            // Batch Controls Row (Pause All, Resume All, Cancel All with confirmation)
            item(key = "batch_controls_container") {
                AnimatedVisibility(
                    visible = downloadingList.isNotEmpty() || queuedList.isNotEmpty() || pausedList.isNotEmpty() || failedList.isNotEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (downloadingList.isNotEmpty() || queuedList.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onPauseAll,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("downloads_pause_all")
                            ) {
                                Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showCancelAllDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("downloads_cancel_all")
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (pausedList.isNotEmpty() || failedList.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = onResumeAll,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("downloads_resume_all")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Active Local Audio Conversions (if any)
            if (conversionTasks.isNotEmpty()) {
                item(key = "conversions_header") {
                    Text(
                        text = "Audio Conversions",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(
                    items = conversionTasks,
                    key = { "conv_${it.id}" }
                ) { task ->
                    MediaConversionTaskCard(
                        task = task,
                        onCancel = { onCancelConversion(task.id) },
                        onDismiss = { onDismissConversion(task.id) },
                        onOpenFile = if (task.destinationUri != null) {
                            { onOpenConvertedFile(task) }
                        } else null,
                        onShareFile = if (task.destinationUri != null) {
                            { onShareConvertedFile(task) }
                        } else null
                    )
                }
            }

            // Active Shared File Copy Transfers (Telegram / WhatsApp)
            if (fileCopyTasks.isNotEmpty()) {
                item(key = "file_copy_header") {
                    Text(
                        text = "Shared File Transfers",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(
                    items = fileCopyTasks,
                    key = { "copy_${it.id}" }
                ) { copyTask ->
                    FileCopyTaskCard(
                        task = copyTask,
                        onCancel = { onCancelFileCopy(copyTask.id) },
                        onDismiss = { onDismissFileCopy(copyTask.id) },
                        onOpenFile = if (copyTask.destinationUri != null) {
                            { onOpenCopiedFile(copyTask) }
                        } else null
                    )
                }
            }

            // 6 Category Filter Tabs: Scrollable on compact phones, expanded FlowRow on tablets
            item(key = "filter_tabs") {
                if (adaptive.useScrollableCategoryTabs) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DownloadFilterTab.entries) { tab ->
                            CategoryFilterChip(
                                tab = tab,
                                count = counts[tab] ?: 0,
                                selected = tab == selectedTab,
                                onClick = { onSelectTab(tab) }
                            )
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        DownloadFilterTab.entries.forEach { tab ->
                            CategoryFilterChip(
                                tab = tab,
                                count = counts[tab] ?: 0,
                                selected = tab == selectedTab,
                                onClick = { onSelectTab(tab) }
                            )
                        }
                    }
                }
            }

            // Filtered Downloads List (1 column on phones, 2-3 responsive columns on tablets)
            if (displayed.isEmpty()) {
                item(key = "empty_${selectedTab.name}") {
                    val (icon, title, subtitle) = when (selectedTab) {
                        DownloadFilterTab.ALL -> Triple(
                            Icons.Outlined.CloudDownload,
                            "No downloads yet",
                            "Tap Add URL, open the Media tab, or share any link from Chrome, Edge, Firefox, Telegram, or WhatsApp."
                        )
                        DownloadFilterTab.DOWNLOADING -> Triple(
                            Icons.Outlined.CloudDownload,
                            "No active transfers",
                            "Currently downloading files appear here with real measured speed, progress, and ETA."
                        )
                        DownloadFilterTab.QUEUED -> Triple(
                            Icons.Outlined.Queue,
                            "Download queue is empty",
                            "Additional downloads wait here in priority order and start automatically as slots free up."
                        )
                        DownloadFilterTab.PAUSED -> Triple(
                            Icons.Outlined.PauseCircleOutline,
                            "No paused downloads",
                            "Paused transfers retain their downloaded segment offsets for instant resumption."
                        )
                        DownloadFilterTab.COMPLETED -> Triple(
                            Icons.Outlined.CheckCircle,
                            "No completed downloads yet",
                            "Finished and verified files appear here with quick Open and Share actions."
                        )
                        DownloadFilterTab.FAILED -> Triple(
                            Icons.Outlined.ErrorOutline,
                            "No failed downloads",
                            "Interrupted or cancelled transfers appear here with full diagnostics and Retry."
                        )
                    }
                    EmptyStateCard(icon = icon, title = title, subtitle = subtitle)
                }
            } else {
                val columns = adaptive.downloadGridColumns.coerceAtLeast(1)
                if (columns == 1) {
                    items(items = displayed, key = { it.id }) { item ->
                        RenderDownloadCard(
                            item = item,
                            queueIndexMap = queueIndexMap,
                            queuedCount = queuedList.size,
                            onDownloadClick = onDownloadClick,
                            onPause = onPause,
                            onResume = onResume,
                            onRetry = onRetry,
                            onCancel = onCancel,
                            onDeleteRecord = onDeleteRecord,
                            onOpenFile = onOpenFile,
                            onShareFile = onShareFile,
                            onCopyUrlFeedback = onCopyUrlFeedback,
                            onSetPriority = onSetPriority,
                            onReorderQueued = onReorderQueued
                        )
                    }
                } else {
                    val rows = displayed.chunked(columns)
                    items(
                        items = rows,
                        key = { row -> row.joinToString("_") { it.id.toString() } }
                    ) { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                        ) {
                            rowItems.forEach { item ->
                                Box(modifier = Modifier.weight(1f)) {
                                    RenderDownloadCard(
                                        item = item,
                                        queueIndexMap = queueIndexMap,
                                        queuedCount = queuedList.size,
                                        onDownloadClick = onDownloadClick,
                                        onPause = onPause,
                                        onResume = onResume,
                                        onRetry = onRetry,
                                        onCancel = onCancel,
                                        onDeleteRecord = onDeleteRecord,
                                        onOpenFile = onOpenFile,
                                        onShareFile = onShareFile,
                                        onCopyUrlFeedback = onCopyUrlFeedback,
                                        onSetPriority = onSetPriority,
                                        onReorderQueued = onReorderQueued
                                    )
                                }
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    tab: DownloadFilterTab,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text("${tab.label} ($count)") },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier.testTag("filter_tab_${tab.name.lowercase()}")
    )
}

@Composable
private fun RenderDownloadCard(
    item: DownloadItem,
    queueIndexMap: Map<Long, Int>,
    queuedCount: Int,
    onDownloadClick: (Long) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onOpenFile: (DownloadItem) -> Unit,
    onShareFile: (DownloadItem) -> Unit,
    onCopyUrlFeedback: () -> Unit,
    onSetPriority: (Long, DownloadPriority) -> Unit,
    onReorderQueued: (Long, Boolean) -> Unit
) {
    val qPos = if (item.status == DownloadStatus.QUEUED) queueIndexMap[item.id] else null
    val canMoveUp = qPos != null && qPos > 1
    val canMoveDown = qPos != null && qPos < queuedCount

    DownloadCard(
        item = item,
        onClick = { onDownloadClick(item.id) },
        onPause = { onPause(item.id) },
        onResume = { onResume(item.id) },
        onRetry = { onRetry(item.id) },
        onCancel = {
            if (item.status == DownloadStatus.COMPLETED ||
                item.status == DownloadStatus.FAILED ||
                item.status == DownloadStatus.CANCELLED
            ) {
                onDeleteRecord(item.id)
            } else {
                onCancel(item.id)
            }
        },
        onOpenFile = if (item.status == DownloadStatus.COMPLETED && !item.destinationUri.isNullOrBlank()) {
            { onOpenFile(item) }
        } else null,
        onShareFile = if (item.status == DownloadStatus.COMPLETED && !item.destinationUri.isNullOrBlank()) {
            { onShareFile(item) }
        } else null,
        onCopyUrl = onCopyUrlFeedback,
        queuePosition = qPos,
        onCyclePriority = if (item.status == DownloadStatus.QUEUED) {
            {
                val next = when (item.priority) {
                    DownloadPriority.LOW -> DownloadPriority.NORMAL
                    DownloadPriority.NORMAL -> DownloadPriority.HIGH
                    DownloadPriority.HIGH -> DownloadPriority.LOW
                }
                onSetPriority(item.id, next)
            }
        } else null,
        onMoveUp = if (canMoveUp) {
            { onReorderQueued(item.id, true) }
        } else null,
        onMoveDown = if (canMoveDown) {
            { onReorderQueued(item.id, false) }
        } else null
    )
}

@Composable
private fun TabletKpiGrid(
    activeCount: Int,
    queuedCount: Int,
    completedCount: Int,
    freeStorageBytes: Long,
    onSelectTab: (DownloadFilterTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactKpiTile(
                label = "Active",
                value = activeCount.toString(),
                icon = Icons.Outlined.Speed,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = { onSelectTab(DownloadFilterTab.DOWNLOADING) },
                modifier = Modifier.weight(1f)
            )
            CompactKpiTile(
                label = "Queued",
                value = queuedCount.toString(),
                icon = Icons.Outlined.Queue,
                accent = MaterialTheme.colorScheme.primary,
                onClick = { onSelectTab(DownloadFilterTab.QUEUED) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactKpiTile(
                label = "Completed",
                value = completedCount.toString(),
                icon = Icons.Outlined.CheckCircle,
                accent = turbo.success,
                onClick = { onSelectTab(DownloadFilterTab.COMPLETED) },
                modifier = Modifier.weight(1f)
            )
            CompactKpiTile(
                label = "Free Space",
                value = Formatters.formatBytes(freeStorageBytes),
                icon = Icons.Outlined.Storage,
                accent = turbo.info,
                onClick = { onSelectTab(DownloadFilterTab.ALL) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun CompactKpiTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LiveThroughputCard(
    totalSpeedBytesPerSec: Long,
    activeCount: Int,
    queuedCount: Int,
    completedCount: Int,
    networkLabel: String,
    isConnected: Boolean,
    freeStorageBytes: Long,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(turbo.heroStart, turbo.heroEnd)
                )
            )
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val accentColor = Color.White.copy(alpha = 0.06f)
            val step = size.width / 8f
            var x = step
            while (x < size.width) {
                drawLine(
                    color = accentColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1.dp.toPx()
                )
                x += step
            }
            drawCircle(
                color = Color(0xFF38BDF8).copy(alpha = 0.14f),
                radius = size.height * 0.65f,
                center = Offset(size.width * 0.92f, size.height * 0.15f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIVE TRANSFER THROUGHPUT",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (isConnected) Icons.Outlined.Wifi else Icons.Outlined.WifiOff,
                            contentDescription = null,
                            tint = if (isConnected) Color(0xFF38BDF8) else Color(0xFFFCA5A5),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = networkLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            Text(
                text = Formatters.formatSpeed(totalSpeedBytesPerSec),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = MonoMetricsFont,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("dashboard_total_speed")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$activeCount active • $queuedCount queued • $completedCount completed",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Storage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${Formatters.formatBytes(freeStorageBytes)} free",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }
            }
        }
    }
}
