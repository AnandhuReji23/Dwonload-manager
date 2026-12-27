package com.turbo.download.ui.confirmation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.RemoteFileMetadata
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.media.VideoVariantOption
import com.turbo.download.network.IncomingOriginMethod
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.FileCopyDescriptor
import com.turbo.download.storage.StorageHealth
import com.turbo.download.ui.components.FileTypeAvatar
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

sealed class ConfirmationPayload {
    data class RemoteUrl(
        val url: String,
        val filenameInput: String,
        val sourceApp: String,
        val originMethod: IncomingOriginMethod,
        val isProbing: Boolean,
        val metadata: RemoteFileMetadata?,
        val probeError: String?,
        val mediaType: DownloadMediaType = DownloadMediaType.FILE,
        val videoVariants: List<VideoVariantOption> = emptyList(),
        val selectedVariantId: String? = null,
        val audioFormatHint: String? = null,
        val isSourceLossless: Boolean = false
    ) : ConfirmationPayload() {
        val selectedVariant: VideoVariantOption?
            get() = videoVariants.firstOrNull { it.id == selectedVariantId } ?: videoVariants.firstOrNull()
    }

    data class SocialPlatform(
        val info: SocialPlatformInfo,
        val sourceApp: String
    ) : ConfirmationPayload()

    data class SharedFiles(
        val files: List<FileCopyDescriptor>,
        val singleFilenameInput: String,
        val sourceApp: String
    ) : ConfirmationPayload()

    data class Unsupported(
        val reason: String,
        val rawSummary: String?,
        val sourceApp: String
    ) : ConfirmationPayload()
}

