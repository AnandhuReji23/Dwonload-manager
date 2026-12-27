package com.turbo.download.ui.torrent

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.torrent.diagnostics.BenchmarkConfigPreset
import com.turbo.download.torrent.diagnostics.BenchmarkConfigResult
import com.turbo.download.torrent.diagnostics.LiveTorrentDiagnosticSnapshot
import com.turbo.download.torrent.diagnostics.TorrentDiagnosticsUiState
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TorrentDiagnosticsScreen(
    uiState: TorrentDiagnosticsUiState,
    torrents: List<TorrentItem>,
    onScreenVisibilityChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSelectTorrent: (Long) -> Unit,
    onSelectPreset: (BenchmarkConfigPreset) -> Unit,
    onSelectTargetDuration: (Int?) -> Unit,
    onStartRecording: () -> Unit,
    onStopAndSaveRecording: () -> Unit,
    onClearResults: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveCsvClick: () -> Unit,
    onShareCsvClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    val turbo = LocalTurboColors.current
    val snap = uiState.liveSnapshot

    DisposableEffect(Unit) {
        onScreenVisibilityChanged(true)
        onDispose { onScreenVisibilityChanged(false) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Live Torrent Diagnostics",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (uiState.isRecording) {
                                "Recording ${uiState.selectedPreset.label} • ${uiState.recordingElapsedSeconds}s (${uiState.recordingSampleCount} samples)"
                            } else {
                                "Real-device telemetry • No synthetic values"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("diagnostics_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Go back")
                    }
                },
                actions = {
                    if (uiState.results.isNotEmpty()) {
                        IconButton(
                            onClick = onSaveCsvClick,
                            modifier = Modifier.testTag("diagnostics_top_save_csv")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Save benchmark CSV")
                        }
                        IconButton(
                            onClick = onShareCsvClick,
                            modifier = Modifier.testTag("diagnostics_top_share_csv")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share benchmark CSV")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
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
                    vertical = 14.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Torrent selector row
                item(key = "diag_torrent_selector") {
                    TorrentSelectorCard(
                        torrents = torrents,
                        selectedTorrentId = uiState.selectedTorrentId,
                        isRecording = uiState.isRecording,
                        onSelectTorrent = onSelectTorrent
                    )
                }

                // 18 Live Real Measurements grouped into 4 crisp diagnostic cards
                item(key = "diag_network_transport") {
                    DiagnosticSectionCard(
                        title = "Network & Transport",
                        icon = Icons.Outlined.NetworkCheck
                    ) {
                        DiagnosticMetricGrid(
                            items = listOf(
                                MetricEntry(
                                    label = "1. Network Type",
                                    value = snap.networkType
                                ),
                                MetricEntry(
                                    label = "2. Measured Throughput",
                                    value = Formatters.formatSpeed(snap.measuredNetworkThroughputBytesPerSec),
                                    subValue = if (snap.linkDownstreamCapacityKbps > 0) {
                                        "OS link cap: ${formatKbps(snap.linkDownstreamCapacityKbps)}"
                                    } else {
                                        "Active down + up payload"
                                    }
                                ),
                                MetricEntry(
                                    label = "3. Transport Algorithm",
                                    value = snap.transportAlgorithm.label,
                                    subValue = if (uiState.isRecording) "Locked during benchmark" else "Live libtorrent mode"
                                ),
                                MetricEntry(
                                    label = "7. Peer Allocation",
                                    value = if (snap.currentPeerAllocation > 0) {
                                        "${snap.currentPeerAllocation} max"
                                    } else {
                                        "--"
                                    },
                                    subValue = uiState.activeEngineConfigLabel
                                )
                            )
                        )
                    }
                }

                item(key = "diag_peers_health") {
                    DiagnosticSectionCard(
                        title = "Swarm & Peer Health",
                        icon = Icons.Outlined.Speed
                    ) {
                        DiagnosticMetricGrid(
                            items = listOf(
                                MetricEntry(
                                    label = "4. Connected Peers",
                                    value = snap.connectedPeers.toString()
                                ),
                                MetricEntry(
                                    label = "5. Useful Active Peers",
                                    value = snap.usefulActivePeers.toString(),
                                    accent = if (snap.usefulActivePeers > 0) turbo.success else null
                                ),
                                MetricEntry(
                                    label = "6. Stalled Peers",
                                    value = snap.stalledPeers.toString(),
                                    accent = if (snap.stalledPeers > snap.usefulActivePeers && snap.stalledPeers > 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        null
                                    }
                                ),
                                MetricEntry(
                                    label = "12. Average Peer RTT",
                                    value = if (snap.averagePeerRttMs > 0) "${snap.averagePeerRttMs} ms" else "--"
                                ),
                                MetricEntry(
                                    label = "13. Request Timeouts",
                                    value = snap.requestTimeouts.toString(),
                                    accent = if (snap.requestTimeouts > 0) MaterialTheme.colorScheme.error else null
                                ),
                                MetricEntry(
                                    label = "10. Avg / Peer",
                                    value = Formatters.formatSpeed(snap.avgThroughputPerPeerBytesPerSec)
                                )
                            )
                        )
                    }
                }

                item(key = "diag_speeds_progress") {
                    DiagnosticSectionCard(
                        title = "Transfer Rates & Progress",
                        icon = Icons.Outlined.Storage
                    ) {
                        DiagnosticMetricGrid(
                            items = listOf(
                                MetricEntry(
                                    label = "8. 15s Avg Download",
                                    value = Formatters.formatSpeed(snap.rolling15sDownloadSpeedBytesPerSec),
                                    accent = MaterialTheme.colorScheme.primary
                                ),
                                MetricEntry(
                                    label = "9. Peak Download",
                                    value = Formatters.formatSpeed(snap.peakDownloadSpeedBytesPerSec)
                                ),
                                MetricEntry(
                                    label = "11. Upload Speed",
                                    value = Formatters.formatSpeed(snap.uploadSpeedBytesPerSec)
                                ),
                                MetricEntry(
                                    label = "14. Disk Write Rate",
                                    value = Formatters.formatSpeed(snap.diskWriteThroughputBytesPerSec)
                                ),
                                MetricEntry(
                                    label = "15. Pending Disk Queue",
                                    value = Formatters.formatBytes(snap.pendingDiskQueueBytes)
                                ),
                                MetricEntry(
                                    label = "18. Torrent Progress",
                                    value = "${snap.progressPercent}%",
                                    subValue = if (snap.totalBytes > 0L) {
                                        "${Formatters.formatBytes(snap.downloadedBytes)} / ${Formatters.formatBytes(snap.totalBytes)}"
                                    } else {
                                        snap.torrentStatus?.label ?: "No active torrent"
                                    }
                                )
                            )
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { snap.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag("diagnostics_progress_bar")
                        )
                    }
                }

                item(key = "diag_device_resources") {
                    DiagnosticSectionCard(
                        title = "Device Resources",
                        icon = Icons.Outlined.Memory
                    ) {
                        DiagnosticMetricGrid(
                            items = listOf(
                                MetricEntry(
                                    label = "16. Memory Usage",
                                    value = String.format(Locale.US, "%.1f MB", snap.appMemoryMb),
                                    subValue = if (snap.deviceTotalRamMb > 0L) {
                                        "Free ${snap.deviceAvailableRamMb} / ${snap.deviceTotalRamMb} MB RAM"
                                    } else {
                                        "Process PSS memory"
                                    }
                                ),
                                MetricEntry(
                                    label = "17. CPU Usage",
                                    value = String.format(Locale.US, "%.1f%%", snap.appCpuPercent),
                                    subValue = "App process (${snap.cpuCores} cores)"
                                )
                            )
                        )
                    }
                }

                // Benchmark Session Control Card
                item(key = "diag_benchmark_session") {
                    BenchmarkSessionCard(
                        uiState = uiState,
                        snap = snap,
                        onSelectPreset = onSelectPreset,
                        onSelectTargetDuration = onSelectTargetDuration,
                        onStartRecording = onStartRecording,
                        onStopAndSaveRecording = onStopAndSaveRecording,
                        onOpenSettings = onOpenSettings,
                        onSaveCsvClick = onSaveCsvClick,
                        onShareCsvClick = onShareCsvClick,
                        onClearResults = onClearResults
                    )
                }

                // Recorded Benchmark Results Comparison
                if (uiState.results.isNotEmpty()) {
                    item(key = "diag_results_header") {
                        Text(
                            text = "Recorded Benchmark Runs (${uiState.results.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    items(
                        items = uiState.results,
                        key = { "bench_run_${it.runId}_${it.preset.id}" }
                    ) { result ->
                        val isFastest = uiState.fastestStableResult?.runId == result.runId
                        BenchmarkResultCard(
                            result = result,
                            isFastestStable = isFastest
                        )
                    }
                }

                item(key = "diag_bottom_spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun TorrentSelectorCard(
    torrents: List<TorrentItem>,
    selectedTorrentId: Long?,
    isRecording: Boolean,
    onSelectTorrent: (Long) -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Monitored Torrent",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (torrents.isEmpty()) {
                Text(
                    text = "Add and start a torrent to measure live swarm telemetry and run peer benchmarks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(torrents, key = { it.id }) { torrent ->
                        val selected = torrent.id == selectedTorrentId
                        FilterChip(
                            selected = selected,
                            enabled = !isRecording,
                            onClick = { onSelectTorrent(torrent.id) },
                            label = {
                                Text(
                                    text = "${torrent.name.take(24)} (${torrent.status.label})",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("diag_torrent_chip_${torrent.id}")
                        )
                    }
                }
            }
        }
    }
}

private data class MetricEntry(
    val label: String,
    val value: String,
    val subValue: String? = null,
    val accent: Color? = null
)

@Composable
private fun DiagnosticSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun DiagnosticMetricGrid(items: List<MetricEntry>) {
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = entry.value,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonoMetricsFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = entry.accent ?: MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!entry.subValue.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = entry.subValue,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BenchmarkSessionCard(
    uiState: TorrentDiagnosticsUiState,
    snap: LiveTorrentDiagnosticSnapshot,
    onSelectPreset: (BenchmarkConfigPreset) -> Unit,
    onSelectTargetDuration: (Int?) -> Unit,
    onStartRecording: () -> Unit,
    onStopAndSaveRecording: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveCsvClick: () -> Unit,
    onShareCsvClick: () -> Unit,
    onClearResults: () -> Unit
) {
    val turbo = LocalTurboColors.current
    val recordedPresets = uiState.results.map { it.preset }.toSet()

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("benchmark_session_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Benchmark Session",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Record real throughput for AUTO, 10, 18, 32, and 36 peers using the same torrent and network. Engine settings are never modified automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Configuration Slot",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BenchmarkConfigPreset.entries.forEach { preset ->
                    val isSelected = uiState.selectedPreset == preset
                    val isRecorded = preset in recordedPresets
                    FilterChip(
                        selected = isSelected,
                        enabled = !uiState.isRecording,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset.label) },
                        leadingIcon = if (isRecorded) {
                            {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Recorded",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            null
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.testTag("benchmark_preset_${preset.id}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            // Active engine config verification banner (no automatic engine changes!)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (uiState.selectedPresetMatchesEngine) {
                    turbo.success.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (uiState.selectedPresetMatchesEngine) {
                                Icons.Filled.Check
                            } else {
                                Icons.Outlined.WarningAmber
                            },
                            contentDescription = null,
                            tint = if (uiState.selectedPresetMatchesEngine) {
                                turbo.success
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.selectedPresetMatchesEngine) {
                                "Active engine setting matches ${uiState.selectedPreset.label}: ${uiState.activeEngineConfigLabel}"
                            } else {
                                "Active engine setting is ${uiState.activeEngineConfigLabel} (selected slot: ${uiState.selectedPreset.label})."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (!uiState.selectedPresetMatchesEngine) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Settings are not changed automatically during benchmarking. Switch peer allocation manually in Settings before recording ${uiState.selectedPreset.label}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenSettings,
                            enabled = !uiState.isRecording,
                            modifier = Modifier.testTag("benchmark_open_settings_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Settings")
                        }
                    }
                }
            }

            // Consistency check banners for same torrent & same network
            if (uiState.hasSessionTorrentMismatch || uiState.hasSessionNetworkMismatch) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        if (uiState.hasSessionTorrentMismatch) {
                            Text(
                                text = "Baseline torrent for this session: ${uiState.sessionTorrentName}. Select the same torrent for an apples-to-apples comparison.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (uiState.hasSessionNetworkMismatch) {
                            Text(
                                text = "Network changed from ${uiState.sessionNetworkType} to ${snap.networkType}. Keep the same network across configurations.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Sample Window",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30s", 60 to "60s", null to "Manual Stop").forEach { (sec, label) ->
                    FilterChip(
                        selected = uiState.targetDurationSeconds == sec,
                        enabled = !uiState.isRecording,
                        onClick = { onSelectTargetDuration(sec) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("benchmark_duration_${sec ?: "manual"}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            if (uiState.isRecording) {
                Button(
                    onClick = onStopAndSaveRecording,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("benchmark_stop_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    val targetSuffix = uiState.targetDurationSeconds?.let { " / ${it}s" } ?: ""
                    Text("Stop & Save (${uiState.recordingElapsedSeconds}s$targetSuffix)")
                }
            } else {
                Button(
                    onClick = onStartRecording,
                    enabled = uiState.selectedTorrentId != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("benchmark_start_button")
                ) {
                    Icon(Icons.Filled.FiberManualRecord, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Start Recording (${uiState.selectedPreset.label})")
                }
            }

            if (uiState.results.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveCsvClick,
                        enabled = !uiState.isRecording,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("benchmark_save_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save CSV")
                    }
                    OutlinedButton(
                        onClick = onShareCsvClick,
                        enabled = !uiState.isRecording,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("benchmark_share_csv_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share CSV")
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onClearResults,
                    enabled = !uiState.isRecording,
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("benchmark_clear_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear Session")
                }
            }
        }
    }
}

@Composable
private fun BenchmarkResultCard(
    result: BenchmarkConfigResult,
    isFastestStable: Boolean
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isFastestStable) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isFastestStable) 1.5.dp else 1.dp,
            color = if (isFastestStable) MaterialTheme.colorScheme.primary else turbo.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("benchmark_result_${result.preset.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = result.preset.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${result.networkType} • ${result.transportAlgorithm.label} • ${result.durationSeconds}s (${result.sampleCount} samples)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isFastestStable) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = "FASTEST STABLE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (!result.settingsMatchedPreset || result.networkChangedDuringRun) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = buildString {
                        if (!result.settingsMatchedPreset) {
                            append("Recorded while engine was set to ${result.activeEngineConfigLabel}. ")
                        }
                        if (result.networkChangedDuringRun) {
                            append("Network changed during run.")
                        }
                    }.trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ResultMiniStat("15s Avg", Formatters.formatSpeed(result.avgRolling15sDownloadSpeedBytesPerSec))
                ResultMiniStat("Peak", Formatters.formatSpeed(result.peakDownloadSpeedBytesPerSec))
                ResultMiniStat("Avg/Peer", Formatters.formatSpeed(result.avgThroughputPerPeerBytesPerSec))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ResultMiniStat(
                    "Peers (U/S)",
                    String.format(
                        Locale.US,
                        "%.1f (%.1f/%.1f)",
                        result.avgConnectedPeers,
                        result.avgUsefulPeers,
                        result.avgStalledPeers
                    )
                )
                ResultMiniStat(
                    "RTT / T.O.",
                    "${if (result.avgPeerRttMs > 0) "${result.avgPeerRttMs}ms" else "--"} / ${result.maxRequestTimeouts}"
                )
                ResultMiniStat(
                    "Disk / CPU",
                    "${Formatters.formatSpeed(result.avgDiskWriteBytesPerSec)} • ${String.format(Locale.US, "%.1f%%", result.avgAppCpuPercent)}"
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Torrent: ${result.torrentName} • Progress ${result.startProgressPercent}% -> ${result.endProgressPercent}% • Mem ${String.format(Locale.US, "%.1f", result.avgAppMemoryMb)} MB • Pending Disk ${Formatters.formatBytes(result.maxPendingDiskQueueBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ResultMiniStat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = MonoMetricsFont,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

private fun formatKbps(kbps: Int): String {
    return if (kbps >= 1000) {
        String.format(Locale.US, "%.1f Mbps", kbps / 1000f)
    } else {
        "$kbps Kbps"
    }
}
