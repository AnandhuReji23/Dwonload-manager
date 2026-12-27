package com.turbo.download.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.storage.FileCopyTask
import com.turbo.download.ui.DashboardUiState
import com.turbo.download.ui.DownloadFilterTab
import com.turbo.download.ui.components.DownloadCard
import com.turbo.download.ui.components.EmptyStateCard
import com.turbo.download.ui.components.FileCopyTaskCard
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    fileCopyTasks: List<FileCopyTask> = emptyList(),
    onAddDownloadClick: () -> Unit,
    onOpenDownloadsTab: (DownloadFilterTab) -> Unit,
    onDownloadClick: (Long) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onOpenFile: (DownloadItem) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelFileCopy: (Long) -> Unit = {},
    onDismissFileCopy: (Long) -> Unit = {},
    onOpenCopiedFile: (FileCopyTask) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Turbo Download",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Multi-threaded native transfer engine",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onAddDownloadClick,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("dashboard_add_download_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add download",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add URL")
                    }
                }
            }

            // Live Throughput Telemetry Hero Card
            item(key = "hero_telemetry") {
                ThroughputHeroCard(
                    totalSpeedBytesPerSec = state.totalActiveSpeedBytesPerSec,
                    activeCount = state.activeCount,
                    queuedCount = state.queuedCount,
                    networkLabel = state.networkState.networkLabel,
                    isConnected = state.networkState.isConnected,
                    freeStorageBytes = state.freeStorageBytes
                )
            }

            // 4-Metric Interactive KPI Grid
            item(key = "kpi_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DashboardKpiCard(
                            label = "Active",
                            value = state.activeCount.toString(),
                            icon = Icons.Outlined.Speed,
                            accent = MaterialTheme.colorScheme.secondary,
                            onClick = { onOpenDownloadsTab(DownloadFilterTab.DOWNLOADING) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_active")
                        )
                        DashboardKpiCard(
                            label = "Queued",
                            value = state.queuedCount.toString(),
                            icon = Icons.Outlined.Queue,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = { onOpenDownloadsTab(DownloadFilterTab.QUEUED) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_queued")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DashboardKpiCard(
                            label = "Completed",
                            value = state.completedCount.toString(),
                            icon = Icons.Outlined.CheckCircle,
                            accent = LocalTurboColors.current.success,
                            onClick = { onOpenDownloadsTab(DownloadFilterTab.COMPLETED) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_completed")
                        )
                        DashboardKpiCard(
                            label = "Paused / Failed",
                            value = "${state.pausedCount} / ${state.failedCount}",
                            icon = Icons.Outlined.WarningAmber,
                            accent = LocalTurboColors.current.warning,
                            onClick = {
                                if (state.failedCount > 0) {
                                    onOpenDownloadsTab(DownloadFilterTab.FAILED)
                                } else {
                                    onOpenDownloadsTab(DownloadFilterTab.PAUSED)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_paused_failed")
                        )
                    }
                }
            }

            // Quick Queue Batch Controls when downloads are active or paused
            if (state.activeCount > 0 || state.queuedCount > 0 || state.pausedCount > 0) {
                item(key = "batch_controls") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.activeCount > 0 || state.queuedCount > 0) {
                            OutlinedButton(
                                onClick = onPauseAll,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_pause_all")
                            ) {
                                Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause All")
                            }
                        }
                        if (state.pausedCount > 0 || state.failedCount > 0) {
                            FilledTonalButton(
                                onClick = onResumeAll,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_resume_all")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume All")
                            }
                        }
                    }
                }
            }

            // Active Shared File Copy Transfers (Telegram / WhatsApp)
            if (fileCopyTasks.isNotEmpty()) {
                item(key = "file_copy_header") {
                    Text(
                        text = "Shared File Transfers",
                        style = MaterialTheme.typography.titleLarge,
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

            // Active Downloads Section
            item(key = "active_section_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Active Downloads",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (state.activeDownloads.isNotEmpty()) {
                        TextButton(onClick = { onOpenDownloadsTab(DownloadFilterTab.DOWNLOADING) }) {
                            Text("View All")
                        }
                    }
                }
            }

            if (state.activeDownloads.isEmpty()) {
                item(key = "active_empty") {
                    EmptyStateCard(
                        icon = Icons.Outlined.CloudDownload,
                        title = "No active downloads",
                        subtitle = "Tap Add URL or share any link from Chrome, Edge, or Firefox to start a real multi-threaded download."
                    )
                }
            } else {
                items(
                    items = state.activeDownloads,
                    key = { "active_${it.id}" }
                ) { item ->
                    DownloadCard(
                        item = item,
                        onClick = { onDownloadClick(item.id) },
                        onPause = { onPause(item.id) },
                        onResume = { onResume(item.id) },
                        onRetry = { onRetry(item.id) },
                        onCancel = { onCancel(item.id) }
                    )
                }
            }

            // Recently Completed Section
            if (state.recentCompleted.isNotEmpty()) {
                item(key = "recent_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recently Downloaded",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        TextButton(onClick = { onOpenDownloadsTab(DownloadFilterTab.COMPLETED) }) {
                            Text("History")
                        }
                    }
                }

                items(
                    items = state.recentCompleted,
                    key = { "recent_${it.id}" }
                ) { item ->
                    DownloadCard(
                        item = item,
                        onClick = { onDownloadClick(item.id) },
                        onPause = {},
                        onResume = {},
                        onRetry = { onRetry(item.id) },
                        onCancel = { onCancel(item.id) },
                        onOpenFile = { onOpenFile(item) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }
}

@Composable
private fun ThroughputHeroCard(
    totalSpeedBytesPerSec: Long,
    activeCount: Int,
    queuedCount: Int,
    networkLabel: String,
    isConnected: Boolean,
    freeStorageBytes: Long
) {
    val turbo = LocalTurboColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(turbo.heroStart, turbo.heroEnd)
                )
            )
    ) {
        // Subtle telemetry grid accents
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIVE TRANSFER THROUGHPUT",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.78f)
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

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = Formatters.formatSpeed(totalSpeedBytesPerSec),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    modifier = Modifier.testTag("dashboard_total_speed")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (activeCount == 0 && queuedCount == 0) {
                        "Engine idle • Ready for transfer"
                    } else {
                        "$activeCount running • $queuedCount queued"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Storage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${Formatters.formatBytes(freeStorageBytes)} free",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardKpiCard(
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
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
