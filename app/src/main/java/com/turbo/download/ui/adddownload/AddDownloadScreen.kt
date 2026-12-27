package com.turbo.download.ui.adddownload

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.network.UrlValidator
import com.turbo.download.ui.AddDownloadUiState
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDownloadScreen(
    state: AddDownloadUiState,
    settings: AppSettings,
    onBack: () -> Unit,
    onUrlChange: (String) -> Unit,
    onFilenameChange: (String) -> Unit,
    onExpectedSha256Change: (String) -> Unit,
    onInspectUrl: () -> Unit,
    onPickDestinationFolder: () -> Unit,
    onConfirmStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val turbo = LocalTurboColors.current
    var clipboardUrlSuggestion by remember { mutableStateOf<String?>(null) }

    // Safe clipboard detection (Android 10+ allows clipboard read only while app is in focus)
    LaunchedEffect(Unit) {
        if (state.urlInput.isBlank()) {
            val clipText = runCatching { clipboard.getText()?.text }.getOrNull()
            clipboardUrlSuggestion = UrlValidator.extractUrlFromSharedText(clipText)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.sourceBanner != null) "Confirm Download" else "Add Download",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("add_download_back")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Chrome Share / Open With source confirmation banner
                if (!state.sourceBanner.isNullOrBlank()) {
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
                            Text(
                                text = state.sourceBanner,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = turbo.info
                            )
                        }
                    }
                }

                // Clipboard suggestion chip (non-intrusive; requires explicit tap)
                AnimatedVisibility(visible = !clipboardUrlSuggestion.isNullOrBlank() && state.urlInput.isBlank()) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "URL detected in clipboard",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = clipboardUrlSuggestion.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    clipboardUrlSuggestion?.let {
                                        onUrlChange(it)
                                        clipboardUrlSuggestion = null
                                        onInspectUrl()
                                    }
                                },
                                modifier = Modifier.testTag("use_clipboard_url_button")
                            ) {
                                Text("Paste & Check")
                            }
                        }
                    }
                }

                // URL Input Card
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
                        Text(
                            text = "Download URL",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = state.urlInput,
                            onValueChange = onUrlChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("url_input_field"),
                            label = { Text("HTTP or HTTPS link") },
                            placeholder = { Text("https://example.com/archive.zip") },
                            leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                            isError = state.urlError != null,
                            supportingText = state.urlError?.let { err -> { Text(err) } },
                            singleLine = false,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp)
                        )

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
                                        onInspectUrl()
                                    } else if (!clipText.isNullOrBlank()) {
                                        onUrlChange(clipText.trim())
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("paste_url_button")
                            ) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Paste URL")
                            }

                            OutlinedButton(
                                onClick = onInspectUrl,
                                enabled = !state.isProbing && state.urlInput.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("inspect_url_button")
                            ) {
                                if (state.isProbing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.isProbing) "Checking..." else "Inspect Link")
                            }
                        }

                        // Live server metadata readout when inspected
                        if (state.probedMetadata != null) {
                            val meta = state.probedMetadata
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                            text = "Server responded (HTTP ${meta.statusCode})",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Size: ${Formatters.formatBytes(meta.contentLength)}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = if (meta.supportsRange) "Resume: Supported" else "Single-stream",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (meta.supportsRange) turbo.success else turbo.warning
                                        )
                                    }
                                    Text(
                                        text = "Type: ${meta.mimeType}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (!state.probeError.isNullOrBlank()) {
                            Text(
                                text = state.probeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = turbo.warning
                            )
                        }
                    }
                }

                // File Name & Destination Card (STRICTLY NO manual thread/connection picker here!)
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
                        Text(
                            text = "File & Destination",
                            style = MaterialTheme.typography.titleMedium
                        )

                        OutlinedTextField(
                            value = state.filenameInput,
                            onValueChange = onFilenameChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("filename_input_field"),
                            label = { Text("File name") },
                            placeholder = { Text("Automatically inferred from server or URL") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            text = "Save location",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = settings.downloadLocation,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = onPickDestinationFolder,
                                    modifier = Modifier.testTag("change_destination_button")
                                ) {
                                    Text("Change")
                                }
                            }
                        }

                        OutlinedTextField(
                            value = state.expectedSha256Input,
                            onValueChange = onExpectedSha256Change,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sha256_input_field"),
                            label = { Text("Expected SHA-256 (optional)") },
                            placeholder = { Text("Paste trusted SHA-256 checksum for verification") },
                            leadingIcon = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }

                // Start Confirmation CTA
                Button(
                    onClick = onConfirmStart,
                    enabled = state.urlInput.isNotBlank(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("confirm_start_download_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Start Download",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
