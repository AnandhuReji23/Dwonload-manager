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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageHealth
import com.turbo.download.storage.StoragePermissionStatus
import com.turbo.download.torrent.model.ParsedTorrentMetadata
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

data class TorrentConfirmationUiState(
    val isLoadingMetadata: Boolean = false,
    val isFetchingMagnet: Boolean = false,
    val metadata: ParsedTorrentMetadata? = null,
    val selectedFileIndices: Set<Int> = emptySet(),
    val destination: DownloadLocationConfig = DownloadLocationConfig.default(),
    val destinationHealth: StorageHealth = StorageHealth(
        isAvailable = true,
        permissionStatus = StoragePermissionStatus.NOT_REQUIRED,
        availableBytes = null,
        statusLabel = "Available",
        detailMessage = "Ready to save in Internal Storage / Download"
    ),
    val hasExistingConflict: Boolean = false,
    val priority: DownloadPriority = DownloadPriority.NORMAL,
    val sequentialDownload: Boolean = false,
    val sourceApp: String = "External App",
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false
) {
    val selectedSizeBytes: Long
        get() {
            val meta = metadata ?: return 0L
            if (meta.files.isEmpty()) return meta.totalSizeBytes
            return meta.files
                .filter { it.index in selectedFileIndices }
                .sumOf { it.sizeBytes }
        }

    val selectedFileCount: Int
        get() {
            val meta = metadata ?: return 0
            if (meta.files.isEmpty()) return 0
            return meta.files.count { it.index in selectedFileIndices }
        }

    val canConfirm: Boolean
        get() {
            val meta = metadata ?: return false
            val hasFileSelection = meta.files.isEmpty() || selectedFileIndices.isNotEmpty()
            return !isLoadingMetadata && !isSubmitting && destinationHealth.isAvailable && hasFileSelection
        }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TorrentConfirmationScreen(
    state: TorrentConfirmationUiState,
    onToggleFileSelection: (Int) -> Unit,
    onSelectAllFiles: (Boolean) -> Unit,
    onFetchMagnetMetadata: () -> Unit,
    onChangeLocation: () -> Unit,
    onUseDefaultLocation: () -> Unit,
    onPriorityChange: (DownloadPriority) -> Unit,
    onSequentialChange: (Boolean) -> Unit,
    onConfirmAdd: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    val turbo = LocalTurboColors.current
    val metadata = state.metadata

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Confirm Torrent Download") },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("torrent_confirm_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Cancel and go back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = adaptive.maxContentWidth)
                            .padding(horizontal = adaptive.horizontalPadding, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("torrent_confirm_cancel")
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = onConfirmAdd,
                            enabled = state.canConfirm,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("torrent_confirm_add")
                        ) {
                            if (state.isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Adding...")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Add to Downloads")
                            }
                        }
                    }
                }
            }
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
                // Source & Notice banner
                item(key = "source_banner") {
                    Surface(
                        color = turbo.infoContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Hub,
                                contentDescription = null,
                                tint = turbo.info
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Opened from ${state.sourceApp}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = turbo.info
                                )
                                Text(
                                    text = "Review files, trackers, and destination before downloading. Nothing starts automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Loading state
                if (state.isLoadingMetadata) {
                    item(key = "loading_card") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, turbo.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                                Column {
                                    Text("Inspecting torrent metadata...", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Validating info hash, file structure, and tracker list.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Error banner
                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "error_card") {
                        Surface(
                            color = turbo.dangerContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("torrent_confirm_error")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = turbo.danger
                                )
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = turbo.danger
                                )
                            }
                        }
                    }
                }

                if (metadata != null) {
                    // 1. Torrent Summary Card
                    item(key = "summary_card") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, turbo.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("torrent_confirm_summary")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = metadata.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    InfoPill(
                                        label = if (metadata.files.isEmpty()) {
                                            "Size: ${if (metadata.totalSizeBytes > 0L) Formatters.formatBytes(metadata.totalSizeBytes) else "Pending metadata"}"
                                        } else {
                                            "Selected: ${Formatters.formatBytes(state.selectedSizeBytes)} / ${Formatters.formatBytes(metadata.totalSizeBytes)}"
                                        }
                                    )
                                    InfoPill(
                                        label = if (metadata.files.isEmpty()) {
                                            "Magnet Link"
                                        } else {
                                            "${state.selectedFileCount} of ${metadata.files.size} file(s)"
                                        }
                                    )
                                    InfoPill(label = "${metadata.trackers.size} tracker(s)")
                                    if (metadata.knownSeeders != null || metadata.knownPeers != null) {
                                        InfoPill(
                                            label = "Seeders: ${metadata.knownSeeders ?: 0} • Peers: ${metadata.knownPeers ?: 0}"
                                        )
                                    }
                                }

                                Text(
                                    text = "SHA-1 Info Hash: ${metadata.infoHash}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (metadata.isMagnetPendingMetadata) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "File list will resolve from DHT/peers, or fetch now before adding.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        OutlinedButton(
                                            onClick = onFetchMagnetMetadata,
                                            enabled = !state.isFetchingMagnet,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("torrent_confirm_fetch_magnet")
                                        ) {
                                            if (state.isFetchingMagnet) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(15.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Fetching...")
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Outlined.Refresh,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Fetch File List")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Existing-file overwrite warning
                    if (state.hasExistingConflict) {
                        item(key = "conflict_warning") {
                            Surface(
                                color = turbo.warningContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("torrent_confirm_conflict_warning")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = turbo.warning
                                    )
                                    Column {
                                        Text(
                                            text = "Item with the same name already exists",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = turbo.warning
                                        )
                                        Text(
                                            text = "Turbo Download Manager will auto-rename exported files to prevent accidental overwriting.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. Destination Folder Card
                    item(key = "destination_card") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (state.destinationHealth.isAvailable) turbo.cardBorder else turbo.danger
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text("Destination Folder", style = MaterialTheme.typography.titleMedium)
                                    }
                                    if (state.destinationHealth.availableBytes != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Storage,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = "${Formatters.formatBytes(state.destinationHealth.availableBytes)} free",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = if (metadata.isMultiFile) {
                                        "${state.destination.locationPath} / ${metadata.name}"
                                    } else {
                                        state.destination.locationPath
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoMetricsFont),
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                if (!state.destinationHealth.isAvailable) {
                                    Text(
                                        text = state.destinationHealth.detailMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = turbo.danger
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = onChangeLocation,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("torrent_confirm_change_folder")
                                    ) {
                                        Text("Change Folder")
                                    }
                                    if (!state.destination.isDefault) {
                                        TextButton(
                                            onClick = onUseDefaultLocation,
                                            modifier = Modifier.testTag("torrent_confirm_default_folder")
                                        ) {
                                            Text("Use Default")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Download Options Card (Priority & Sequential — NO peer allocation controls here!)
                    item(key = "options_card") {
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
                                Text("Queue & Transfer Options", style = MaterialTheme.typography.titleMedium)

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Priority:",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    DownloadPriority.entries.forEach { priority ->
                                        FilterChip(
                                            selected = state.priority == priority,
                                            onClick = { onPriorityChange(priority) },
                                            label = { Text(priority.label) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                            ),
                                            modifier = Modifier.testTag("torrent_confirm_priority_${priority.name.lowercase()}")
                                        )
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Sequential Download", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Download pieces in file order (useful for media preview)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = state.sequentialDownload,
                                        onCheckedChange = onSequentialChange,
                                        modifier = Modifier.testTag("torrent_confirm_sequential")
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Peer connections follow your BitTorrent Connection Settings (Auto or Manual in Settings).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 5. File Selection Section
                    if (metadata.files.isNotEmpty()) {
                        item(key = "files_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Files (${state.selectedFileCount}/${metadata.files.size})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = { onSelectAllFiles(true) },
                                        modifier = Modifier.testTag("torrent_confirm_select_all")
                                    ) {
                                        Text("Select All")
                                    }
                                    TextButton(
                                        onClick = { onSelectAllFiles(false) },
                                        modifier = Modifier.testTag("torrent_confirm_deselect_all")
                                    ) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }

                        items(metadata.files, key = { it.index }) { entry ->
                            val isSelected = entry.index in state.selectedFileIndices
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else turbo.cardBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleFileSelection(entry.index) }
                                    .testTag("torrent_confirm_file_${entry.index}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { onToggleFileSelection(entry.index) }
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.relativePath,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = Formatters.formatBytes(entry.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. Trackers Card
                    if (metadata.trackers.isNotEmpty()) {
                        item(key = "trackers_card") {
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
                                        Text(
                                            text = "Trackers (${metadata.trackers.size})",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                    metadata.trackers.take(8).forEach { tracker ->
                                        Text(
                                            text = tracker,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (metadata.trackers.size > 8) {
                                        Text(
                                            text = "+ ${metadata.trackers.size - 8} more tracker(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun InfoPill(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
