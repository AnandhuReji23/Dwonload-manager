package com.turbo.download.ui.torrent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentStatus
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TorrentDetailsScreen(
    item: TorrentItem?,
    onBack: () -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onStop: (Long) -> Unit,
    onForceRecheck: (Long) -> Unit,
    onRemove: (Long, Boolean) -> Unit,
    onSetPriority: (Long, DownloadPriority) -> Unit,
    onSetSequential: (Long, Boolean) -> Unit,
    onUpdateFileSelection: (Long, Set<Int>) -> Unit,
    onCopyHashFeedback: () -> Unit,
    onOpenDiagnostics: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    val turbo = LocalTurboColors.current
    val clipboard = LocalClipboardManager.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = item?.name ?: "Torrent Details",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("torrent_details_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Go back")
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(
                            onClick = { onOpenDiagnostics(item.id) },
                            modifier = Modifier.testTag("torrent_details_diagnostics_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Speed,
                                contentDescription = "Live Torrent Diagnostics"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        if (item == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Torrent not found.", style = MaterialTheme.typography.bodyLarge)
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.maxContentWidth),
                contentPadding = PaddingValues(
                    horizontal = adaptive.horizontalPadding,
                    vertical = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Live Progress & Telemetry Card
                item(key = "details_progress") {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, turbo.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.status.label, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${item.progressPercent}%",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = MonoMetricsFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            LinearProgressIndicator(
                                progress = { item.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DetailMetricBox("Download", Formatters.formatSpeed(item.downloadSpeedBytesPerSec))
                                DetailMetricBox(
                                    "15s Avg Speed",
                                    Formatters.formatSpeed(
                                        if (item.rollingDownloadSpeedBytesPerSec > 0L) {
                                            item.rollingDownloadSpeedBytesPerSec
                                        } else {
                                            item.downloadSpeedBytesPerSec
                                        }
                                    )
                                )
                                DetailMetricBox("Peak Speed", Formatters.formatSpeed(item.peakDownloadSpeedBytesPerSec))
                                DetailMetricBox("Upload", Formatters.formatSpeed(item.uploadSpeedBytesPerSec))
                                DetailMetricBox("Avg / Peer", Formatters.formatSpeed(item.avgUsefulPeerSpeedBytesPerSec))
                                DetailMetricBox(
                                    "Downloaded",
                                    "${Formatters.formatBytes(item.downloadedBytes)} / ${
                                        if (item.effectiveTotalBytes > 0L) Formatters.formatBytes(item.effectiveTotalBytes) else "Pending"
                                    }"
                                )
                                DetailMetricBox("Uploaded", Formatters.formatBytes(item.uploadedBytes))
                                DetailMetricBox("Connected / Alloc", "${item.connectedPeers} / ${item.allocatedMaxPeers}")
                                DetailMetricBox("Useful Peers", item.usefulActivePeers.toString())
                                DetailMetricBox("Stalled Peers", item.stalledPeers.toString())
                                DetailMetricBox("Seeders / Leechers", "${item.seeders} / ${item.leechers}")
                                DetailMetricBox("Peer Failures", item.peerConnectionFailures.toString())
                                DetailMetricBox("Avg RTT", if (item.averagePeerRttMs > 0) "${item.averagePeerRttMs} ms" else "—")
                                DetailMetricBox("TCP / uTP Mode", item.activeMixedMode.label)
                                DetailMetricBox("Rolling ETA", Formatters.formatEta(item.etaSeconds))
                            }

                            // Primary Controls
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (item.status.isActive) {
                                    Button(
                                        onClick = { onPause(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("torrent_detail_pause")
                                    ) {
                                        Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pause")
                                    }
                                    OutlinedButton(
                                        onClick = { onStop(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("torrent_detail_stop")
                                    ) {
                                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Stop")
                                    }
                                } else {
                                    Button(
                                        onClick = { onResume(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("torrent_detail_resume")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (item.status == TorrentStatus.FAILED) "Retry" else "Resume")
                                    }
                                }

                                OutlinedButton(
                                    onClick = { onForceRecheck(item.id) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("torrent_detail_recheck")
                                ) {
                                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Verify SHA-1")
                                }

                                TextButton(
                                    onClick = { showDeleteDialog = true },
                                    colors = ButtonDefaults.textButtonColors(contentColor = turbo.danger),
                                    modifier = Modifier.testTag("torrent_detail_delete")
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Delete")
                                }
                            }
                        }
                    }
                }

                // 2. Metadata, Info Hash & Destination Card
                item(key = "details_meta") {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, turbo.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Torrent Info", style = MaterialTheme.typography.titleMedium)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "SHA-1 Info Hash",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = item.infoHash,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(item.infoHash))
                                        onCopyHashFeedback()
                                    }
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy info hash")
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = item.destinationPath,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Priority:", style = MaterialTheme.typography.labelLarge)
                                DownloadPriority.entries.forEach { priority ->
                                    FilterChip(
                                        selected = item.priority == priority,
                                        onClick = { onSetPriority(item.id, priority) },
                                        label = { Text(priority.label) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Sequential Download", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Prioritize pieces sequentially from start to end",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = item.sequentialDownload,
                                    onCheckedChange = { onSetSequential(item.id, it) }
                                )
                            }
                        }
                    }
                }

                // 3. Interactive Files List with Per-File Progress & Selection
                if (item.files.isNotEmpty()) {
                    item(key = "details_files_header") {
                        Text(
                            text = "Files (${item.files.count { it.selected }} / ${item.files.size} selected)",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    items(item.files, key = { it.index }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, turbo.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = item.selectedFileIndices.toMutableSet().apply {
                                        if (entry.index in this) {
                                            if (size > 1) remove(entry.index)
                                        } else {
                                            add(entry.index)
                                        }
                                    }
                                    onUpdateFileSelection(item.id, updated)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = entry.selected,
                                    onCheckedChange = { checked ->
                                        val updated = item.selectedFileIndices.toMutableSet().apply {
                                            if (checked) add(entry.index) else if (size > 1) remove(entry.index)
                                        }
                                        onUpdateFileSelection(item.id, updated)
                                    }
                                )
                                Icon(
                                    imageVector = Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = entry.relativePath,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LinearProgressIndicator(
                                        progress = { entry.progressFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                    )
                                    Text(
                                        text = "${Formatters.formatBytes(entry.downloadedBytes)} / ${Formatters.formatBytes(entry.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Trackers Card
                if (item.trackers.isNotEmpty()) {
                    item(key = "details_trackers") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, turbo.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Link,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text("Trackers (${item.trackers.size})", style = MaterialTheme.typography.titleMedium)
                                }
                                item.trackers.forEach { tracker ->
                                    Text(
                                        text = tracker,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    if (showDeleteDialog && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Remove torrent?") },
            text = { Text("Choose whether to remove only from the list or permanently delete all downloaded torrent files.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onRemove(item.id, true)
                        onBack()
                    }
                ) {
                    Text("Delete Files", color = turbo.danger)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            showDeleteDialog = false
                            onRemove(item.id, false)
                            onBack()
                        }
                    ) {
                        Text("Remove Only")
                    }
                }
            }
        )
    }
}

@Composable
private fun DetailMetricBox(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = MonoMetricsFont,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
