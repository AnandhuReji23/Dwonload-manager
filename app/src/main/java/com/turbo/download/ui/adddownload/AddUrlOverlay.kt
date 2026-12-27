package com.turbo.download.ui.adddownload

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.network.UrlValidator
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageHealth
import com.turbo.download.ui.AddDownloadUiState
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.adaptive.turboPressScale
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

/**
 * Responsive Add URL download entry overlay:
 * - Compact phones: Material 3 ModalBottomSheet with keyboard & nav-bar insets.
 * - Foldables & tablets: Centered Dialog with bounded max width and scrollable content.
 *
 * Strictly uses the existing download engine, storage manager, and authorized media workflows.
 * Never auto-starts downloads after pasting or sharing, and never exposes thread/connection pickers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddUrlOverlay(
    visible: Boolean,
    state: AddDownloadUiState,
    destination: DownloadLocationConfig,
    destinationHealth: StorageHealth,
    onDismiss: () -> Unit,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onFilenameChange: (String) -> Unit,
    onFetchInfo: () -> Unit,
    onSelectVideoVariant: (String) -> Unit,
    onChangeLocation: () -> Unit,
    onUseDefaultLocation: () -> Unit,
    onOpenInOriginalApp: (SocialPlatformInfo) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onImportLocalMedia: () -> Unit,
    onStartDownload: () -> Unit
) {
    if (!visible) return

    val adaptive = LocalTurboAdaptiveSpec.current

    if (adaptive.useBottomSheetForAddUrl) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.testTag("add_url_bottom_sheet")
        ) {
            AddUrlEntryContent(
                state = state,
                destination = destination,
                destinationHealth = destinationHealth,
                onDismiss = onDismiss,
                onUrlChange = onUrlChange,
                onClearUrl = onClearUrl,
                onFilenameChange = onFilenameChange,
                onFetchInfo = onFetchInfo,
                onSelectVideoVariant = onSelectVideoVariant,
                onChangeLocation = onChangeLocation,
                onUseDefaultLocation = onUseDefaultLocation,
                onOpenInOriginalApp = onOpenInOriginalApp,
                onOpenInBrowser = onOpenInBrowser,
                onImportLocalMedia = onImportLocalMedia,
                onStartDownload = onStartDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
            )
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val turbo = LocalTurboColors.current
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, turbo.cardBorder),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .widthIn(max = 580.dp)
                    .fillMaxWidth()
                    .heightIn(max = 760.dp)
                    .imePadding()
                    .testTag("add_url_tablet_dialog")
            ) {
                AddUrlEntryContent(
                    state = state,
                    destination = destination,
                    destinationHealth = destinationHealth,
                    onDismiss = onDismiss,
                    onUrlChange = onUrlChange,
                    onClearUrl = onClearUrl,
                    onFilenameChange = onFilenameChange,
                    onFetchInfo = onFetchInfo,
                    onSelectVideoVariant = onSelectVideoVariant,
                    onChangeLocation = onChangeLocation,
                    onUseDefaultLocation = onUseDefaultLocation,
                    onOpenInOriginalApp = onOpenInOriginalApp,
                    onOpenInBrowser = onOpenInBrowser,
                    onImportLocalMedia = onImportLocalMedia,
                    onStartDownload = onStartDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddUrlEntryContent(
    state: AddDownloadUiState,
    destination: DownloadLocationConfig,
    destinationHealth: StorageHealth,
    onDismiss: () -> Unit,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onFilenameChange: (String) -> Unit,
    onFetchInfo: () -> Unit,
    onSelectVideoVariant: (String) -> Unit,
    onChangeLocation: () -> Unit,
    onUseDefaultLocation: () -> Unit,
    onOpenInOriginalApp: (SocialPlatformInfo) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onImportLocalMedia: () -> Unit,
    onStartDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val clipboard = LocalClipboardManager.current
    val isUrlValid = UrlValidator.isValidHttpUrl(state.urlInput.trim())
    val socialInfo = state.recognizedSocialPlatform
    val canStartDownload = isUrlValid &&
        socialInfo == null &&
        destinationHealth.isAvailable &&
        !state.isSubmitting

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Add New Download",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("add_url_title")
            )
            Text(
                text = "Paste a file or media URL to get started.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Source banner when invoked from Chrome, Firefox, Edge, Telegram, WhatsApp, or Open With
        if (!state.sourceBanner.isNullOrBlank()) {
            Surface(
                color = turbo.infoContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        tint = turbo.info,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.sourceBanner,
                        style = MaterialTheme.typography.labelLarge,
                        color = turbo.info,
                        modifier = Modifier.testTag("add_url_source_banner")
                    )
                }
            }
        }

        // URL Input Field (Long URL support, URI keyboard, Clear icon, HTTP/HTTPS validation)
        OutlinedTextField(
            value = state.urlInput,
            onValueChange = onUrlChange,
            label = { Text("Download URL") },
            placeholder = { Text("https://example.com/file.zip or video.mp4") },
            leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
            trailingIcon = {
                if (state.urlInput.isNotEmpty()) {
                    IconButton(
                        onClick = onClearUrl,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("add_url_clear_button")
                    ) {
                        Icon(Icons.Outlined.Clear, contentDescription = "Clear URL")
                    }
                }
            },
            isError = state.urlError != null,
            supportingText = state.urlError?.let { err -> { Text(err) } },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (isUrlValid) onFetchInfo()
                }
            ),
            singleLine = false,
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("url_input_field")
        )

        // Paste from Clipboard + Fetch Information Row (never auto-starts download!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val clipText = runCatching { clipboard.getText()?.text }.getOrNull()
                    val extracted = UrlValidator.extractUrlFromSharedText(clipText)
                    if (extracted != null) {
                        onUrlChange(extracted)
                    } else if (!clipText.isNullOrBlank()) {
                        onUrlChange(clipText.trim())
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("paste_url_button")
            ) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Paste", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            OutlinedButton(
                onClick = onFetchInfo,
                enabled = isUrlValid && !state.isProbing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.25f)
                    .height(48.dp)
                    .testTag("fetch_info_button")
            ) {
                if (state.isProbing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Fetching...", maxLines = 1)
                } else {
                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Fetch Info", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Authorized Social Platform Handling (YouTube / Instagram)
        AnimatedVisibility(visible = socialInfo != null) {
            socialInfo?.let { info ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = info.linkKind.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = info.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("add_url_social_notice")
                                )
                                Text(
                                    text = info.importGuidance,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = { onOpenInOriginalApp(info) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_url_open_original_app")
                        ) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open in ${info.platform.displayName}")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOpenInBrowser(info.originalUrl) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Browser")
                            }
                            OutlinedButton(
                                onClick = onImportLocalMedia,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Import Media")
                            }
                        }
                    }
                }
            }
        }

        // Actually Retrieved Metadata Readout (only shown when fetched; honest when unavailable)
        AnimatedVisibility(visible = socialInfo == null && (state.probedMetadata != null || !state.probeError.isNullOrBlank())) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.probedMetadata?.let { meta ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = turbo.success,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = when (state.detectedMediaType) {
                                            DownloadMediaType.VIDEO -> "Direct Video (HTTP ${meta.statusCode})"
                                            DownloadMediaType.AUDIO -> "Direct Audio (HTTP ${meta.statusCode})"
                                            DownloadMediaType.FILE -> "Server Response (HTTP ${meta.statusCode})"
                                        },
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                Text(
                                    text = if (meta.supportsRange) "Range: Yes" else "Single Stream",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (meta.supportsRange) turbo.success else turbo.warning
                                )
                            }

                            val sizeDisplay = if (meta.contentLength > 0L) {
                                Formatters.formatBytes(meta.contentLength)
                            } else {
                                "Size not reported by server"
                            }
                            Text(
                                text = "$sizeDisplay • ${meta.mimeType}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Detected real video quality variants (only when actually found, e.g. HLS .m3u8)
                if (state.videoVariants.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Available Video Qualities",
                            style = MaterialTheme.typography.labelLarge
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.videoVariants.forEach { variant ->
                                val selectedId = state.selectedVariantId ?: state.videoVariants.first().id
                                FilterChip(
                                    selected = variant.id == selectedId,
                                    onClick = { onSelectVideoVariant(variant.id) },
                                    label = { Text(variant.label) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                )
                            }
                        }
                    }
                }

                if (!state.probeError.isNullOrBlank()) {
                    Surface(
                        color = turbo.warningContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${state.probeError} You can still continue with a safe default filename.",
                            style = MaterialTheme.typography.bodySmall,
                            color = turbo.warning,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Editable Filename + Destination (hidden only when restricted social link)
        if (socialInfo == null) {
            OutlinedTextField(
                value = state.filenameInput,
                onValueChange = onFilenameChange,
                label = { Text("Filename") },
                placeholder = { Text("Automatically inferred from server or URL") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("filename_input_field")
            )

            // Destination Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                border = if (!destinationHealth.isAvailable) BorderStroke(1.dp, turbo.danger) else null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Download Destination",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = destination.locationPath,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoMetricsFont),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("add_url_destination_path")
                                )
                            }
                        }
                        TextButton(
                            onClick = onChangeLocation,
                            modifier = Modifier.testTag("change_destination_button")
                        ) {
                            Text("Change Location")
                        }
                    }

                    if (!destinationHealth.isAvailable) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = turbo.danger, modifier = Modifier.size(16.dp))
                            Text(
                                text = destinationHealth.detailMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = turbo.danger,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (!destination.isDefault) {
                            TextButton(onClick = onUseDefaultLocation) {
                                Text("Use Default (Internal Storage / Download)")
                            }
                        }
                    } else if (destinationHealth.availableBytes != null) {
                        Text(
                            text = "${Formatters.formatBytes(destinationHealth.availableBytes)} available",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Primary Start Download & Secondary Cancel Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("add_url_cancel_button")
            ) {
                Text("Cancel")
            }

            if (socialInfo == null) {
                val startInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = onStartDownload,
                    enabled = canStartDownload,
                    interactionSource = startInteraction,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .turboPressScale(startInteraction, enabled = canStartDownload)
                        .testTag("confirm_start_download_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Start Download",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
