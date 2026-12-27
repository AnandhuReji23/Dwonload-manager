package com.turbo.download.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.torrent.model.TorrentSettings
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BitTorrentConnectionSettingsCard(
    torrentSettings: TorrentSettings,
    onSetPeerMode: (TorrentPeerMode) -> Unit,
    onSetManualPeerCount: (Int) -> Unit,
    onSetMaxActiveTorrents: (Int) -> Unit,
    onSetGlobalPeerLimit: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_section_bittorrent_connections")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Hub,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "BitTorrent Connection Settings",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Text(
                text = "Peer allocation is managed independently from HTTP/HTTPS thread connections.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TorrentModeSelectionRow(
                title = "Automatic / Dynamic (Recommended)",
                subtitle = "Dynamically adjusts peer connections per torrent based on swarm seeders, throughput, network quality, device memory, and active torrents.",
                selected = torrentSettings.peerMode == TorrentPeerMode.AUTO,
                onClick = { onSetPeerMode(TorrentPeerMode.AUTO) },
                tag = "settings_torrent_mode_auto"
            )

            TorrentModeSelectionRow(
                title = "Manual Peer Allocation",
                subtitle = "Set a fixed maximum peer connection cap per torrent (5 to 36 peers max).",
                selected = torrentSettings.peerMode == TorrentPeerMode.MANUAL,
                onClick = { onSetPeerMode(TorrentPeerMode.MANUAL) },
                tag = "settings_torrent_mode_manual"
            )

            AnimatedVisibility(visible = torrentSettings.peerMode == TorrentPeerMode.MANUAL) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "Maximum Peers per Torrent (Max 36)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TorrentPeerLimits.SUPPORTED_MANUAL_PEER_COUNTS.forEach { count ->
                            FilterChip(
                                selected = torrentSettings.manualMaxPeersPerTorrent == count,
                                onClick = { onSetManualPeerCount(count) },
                                label = {
                                    Text(
                                        text = "$count peers",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("torrent_manual_peers_$count")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Maximum Active Torrents (1..5, default 3)
            Text(
                text = "Maximum Active Torrents (${torrentSettings.maxActiveTorrents} of 5 max; default 3)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (TorrentPeerLimits.MIN_ACTIVE_TORRENTS..TorrentPeerLimits.MAX_ACTIVE_TORRENTS).forEach { count ->
                    FilterChip(
                        selected = torrentSettings.maxActiveTorrents == count,
                        onClick = { onSetMaxActiveTorrents(count) },
                        label = {
                            Text(
                                text = if (count == TorrentPeerLimits.DEFAULT_ACTIVE_TORRENTS) "$count (Default)" else "$count",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont)
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("torrent_max_active_$count")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Independent Global Peer Limit (20..150, default 50)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Global Peer Limit (All Torrents)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${torrentSettings.globalPeerLimit} peers",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("torrent_global_peer_value")
                )
            }

            Slider(
                value = torrentSettings.globalPeerLimit.toFloat(),
                onValueChange = { onSetGlobalPeerLimit(it.roundToInt()) },
                valueRange = TorrentPeerLimits.MIN_GLOBAL_PEER_LIMIT.toFloat()..TorrentPeerLimits.MAX_GLOBAL_PEER_LIMIT.toFloat(),
                steps = 25,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("torrent_global_peer_slider")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(20, 50, 80, 100, 150).forEach { preset ->
                    FilterChip(
                        selected = torrentSettings.globalPeerLimit == preset,
                        onClick = { onSetGlobalPeerLimit(preset) },
                        label = {
                            Text(
                                text = if (preset == 50) "50 (Default)" else "$preset",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont)
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("torrent_global_peer_preset_$preset")
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Both per-torrent and global peer limits are enforced independently across all active torrents to protect battery, RAM, and router stability.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentSpeedBehaviorSettingsCard(
    torrentSettings: TorrentSettings,
    onSetDownloadSpeedLimit: (Long) -> Unit,
    onSetUploadSpeedLimit: (Long) -> Unit,
    onSetSeedingEnabled: (Boolean) -> Unit,
    onSetPauseSeedingAfterComplete: (Boolean) -> Unit,
    onSetSequentialDefault: (Boolean) -> Unit,
    onSetDefaultPriority: (DownloadPriority) -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    var showCustomDownloadDialog by remember { mutableStateOf(false) }
    var showCustomUploadDialog by remember { mutableStateOf(false) }

    val downloadPresets = listOf(
        0L to "Unlimited",
        512L * 1024L to "512 KB/s",
        1024L * 1024L to "1 MB/s",
        2L * 1024L * 1024L to "2 MB/s",
        5L * 1024L * 1024L to "5 MB/s",
        10L * 1024L * 1024L to "10 MB/s"
    )
    val uploadPresets = listOf(
        0L to "Unlimited",
        128L * 1024L to "128 KB/s",
        512L * 1024L to "512 KB/s",
        1024L * 1024L to "1 MB/s",
        2L * 1024L * 1024L to "2 MB/s"
    )

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_section_torrent_speed")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Torrent Speed & Behavior",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Download Speed Limit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Download Speed Limit", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = formatLimit(torrentSettings.downloadSpeedLimitBytesPerSec),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                downloadPresets.forEach { (bps, label) ->
                    FilterChip(
                        selected = torrentSettings.downloadSpeedLimitBytesPerSec == bps,
                        onClick = { onSetDownloadSpeedLimit(bps) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
                OutlinedButton(
                    onClick = { showCustomDownloadDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("torrent_custom_dl_limit")
                ) {
                    Text("Custom")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Upload Speed Limit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Upload Speed Limit", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = formatLimit(torrentSettings.uploadSpeedLimitBytesPerSec),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uploadPresets.forEach { (bps, label) ->
                    FilterChip(
                        selected = torrentSettings.uploadSpeedLimitBytesPerSec == bps,
                        onClick = { onSetUploadSpeedLimit(bps) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
                OutlinedButton(
                    onClick = { showCustomUploadDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("torrent_custom_ul_limit")
                ) {
                    Text("Custom")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            TorrentSwitchRow(
                title = "Enable Seeding",
                subtitle = "Allow uploading completed pieces back to the swarm",
                checked = torrentSettings.seedingEnabled,
                onCheckedChange = onSetSeedingEnabled,
                tag = "settings_torrent_seeding_switch"
            )

            TorrentSwitchRow(
                title = "Pause Seeding After Completion",
                subtitle = "Automatically stop seeding once a torrent reaches 100%",
                checked = torrentSettings.pauseSeedingAfterCompletion,
                onCheckedChange = onSetPauseSeedingAfterComplete,
                tag = "settings_torrent_pause_seed_switch"
            )

            TorrentSwitchRow(
                title = "Default Sequential Download",
                subtitle = "Enable sequential piece order by default for new torrents",
                checked = torrentSettings.sequentialDownloadDefault,
                onCheckedChange = onSetSequentialDefault,
                tag = "settings_torrent_sequential_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text("Default Torrent Priority", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadPriority.entries.forEach { priority ->
                    FilterChip(
                        selected = torrentSettings.defaultPriority == priority,
                        onClick = { onSetDefaultPriority(priority) },
                        label = { Text(priority.label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("settings_torrent_priority_${priority.name.lowercase()}")
                    )
                }
            }
        }
    }

    if (showCustomDownloadDialog) {
        CustomSpeedLimitDialog(
            title = "Custom Download Speed Limit",
            currentBytesPerSec = torrentSettings.downloadSpeedLimitBytesPerSec,
            onDismiss = { showCustomDownloadDialog = false },
            onApply = { bps ->
                showCustomDownloadDialog = false
                onSetDownloadSpeedLimit(bps)
            }
        )
    }

    if (showCustomUploadDialog) {
        CustomSpeedLimitDialog(
            title = "Custom Upload Speed Limit",
            currentBytesPerSec = torrentSettings.uploadSpeedLimitBytesPerSec,
            onDismiss = { showCustomUploadDialog = false },
            onApply = { bps ->
                showCustomUploadDialog = false
                onSetUploadSpeedLimit(bps)
            }
        )
    }
}

@Composable
private fun CustomSpeedLimitDialog(
    title: String,
    currentBytesPerSec: Long,
    onDismiss: () -> Unit,
    onApply: (Long) -> Unit
) {
    var useMb by remember { mutableStateOf(currentBytesPerSec >= 1024L * 1024L) }
    var inputText by remember {
        mutableStateOf(
            when {
                currentBytesPerSec <= 0L -> ""
                useMb -> (currentBytesPerSec / (1024L * 1024L)).toString()
                else -> (currentBytesPerSec / 1024L).toString()
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter 0 or leave blank for Unlimited.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { text -> inputText = text.filter { it.isDigit() } },
                    label = { Text(if (useMb) "Speed (MB/s)" else "Speed (KB/s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useMb,
                        onClick = { useMb = false },
                        label = { Text("KB/s") }
                    )
                    FilterChip(
                        selected = useMb,
                        onClick = { useMb = true },
                        label = { Text("MB/s") }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val value = inputText.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val bytes = if (useMb) value * 1024L * 1024L else value * 1024L
                    onApply(bytes)
                }
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun TorrentSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun TorrentModeSelectionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatLimit(bytesPerSec: Long): String {
    return if (bytesPerSec <= 0L) "Unlimited" else Formatters.formatSpeed(bytesPerSec)
}
