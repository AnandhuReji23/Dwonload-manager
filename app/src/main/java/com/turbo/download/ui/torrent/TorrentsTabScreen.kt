package com.turbo.download.ui.torrent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentStatus
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

enum class TorrentFilterTab(val label: String) {
    ALL("All"),
    DOWNLOADING("Downloading"),
    QUEUED("Queued"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    SEEDING("Seeding"),
    FAILED("Failed")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentsTabScreen(
    allTorrents: List<TorrentItem>,
    selectedTab: TorrentFilterTab,
    onSelectTab: (TorrentFilterTab) -> Unit,
    onAddTorrentClick: () -> Unit,
    onTorrentClick: (Long) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onStop: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRemove: (Long, Boolean) -> Unit,
    onSetPriority: (Long, DownloadPriority) -> Unit,
    onReorderQueued: (Long, Boolean) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    val turbo = LocalTurboColors.current

    var showCancelAllDialog by remember { mutableStateOf(false) }
    var torrentPendingDelete by remember { mutableStateOf<TorrentItem?>(null) }

    val filtered = remember(allTorrents, selectedTab) {
        when (selectedTab) {
            TorrentFilterTab.ALL -> allTorrents
            TorrentFilterTab.DOWNLOADING -> allTorrents.filter {
                it.status == TorrentStatus.DOWNLOADING ||
                    it.status == TorrentStatus.FETCHING_METADATA ||
                    it.status == TorrentStatus.CHECKING
            }
            TorrentFilterTab.QUEUED -> allTorrents.filter { it.status == TorrentStatus.QUEUED }
            TorrentFilterTab.PAUSED -> allTorrents.filter {
                it.status == TorrentStatus.PAUSED || it.status == TorrentStatus.STOPPED
            }
            TorrentFilterTab.COMPLETED -> allTorrents.filter { it.status == TorrentStatus.COMPLETED }
            TorrentFilterTab.SEEDING -> allTorrents.filter { it.status == TorrentStatus.SEEDING }
            TorrentFilterTab.FAILED -> allTorrents.filter { it.status == TorrentStatus.FAILED }
        }
    }

    val totalDownloadSpeed = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.downloadSpeedBytesPerSec }
    }
    val totalUploadSpeed = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.uploadSpeedBytesPerSec }
    }
    val seedingCount = remember(allTorrents) {
        allTorrents.count { it.status == TorrentStatus.SEEDING }
    }
    val totalConnectedPeers = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.connectedPeers }
    }
    val totalUsefulPeers = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.usefulActivePeers }
    }
    val totalStalledPeers = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.stalledPeers }
    }
    val avgPerPeerThroughput = remember(allTorrents, totalUsefulPeers) {
        if (totalUsefulPeers <= 0) {
            0L
        } else {
            val weightedSum = allTorrents.filter { it.status.isRunning }
                .sumOf { it.avgUsefulPeerSpeedBytesPerSec * it.usefulActivePeers }
            weightedSum / totalUsefulPeers
        }
    }
    val totalSeeders = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.seeders }
    }
    val totalLeechers = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.leechers }
    }
    val totalPeerFailures = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.peerConnectionFailures }
    }
    val totalAllocatedPeers = remember(allTorrents) {
        allTorrents.filter { it.status.isRunning }.sumOf { it.allocatedMaxPeers }
    }
    val hasAnyActive = remember(allTorrents) { allTorrents.any { it.status.isActive } }
    val hasAnyPausedOrFailed = remember(allTorrents) {
        allTorrents.any {
            it.status == TorrentStatus.PAUSED ||
                it.status == TorrentStatus.STOPPED ||
                it.status == TorrentStatus.FAILED
        }
    }

    val chunkedTorrents = remember(filtered, adaptive.downloadGridColumns) {
        filtered.chunked(adaptive.downloadGridColumns.coerceAtLeast(1))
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
                bottom = if (adaptive.showFloatingAddUrlFab) 96.dp else 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
        ) {
            // Header row (tablet/foldable gets single header CTA; phones get single Extended FAB in root)
            item(key = "torrents_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Torrents",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "High-speed BitTorrent engine • DHT, PEX, Magnet & .torrent",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onOpenDiagnostics,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("torrents_open_diagnostics_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Speed,
                                contentDescription = "Live Torrent Diagnostics",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Diagnostics")
                        }
                        if (adaptive.showHeaderAddUrlButton) {
                            Button(
                                onClick = onAddTorrentClick,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("header_add_torrent_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Torrent")
                            }
                        }
                    }
                }
            }

            // Live BitTorrent Telemetry Hero
            item(key = "torrents_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(turbo.heroStart, turbo.heroEnd)
                            )
                        )
                        .padding(18.dp)
                        .testTag("torrents_speed_hero")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "LIVE DOWNLOAD SPEED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = Formatters.formatSpeed(totalDownloadSpeed),
                                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = MonoMetricsFont),
                                    color = Color.White
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "UPLOAD SPEED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = Formatters.formatSpeed(totalUploadSpeed),
                                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoMetricsFont),
                                    color = turbo.heroAccent
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HeroMetricChip(label = "Peers", value = "$totalConnectedPeers/$totalAllocatedPeers")
                            HeroMetricChip(label = "Useful", value = totalUsefulPeers.toString())
                            HeroMetricChip(label = "Stalled", value = totalStalledPeers.toString())
                            HeroMetricChip(label = "Avg/Peer", value = Formatters.formatSpeed(avgPerPeerThroughput))
                            HeroMetricChip(label = "S/L", value = "$totalSeeders/$totalLeechers")
                            HeroMetricChip(label = "Failures", value = totalPeerFailures.toString())
                            if (seedingCount > 0) {
                                HeroMetricChip(label = "Seeding", value = seedingCount.toString())
                            }
                        }
                    }
                }
            }

            // Bulk Queue Actions
            if (allTorrents.isNotEmpty()) {
                item(key = "torrents_bulk_actions") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onPauseAll,
                            enabled = hasAnyActive,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("torrents_pause_all")
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause All")
                        }
                        OutlinedButton(
                            onClick = onResumeAll,
                            enabled = hasAnyPausedOrFailed,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("torrents_resume_all")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume All")
                        }
                        if (hasAnyActive) {
                            TextButton(
                                onClick = { showCancelAllDialog = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = turbo.danger),
                                modifier = Modifier.testTag("torrents_cancel_all")
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop All")
                            }
                        }
                    }
                }
            }

            // Category Filter Tabs (7 categories: All, Downloading, Queued, Paused, Completed, Seeding, Failed)
            item(key = "torrents_filter_tabs") {
                if (adaptive.useScrollableCategoryTabs) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(TorrentFilterTab.entries, key = { it.name }) { tab ->
                            TorrentCategoryChip(
                                tab = tab,
                                selected = selectedTab == tab,
                                count = countForTorrentTab(allTorrents, tab),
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
                        TorrentFilterTab.entries.forEach { tab ->
                            TorrentCategoryChip(
                                tab = tab,
                                selected = selectedTab == tab,
                                count = countForTorrentTab(allTorrents, tab),
                                onClick = { onSelectTab(tab) }
                            )
                        }
                    }
                }
            }

            // Empty State or Responsive Cards
            if (filtered.isEmpty()) {
                item(key = "torrents_empty") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, turbo.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("torrents_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Hub,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                            Text(
                                text = if (selectedTab == TorrentFilterTab.ALL) {
                                    "No torrents yet"
                                } else {
                                    "No ${selectedTab.label.lowercase()} torrents"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Open a .torrent file from Chrome, Firefox, Telegram, WhatsApp, or Files, or tap Add Torrent to paste a magnet link.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onAddTorrentClick,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("torrents_empty_add_btn")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add .torrent or Magnet")
                            }
                        }
                    }
                }
            } else {
                items(
                    items = chunkedTorrents,
                    key = { row -> row.joinToString("_") { it.id.toString() } }
                ) { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing),
                        verticalAlignment = Alignment.Top
                    ) {
                        rowItems.forEach { torrent ->
                            TorrentCard(
                                item = torrent,
                                onClick = { onTorrentClick(torrent.id) },
                                onPause = { onPause(torrent.id) },
                                onResume = { onResume(torrent.id) },
                                onStop = { onStop(torrent.id) },
                                onRetry = { onRetry(torrent.id) },
                                onRemoveOnly = { onRemove(torrent.id, false) },
                                onRequestDeleteWithFiles = { torrentPendingDelete = torrent },
                                onSetPriority = { p -> onSetPriority(torrent.id, p) },
                                onReorderQueued = { up -> onReorderQueued(torrent.id, up) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(adaptive.downloadGridColumns - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showCancelAllDialog) {
        AlertDialog(
            onDismissRequest = { showCancelAllDialog = false },
            title = { Text("Stop all active torrents?") },
            text = { Text("Active and queued torrents will be stopped. Already downloaded pieces will remain safely on disk.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelAllDialog = false
                        onCancelAll()
                    }
                ) {
                    Text("Stop All", color = turbo.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelAllDialog = false }) {
                    Text("Keep Running")
                }
            }
        )
    }

    val deleteTarget = torrentPendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { torrentPendingDelete = null },
            title = { Text("Delete torrent and files?") },
            text = {
                Text("Remove \"${deleteTarget.name}\" and permanently delete its downloaded data from storage?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        torrentPendingDelete = null
                        onRemove(deleteTarget.id, true)
                    }
                ) {
                    Text("Delete Files", color = turbo.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { torrentPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TorrentCard(
    item: TorrentItem,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onRemoveOnly: () -> Unit,
    onRequestDeleteWithFiles: () -> Unit,
    onSetPriority: (DownloadPriority) -> Unit,
    onReorderQueued: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val (badgeBg, badgeFg) = when (item.status) {
        TorrentStatus.DOWNLOADING -> turbo.infoContainer to turbo.info
        TorrentStatus.SEEDING, TorrentStatus.COMPLETED -> turbo.successContainer to turbo.success
        TorrentStatus.PAUSED, TorrentStatus.QUEUED, TorrentStatus.FETCHING_METADATA, TorrentStatus.CHECKING ->
            turbo.warningContainer to turbo.warning
        TorrentStatus.FAILED, TorrentStatus.STOPPED -> turbo.dangerContainer to turbo.danger
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("torrent_card_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Icon, Name, Status & Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(9.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = item.status.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (item.priority != DownloadPriority.NORMAL) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${item.priority.label} Priority",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (item.sequentialDownload) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "SEQ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("torrent_menu_${item.id}")
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Torrent options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Details & Files") },
                            leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onClick()
                            }
                        )
                        if (item.status.isActive) {
                            DropdownMenuItem(
                                text = { Text("Stop Torrent") },
                                leadingIcon = { Icon(Icons.Filled.Stop, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onStop()
                                }
                            )
                        }
                        if (item.status == TorrentStatus.QUEUED) {
                            DropdownMenuItem(
                                text = { Text("Move Up in Queue") },
                                leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onReorderQueued(true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Move Down in Queue") },
                                leadingIcon = { Icon(Icons.Filled.ArrowDownward, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onReorderQueued(false)
                                }
                            )
                        }
                        HorizontalDivider()
                        DownloadPriority.entries.forEach { p ->
                            DropdownMenuItem(
                                text = { Text("Set Priority: ${p.label}") },
                                onClick = {
                                    menuExpanded = false
                                    onSetPriority(p)
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Remove from List") },
                            leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRemoveOnly()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Torrent & Files", color = turbo.danger) },
                            leadingIcon = {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = turbo.danger)
                            },
                            onClick = {
                                menuExpanded = false
                                onRequestDeleteWithFiles()
                            }
                        )
                    }
                }
            }

            // Progress Bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.status == TorrentStatus.FETCHING_METADATA || item.status == TorrentStatus.CHECKING) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(99.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { item.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(99.dp))
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${Formatters.formatBytes(item.downloadedBytes)} / ${
                            if (item.effectiveTotalBytes > 0L) Formatters.formatBytes(item.effectiveTotalBytes) else "Pending"
                        } (${item.progressPercent}%)",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (item.status == TorrentStatus.DOWNLOADING) {
                            "ETA ${Formatters.formatEta(item.etaSeconds)}"
                        } else {
                            "Up ${Formatters.formatBytes(item.uploadedBytes)}"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Real Swarm & Speed Metrics Row (NO peer-allocation sliders/controls here!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "↓ ${Formatters.formatSpeed(item.downloadSpeedBytesPerSec)}  •  ↑ ${Formatters.formatSpeed(item.uploadSpeedBytesPerSec)}  •  ${Formatters.formatSpeed(item.avgUsefulPeerSpeedBytesPerSec)}/peer",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Peers ${item.connectedPeers}/${item.allocatedMaxPeers}  •  Useful ${item.usefulActivePeers}  •  Stalled ${item.stalledPeers}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Seeders ${item.seeders}  •  Leechers ${item.leechers}  •  Failures ${item.peerConnectionFailures}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Primary lifecycle action button
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (item.status) {
                        TorrentStatus.DOWNLOADING,
                        TorrentStatus.SEEDING,
                        TorrentStatus.FETCHING_METADATA,
                        TorrentStatus.CHECKING,
                        TorrentStatus.QUEUED -> {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier.testTag("torrent_pause_${item.id}")
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = "Pause torrent")
                            }
                        }
                        TorrentStatus.PAUSED,
                        TorrentStatus.STOPPED -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.testTag("torrent_resume_${item.id}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Resume torrent")
                            }
                        }
                        TorrentStatus.FAILED -> {
                            IconButton(
                                onClick = onRetry,
                                modifier = Modifier.testTag("torrent_retry_${item.id}")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Retry torrent")
                            }
                        }
                        TorrentStatus.COMPLETED -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.testTag("torrent_seed_${item.id}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Seed torrent")
                            }
                        }
                    }
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Surface(
                    color = turbo.dangerContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = turbo.danger,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTorrentOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSubmitMagnetOrUrl: (String) -> Unit,
    onPickTorrentFile: () -> Unit
) {
    if (!visible) return
    val adaptive = LocalTurboAdaptiveSpec.current

    if (adaptive.useBottomSheetForAddUrl) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            AddTorrentOverlayBody(
                onDismiss = onDismiss,
                onSubmitMagnetOrUrl = onSubmitMagnetOrUrl,
                onPickTorrentFile = onPickTorrentFile
            )
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .widthIn(max = 560.dp)
            ) {
                AddTorrentOverlayBody(
                    onDismiss = onDismiss,
                    onSubmitMagnetOrUrl = onSubmitMagnetOrUrl,
                    onPickTorrentFile = onPickTorrentFile
                )
            }
        }
    }
}

