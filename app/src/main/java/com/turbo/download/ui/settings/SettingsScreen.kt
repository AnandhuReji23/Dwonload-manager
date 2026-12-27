package com.turbo.download.ui.settings

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.AppThemeMode
import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@Composable
fun SettingsScreen(
    settings: AppSettings,
    storageUiState: StorageSettingsUiState,
    hasNotificationPermission: Boolean,
    onSetConnectionMode: (ConnectionMode) -> Unit,
    onSetManualConnectionCount: (Int) -> Unit,
    onSetMaxActiveDownloads: (Int) -> Unit,
    onSetPreferredVideoQuality: (String) -> Unit = {},
    onSetPreferredAudioFormat: (String) -> Unit = {},
    onSetWifiOnly: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onPickDownloadFolder: () -> Unit,
    onResetDownloadFolder: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetTorrentPeerMode: (TorrentPeerMode) -> Unit = {},
    onSetTorrentManualPeerCount: (Int) -> Unit = {},
    onSetTorrentMaxActive: (Int) -> Unit = {},
    onSetTorrentGlobalPeerLimit: (Int) -> Unit = {},
    onSetTorrentDownloadSpeedLimit: (Long) -> Unit = {},
    onSetTorrentUploadSpeedLimit: (Long) -> Unit = {},
    onSetTorrentSeedingEnabled: (Boolean) -> Unit = {},
    onSetTorrentPauseSeedingAfterComplete: (Boolean) -> Unit = {},
    onSetTorrentSequentialDefault: (Boolean) -> Unit = {},
    onSetTorrentDefaultPriority: (DownloadPriority) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current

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
                bottom = if (adaptive.isCompactPhone) 96.dp else 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
        ) {
            item(key = "settings_title") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Download behavior, connection allocation, queue, storage, media, and appearance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (adaptive.settingsColumns >= 2) {
                // Balanced 2-column tablet layout keeping HTTP and BitTorrent settings clearly separated
                item(key = "settings_pair_1") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                        ) {
                            DownloadSettingsSectionCard(
                                settings = settings,
                                hasNotificationPermission = hasNotificationPermission,
                                onSetWifiOnly = onSetWifiOnly,
                                onSetNotificationsEnabled = onSetNotificationsEnabled,
                                onRequestNotificationPermission = onRequestNotificationPermission
                            )
                            ConnectionSettingsSectionCard(
                                settings = settings,
                                onSetConnectionMode = onSetConnectionMode,
                                onSetManualConnectionCount = onSetManualConnectionCount
                            )
                            QueueSettingsSectionCard(
                                settings = settings,
                                onSetMaxActiveDownloads = onSetMaxActiveDownloads
                            )
                            MediaSettingsSectionCard(
                                settings = settings,
                                onSetPreferredVideoQuality = onSetPreferredVideoQuality,
                                onSetPreferredAudioFormat = onSetPreferredAudioFormat
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                        ) {
                            BitTorrentConnectionSettingsCard(
                                torrentSettings = settings.torrentSettings,
                                onSetPeerMode = onSetTorrentPeerMode,
                                onSetManualPeerCount = onSetTorrentManualPeerCount,
                                onSetMaxActiveTorrents = onSetTorrentMaxActive,
                                onSetGlobalPeerLimit = onSetTorrentGlobalPeerLimit
                            )
                            TorrentSpeedBehaviorSettingsCard(
                                torrentSettings = settings.torrentSettings,
                                onSetDownloadSpeedLimit = onSetTorrentDownloadSpeedLimit,
                                onSetUploadSpeedLimit = onSetTorrentUploadSpeedLimit,
                                onSetSeedingEnabled = onSetTorrentSeedingEnabled,
                                onSetPauseSeedingAfterComplete = onSetTorrentPauseSeedingAfterComplete,
                                onSetSequentialDefault = onSetTorrentSequentialDefault,
                                onSetDefaultPriority = onSetTorrentDefaultPriority
                            )
                            StorageSettingsSectionCard(
                                storageUiState = storageUiState,
                                onPickDownloadFolder = onPickDownloadFolder,
                                onResetDownloadFolder = onResetDownloadFolder
                            )
                            AppearanceSectionCard(
                                settings = settings,
                                onSetThemeMode = onSetThemeMode
                            )
                            AboutSectionCard()
                        }
                    }
                }
            } else {
                // 1. Download Settings
                item(key = "download_settings") {
                    DownloadSettingsSectionCard(
                        settings = settings,
                        hasNotificationPermission = hasNotificationPermission,
                        onSetWifiOnly = onSetWifiOnly,
                        onSetNotificationsEnabled = onSetNotificationsEnabled,
                        onRequestNotificationPermission = onRequestNotificationPermission
                    )
                }

                // 2. HTTP Connection Settings (EXCLUSIVELY HERE: Dynamic vs Manual 1..32)
                item(key = "connection_settings") {
                    ConnectionSettingsSectionCard(
                        settings = settings,
                        onSetConnectionMode = onSetConnectionMode,
                        onSetManualConnectionCount = onSetManualConnectionCount
                    )
                }

                // 3. BitTorrent Connection Settings (EXCLUSIVELY HERE: Auto vs Manual 5..36 + Global 20..150)
                item(key = "bittorrent_connection_settings") {
                    BitTorrentConnectionSettingsCard(
                        torrentSettings = settings.torrentSettings,
                        onSetPeerMode = onSetTorrentPeerMode,
                        onSetManualPeerCount = onSetTorrentManualPeerCount,
                        onSetMaxActiveTorrents = onSetTorrentMaxActive,
                        onSetGlobalPeerLimit = onSetTorrentGlobalPeerLimit
                    )
                }

                // 4. Torrent Speed & Behavior Settings
                item(key = "bittorrent_speed_settings") {
                    TorrentSpeedBehaviorSettingsCard(
                        torrentSettings = settings.torrentSettings,
                        onSetDownloadSpeedLimit = onSetTorrentDownloadSpeedLimit,
                        onSetUploadSpeedLimit = onSetTorrentUploadSpeedLimit,
                        onSetSeedingEnabled = onSetTorrentSeedingEnabled,
                        onSetPauseSeedingAfterComplete = onSetTorrentPauseSeedingAfterComplete,
                        onSetSequentialDefault = onSetTorrentSequentialDefault,
                        onSetDefaultPriority = onSetTorrentDefaultPriority
                    )
                }

                // 5. Queue Settings
                item(key = "queue_settings") {
                    QueueSettingsSectionCard(
                        settings = settings,
                        onSetMaxActiveDownloads = onSetMaxActiveDownloads
                    )
                }

                // 6. Storage Settings
                item(key = "storage_settings") {
                    StorageSettingsSectionCard(
                        storageUiState = storageUiState,
                        onPickDownloadFolder = onPickDownloadFolder,
                        onResetDownloadFolder = onResetDownloadFolder
                    )
                }

                // 7. Media Settings
                item(key = "media_settings") {
                    MediaSettingsSectionCard(
                        settings = settings,
                        onSetPreferredVideoQuality = onSetPreferredVideoQuality,
                        onSetPreferredAudioFormat = onSetPreferredAudioFormat
                    )
                }

                // 8. Appearance
                item(key = "appearance_settings") {
                    AppearanceSectionCard(
                        settings = settings,
                        onSetThemeMode = onSetThemeMode
                    )
                }

                // 9. About
                item(key = "about_settings") {
                    AboutSectionCard()
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DownloadSettingsSectionCard(
    settings: AppSettings,
    hasNotificationPermission: Boolean,
    onSetWifiOnly: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_download")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Download Settings", style = MaterialTheme.typography.titleMedium)
                }
                Surface(
                    color = turbo.successContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "CONFIRM ON",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = turbo.success,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("settings_confirm_enabled_badge")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Always Ask Before Downloading: ENABLED",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Incoming links from Chrome, Firefox, Edge, Telegram, WhatsApp, or manual entry always require confirmation before starting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Wi-Fi Only", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Pause automatically when switching to mobile data",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = settings.wifiOnly,
                    onCheckedChange = onSetWifiOnly,
                    modifier = Modifier.testTag("settings_wifi_only_switch")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Completion Alerts", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Notify when downloads finish or fail",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = settings.notificationEnabled,
                    onCheckedChange = onSetNotificationsEnabled,
                    modifier = Modifier.testTag("settings_notifications_switch")
                )
            }

            if (!hasNotificationPermission) {
                OutlinedButton(
                    onClick = onRequestNotificationPermission,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant Android Notification Permission")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionSettingsSectionCard(
    settings: AppSettings,
    onSetConnectionMode: (ConnectionMode) -> Unit,
    onSetManualConnectionCount: (Int) -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_connection")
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
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "HTTP Connection Settings",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ConnectionModeRow(
                title = "Dynamic (Recommended)",
                subtitle = "Automatically scales between 1 and 32 connections based on server Range support, throughput, stability, and device memory.",
                selected = settings.connectionMode == ConnectionMode.DYNAMIC,
                onClick = { onSetConnectionMode(ConnectionMode.DYNAMIC) },
                tag = "settings_mode_dynamic"
            )

            ConnectionModeRow(
                title = "Manual",
                subtitle = "Apply a fixed target connection count to newly created downloads (up to server Range limits).",
                selected = settings.connectionMode == ConnectionMode.MANUAL,
                onClick = { onSetConnectionMode(ConnectionMode.MANUAL) },
                tag = "settings_mode_manual"
            )

            AnimatedVisibility(visible = settings.connectionMode == ConnectionMode.MANUAL) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "Connections per File",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectionLimits.SUPPORTED_MANUAL_COUNTS.forEach { count ->
                            val isSelected = settings.manualConnectionCount == count
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSetManualConnectionCount(count) },
                                label = {
                                    Text(
                                        text = if (count == 1) "1 connection" else "$count connections",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("manual_conn_$count")
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Changes apply to newly created downloads. Active downloads keep their current allocation unless paused and reconfigured. Real throughput depends on server limits and network conditions.",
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
private fun QueueSettingsSectionCard(
    settings: AppSettings,
    onSetMaxActiveDownloads: (Int) -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_queue")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Queue, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Queue Settings", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Maximum simultaneous active downloads (${settings.maximumActiveDownloads} of 5 max; default 3)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (1..5).forEach { maxCount ->
                    FilterChip(
                        selected = settings.maximumActiveDownloads == maxCount,
                        onClick = { onSetMaxActiveDownloads(maxCount) },
                        label = {
                            Text(
                                text = if (maxCount == 3) "3 (Default)" else "$maxCount",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont)
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("max_active_$maxCount")
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageSettingsSectionCard(
    storageUiState: StorageSettingsUiState,
    onPickDownloadFolder: () -> Unit,
    onResetDownloadFolder: () -> Unit
) {
    val turbo = LocalTurboColors.current
    val locationConfig = storageUiState.locationConfig
    val storageHealth = storageUiState.storageHealth
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (storageHealth.isAvailable) turbo.cardBorder else turbo.danger
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_storage")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Storage Settings", style = MaterialTheme.typography.titleMedium)
                }
                Surface(
                    color = if (storageHealth.isAvailable) turbo.successContainer else turbo.dangerContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = storageHealth.statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (storageHealth.isAvailable) turbo.success else turbo.danger,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("settings_storage_availability")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = if (locationConfig.isDefault) "Default Download Location" else "Selected Download Location",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = locationConfig.locationPath,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = MonoMetricsFont,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("settings_storage_location_path")
                )
                if (!locationConfig.isDefault) {
                    Text(
                        text = "Folder: ${locationConfig.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (storageHealth.availableBytes != null) {
                    Text(
                        text = "Available Space: ${Formatters.formatBytes(storageHealth.availableBytes)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            if (!storageHealth.isAvailable) {
                Surface(
                    color = turbo.dangerContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = turbo.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = storageHealth.detailMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = turbo.danger
                        )
                    }
                }
            } else {
                Text(
                    text = storageHealth.detailMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onPickDownloadFolder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_pick_folder")
                ) {
                    Text("Change Location")
                }
                if (!locationConfig.isDefault) {
                    TextButton(
                        onClick = onResetDownloadFolder,
                        modifier = Modifier.testTag("settings_reset_folder")
                    ) {
                        Text("Restore Default")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaSettingsSectionCard(
    settings: AppSettings,
    onSetPreferredVideoQuality: (String) -> Unit,
    onSetPreferredAudioFormat: (String) -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_media")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.PermMedia, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Media Settings", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Default video selection (applied only to qualities genuinely offered by the source)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "HIGHEST" to "Highest Available",
                    "RECOMMENDED" to "Recommended",
                    "1080P" to "1080p",
                    "720P" to "720p"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = settings.preferredVideoQuality == key,
                        onClick = { onSetPreferredVideoQuality(key) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("pref_video_${key.lowercase()}")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "Default local audio conversion format",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ORIGINAL" to "Original (No Re-encode)",
                    "M4A" to "M4A",
                    "AAC" to "AAC",
                    "WAV" to "WAV"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = settings.preferredAudioFormat == key,
                        onClick = { onSetPreferredAudioFormat(key) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("pref_audio_${key.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearanceSectionCard(
    settings: AppSettings,
    onSetThemeMode: (AppThemeMode) -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_appearance")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { onSetThemeMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    AppThemeMode.SYSTEM -> "System"
                                    AppThemeMode.LIGHT -> "Light"
                                    AppThemeMode.DARK -> "Dark"
                                }
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSectionCard() {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_about")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("About", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Turbo Download Manager",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                text = "Native Android multi-threaded HTTP/HTTPS download manager (up to 32 segmented Range connections) with an integrated libtorrent4j BitTorrent engine (DHT, PEX, Magnet & .torrent), scoped public Downloads storage, background crash recovery, and on-device MediaCodec audio conversion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Android 10+ (API 29+) • Native Kotlin & Jetpack Compose",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun ConnectionModeRow(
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