data class DownloadConfirmationUiState(
    val payload: ConfirmationPayload? = null,
    val destination: DownloadLocationConfig = DownloadLocationConfig.default(),
    val destinationHealth: StorageHealth = StorageHealth(
        isAvailable = true,
        permissionStatus = com.turbo.download.storage.StoragePermissionStatus.NOT_REQUIRED,
        availableBytes = null,
        statusLabel = "Available",
        detailMessage = ""
    )
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadConfirmationScreen(
    state: DownloadConfirmationUiState,
    onFilenameChange: (String) -> Unit,
    onSelectVideoVariant: (String) -> Unit = {},
    onChangeLocation: () -> Unit,
    onUseDefaultLocation: () -> Unit,
    onOpenInOriginalApp: (SocialPlatformInfo) -> Unit = {},
    onOpenUrlInBrowser: (String) -> Unit = {},
    onImportAuthorizedLocalMedia: () -> Unit = {},
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val payload = state.payload

    val titleText = when (payload) {
        is ConfirmationPayload.RemoteUrl -> when (payload.mediaType) {
            DownloadMediaType.VIDEO -> "Confirm Video Download"
            DownloadMediaType.AUDIO -> "Confirm Audio Download"
            DownloadMediaType.FILE -> "Confirm Download"
        }
        is ConfirmationPayload.SocialPlatform -> "${payload.info.platform.displayName} Link"
        is ConfirmationPayload.SharedFiles -> if (payload.files.size > 1) "Confirm File Copy (${payload.files.size})" else "Confirm File Copy"
        is ConfirmationPayload.Unsupported -> "Unsupported Content"
        null -> "Confirm Download"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(titleText, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("confirmation_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Cancel")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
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
            if (payload == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No pending download to confirm.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Box
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (payload) {
                    is ConfirmationPayload.Unsupported -> {
                        UnsupportedContentCard(
                            payload = payload,
                            onDismiss = onCancel
                        )
                    }

                    is ConfirmationPayload.SocialPlatform -> {
                        SocialPlatformConfirmationSection(
                            info = payload.info,
                            sourceApp = payload.sourceApp,
                            onOpenInOriginalApp = { onOpenInOriginalApp(payload.info) },
                            onOpenInBrowser = { onOpenUrlInBrowser(payload.info.originalUrl) },
                            onImportLocalMedia = onImportAuthorizedLocalMedia,
                            onCancel = onCancel
                        )
                    }

                    is ConfirmationPayload.RemoteUrl -> {
                        SourceAppBanner(
                            sourceApp = payload.sourceApp,
                            actionLabel = when (payload.originMethod) {
                                IncomingOriginMethod.OPEN_WITH -> "Opened via Open With"
                                IncomingOriginMethod.SHARE_LINK -> "Shared download link"
                                else -> "Authorized direct media / file download"
                            }
                        )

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
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    FileTypeAvatar(
                                        filename = payload.filenameInput,
                                        mimeType = payload.metadata?.mimeType ?: "application/octet-stream"
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when (payload.mediaType) {
                                                DownloadMediaType.VIDEO -> "Media Video Details"
                                                DownloadMediaType.AUDIO -> "Media Audio Details"
                                                DownloadMediaType.FILE -> "Remote File Details"
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        if (payload.isProbing) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Text(
                                                    text = "Inspecting server metadata...",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        } else {
                                            val activeVariant = payload.selectedVariant
                                            val bytes = activeVariant?.estimatedSizeBytes?.takeIf { it > 0L }
                                                ?: payload.metadata?.contentLength ?: -1L
                                            val sizeLabel = if (bytes > 0L) Formatters.formatBytes(bytes) else "Size reported on transfer"
                                            val typeLabel = payload.audioFormatHint
                                                ?: activeVariant?.containerFormat
                                                ?: payload.metadata?.mimeType
                                                ?: "Unknown type"
                                            Text(
                                                text = "$sizeLabel • $typeLabel",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = payload.filenameInput,
                                    onValueChange = onFilenameChange,
                                    label = { Text("Filename") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("confirm_filename_input")
                                )

                                // Available Video Quality Variants (only actually detected variants)
                                if (payload.videoVariants.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Text(
                                        text = "Available Quality (${payload.videoVariants.size})",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        payload.videoVariants.forEach { variant ->
                                            val isSelected = variant.id == payload.selectedVariant?.id
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = { onSelectVideoVariant(variant.id) },
                                                label = { Text(variant.label) },
                                                shape = RoundedCornerShape(10.dp),
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                                ),
                                                modifier = Modifier.testTag("confirm_variant_${variant.id}")
                                            )
                                        }
                                    }
                                    payload.selectedVariant?.let { v ->
                                        val details = buildList {
                                            if (v.width != null && v.height != null) add("${v.width}x${v.height}")
                                            v.codec?.let { add(it) }
                                            v.frameRate?.let { add("${it.toInt()} fps") }
                                            v.bandwidthBps?.let { add("${it / 1000L} kbps") }
                                            add(v.containerFormat)
                                        }.joinToString(" • ")
                                        if (details.isNotBlank()) {
                                            Text(
                                                text = details,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Download URL",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = payload.selectedVariant?.url ?: payload.url,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("confirm_url_text")
                                    )
                                }

                                if (payload.metadata != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "File Size: ${Formatters.formatBytes(payload.metadata.contentLength)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = if (payload.metadata.supportsRange) "Multi-segment ready" else "Single connection",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (payload.metadata.supportsRange) turbo.success else turbo.warning
                                        )
                                    }
                                }

                                if (!payload.probeError.isNullOrBlank()) {
                                    Surface(
                                        color = turbo.warningContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = payload.probeError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = turbo.warning,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }

                        DestinationSelectorCard(
                            destination = state.destination,
                            health = state.destinationHealth,
                            onChangeLocation = onChangeLocation,
                            onUseDefaultLocation = onUseDefaultLocation
                        )

                        ConfirmationActionsRow(
                            confirmLabel = "Confirm Download",
                            confirmIcon = Icons.Outlined.Download,
                            confirmEnabled = state.destinationHealth.isAvailable && payload.filenameInput.isNotBlank(),
                            onConfirm = onConfirm,
                            onCancel = onCancel
                        )

                        TextButton(
                            onClick = { onOpenUrlInBrowser(payload.url) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Link in Original App / Browser")
                        }
                    }

                    is ConfirmationPayload.SharedFiles -> {
                        val totalBytes = payload.files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                        SourceAppBanner(
                            sourceApp = payload.sourceApp,
                            actionLabel = "Shared file transfer (safe local copy via ContentResolver)"
                        )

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
                                if (payload.files.size == 1) {
                                    val single = payload.files.first()
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        FileTypeAvatar(filename = single.filename, mimeType = single.mimeType)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Shared File Details",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                text = "${if (single.sizeBytes >= 0L) Formatters.formatBytes(single.sizeBytes) else "Unknown size"} • ${single.mimeType}",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = payload.singleFilenameInput,
                                        onValueChange = onFilenameChange,
                                        label = { Text("Save as filename") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("confirm_filename_input")
                                    )
                                } else {
                                    Text(
                                        text = "${payload.files.size} Shared Files (${Formatters.formatBytes(totalBytes)})",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    payload.files.forEach { f ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = f.filename,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (f.sizeBytes >= 0L) Formatters.formatBytes(f.sizeBytes) else "?",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        DestinationSelectorCard(
                            destination = state.destination,
                            health = state.destinationHealth,
                            onChangeLocation = onChangeLocation,
                            onUseDefaultLocation = onUseDefaultLocation
                        )

                        ConfirmationActionsRow(
                            confirmLabel = if (payload.files.size > 1) "Confirm Copy (${payload.files.size})" else "Confirm Copy",
                            confirmIcon = Icons.Outlined.ContentCopy,
                            confirmEnabled = state.destinationHealth.isAvailable &&
                                (payload.files.size > 1 || payload.singleFilenameInput.isNotBlank()),
                            onConfirm = onConfirm,
                            onCancel = onCancel
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SocialPlatformConfirmationSection(
    info: SocialPlatformInfo,
    sourceApp: String,
    onOpenInOriginalApp: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onImportLocalMedia: () -> Unit,
    onCancel: () -> Unit
) {
    val turbo = LocalTurboColors.current
    SourceAppBanner(
        sourceApp = "${info.platform.displayName} (via $sourceApp)",
        actionLabel = "Recognized ${info.linkKind.label}"
    )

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
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = info.linkKind.label,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = info.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("social_platform_notice")
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = info.originalUrl,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Text(
                text = info.importGuidance,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = onOpenInOriginalApp,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("open_in_original_app_button")
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open in ${info.platform.displayName}")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenInBrowser,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_in_browser_button")
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Browser")
                }
                OutlinedButton(
                    onClick = onImportLocalMedia,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .testTag("import_authorized_media_button")
                ) {
                    Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import Media")
                }
            }

            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("confirm_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun SourceAppBanner(
    sourceApp: String,
    actionLabel: String
) {
    val turbo = LocalTurboColors.current
    Surface(
        color = turbo.infoContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Public,
                contentDescription = null,
                tint = turbo.info,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = "Source: $sourceApp",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = turbo.info,
                    modifier = Modifier.testTag("confirm_source_app")
                )
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = turbo.info.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun DestinationSelectorCard(
    destination: DownloadLocationConfig,
    health: StorageHealth,
    onChangeLocation: () -> Unit,
    onUseDefaultLocation: () -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (health.isAvailable) turbo.cardBorder else turbo.danger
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
                    Text("Download Destination", style = MaterialTheme.typography.titleMedium)
                }

                Surface(
                    color = if (health.isAvailable) turbo.successContainer else turbo.dangerContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = health.statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (health.isAvailable) turbo.success else turbo.danger,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = destination.locationPath,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoMetricsFont),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("confirm_destination_path")
            )

            if (health.availableBytes != null) {
                Text(
                    text = "${Formatters.formatBytes(health.availableBytes)} available",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!health.isAvailable) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = turbo.danger,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = health.detailMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = turbo.danger
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onChangeLocation,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("confirm_change_location_button")
                ) {
                    Text("Change Location")
                }
                if (!destination.isDefault) {
                    TextButton(
                        onClick = onUseDefaultLocation,
                        modifier = Modifier.testTag("confirm_use_default_location")
                    ) {
                        Text("Use Default Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmationActionsRow(
    confirmLabel: String,
    confirmIcon: androidx.compose.ui.graphics.vector.ImageVector,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = onCancel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .testTag("confirm_cancel_button")
        ) {
            Text("Cancel")
        }

        Button(
            onClick = onConfirm,
            enabled = confirmEnabled,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier
                .weight(1.4f)
                .height(52.dp)
                .testTag("confirm_download_button")
        ) {
            Icon(confirmIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(confirmLabel)
        }
    }
}

@Composable
private fun UnsupportedContentCard(
    payload: ConfirmationPayload.Unsupported,
    onDismiss: () -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = turbo.dangerContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = turbo.danger)
                Text(
                    text = "Cannot process content from ${payload.sourceApp}",
                    style = MaterialTheme.typography.titleMedium,
                    color = turbo.danger
                )
            }
            Text(
                text = payload.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = turbo.danger
            )
            if (!payload.rawSummary.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = payload.rawSummary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("unsupported_dismiss_button")
            ) {
                Text("Dismiss")
            }
        }
    }
}