@Composable
private fun AddTorrentOverlayBody(
    onDismiss: () -> Unit,
    onSubmitMagnetOrUrl: (String) -> Unit,
    onPickTorrentFile: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var inputText by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Add Torrent", style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Close add torrent dialog")
            }
        }

        // Open .torrent file from device via SAF
        OutlinedButton(
            onClick = {
                onDismiss()
                onPickTorrentFile()
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("add_torrent_pick_file")
        ) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Open .torrent File from Device")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f))
            Text(
                text = "OR MAGNET / .TORRENT URL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(modifier = Modifier.weight(1f))
        }

        OutlinedTextField(
            value = inputText,
            onValueChange = {
                inputText = it
                localError = null
            },
            label = { Text("Magnet link or .torrent URL") },
            placeholder = { Text("magnet:?xt=urn:btih:...") },
            leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
            trailingIcon = {
                IconButton(
                    onClick = {
                        clipboard.getText()?.text?.let {
                            inputText = it.trim()
                            localError = null
                        }
                    }
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste magnet link")
                }
            },
            isError = localError != null,
            supportingText = localError?.let { err -> { Text(err) } },
            maxLines = 4,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("add_torrent_magnet_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Cancel")
            }
            Button(
                onClick = {
                    val trimmed = inputText.trim()
                    if (trimmed.isBlank()) {
                        localError = "Paste a valid magnet:? link or .torrent URL."
                    } else if (!trimmed.startsWith("magnet:", ignoreCase = true) &&
                        !trimmed.startsWith("http://", ignoreCase = true) &&
                        !trimmed.startsWith("https://", ignoreCase = true)
                    ) {
                        localError = "Enter a magnet:? link or direct HTTP/HTTPS .torrent URL."
                    } else {
                        onSubmitMagnetOrUrl(trimmed)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("add_torrent_continue")
            ) {
                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Review Torrent")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun HeroMetricChip(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White.copy(alpha = 0.14f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = MonoMetricsFont,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
        }
    }
}

@Composable
private fun TorrentCategoryChip(
    tab: TorrentFilterTab,
    selected: Boolean,
    count: Int,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text("${tab.label} ($count)")
        },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier.testTag("torrent_tab_${tab.name.lowercase()}")
    )
}

private fun countForTorrentTab(all: List<TorrentItem>, tab: TorrentFilterTab): Int {
    return when (tab) {
        TorrentFilterTab.ALL -> all.size
        TorrentFilterTab.DOWNLOADING -> all.count {
            it.status == TorrentStatus.DOWNLOADING ||
                it.status == TorrentStatus.FETCHING_METADATA ||
                it.status == TorrentStatus.CHECKING
        }
        TorrentFilterTab.QUEUED -> all.count { it.status == TorrentStatus.QUEUED }
        TorrentFilterTab.PAUSED -> all.count {
            it.status == TorrentStatus.PAUSED || it.status == TorrentStatus.STOPPED
        }
        TorrentFilterTab.COMPLETED -> all.count { it.status == TorrentStatus.COMPLETED }
        TorrentFilterTab.SEEDING -> all.count { it.status == TorrentStatus.SEEDING }
        TorrentFilterTab.FAILED -> all.count { it.status == TorrentStatus.FAILED }
    }
}
