package com.turbo.download.ui.media

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadMediaType
import com.turbo.download.domain.model.DownloadedFileItem
import com.turbo.download.media.AudioOutputFormat
import com.turbo.download.media.AudioQualityPreset
import com.turbo.download.media.AudioTrackMetadata
import com.turbo.download.media.InspectedMediaSource
import com.turbo.download.media.MediaCategoryTab
import com.turbo.download.media.MediaConversionTask
import com.turbo.download.media.SocialPlatformInfo
import com.turbo.download.media.VideoVariantOption
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.components.MediaConversionTaskCard
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

data class MediaUiState(
    val selectedCategory: MediaCategoryTab = MediaCategoryTab.VIDEO,
    val urlInput: String = "",
    val isInspectingUrl: Boolean = false,
    val urlError: String? = null,
    val inspectedSource: InspectedMediaSource? = null,
    val selectedVariantId: String? = null,
    val isInspectingLocalFile: Boolean = false,
    val localTrackMetadata: AudioTrackMetadata? = null,
    val localFileError: String? = null,
    val selectedOutputFormat: AudioOutputFormat = AudioOutputFormat.ORIGINAL,
    val selectedQualityPreset: AudioQualityPreset = AudioQualityPreset.ORIGINAL,
    val outputBaseNameInput: String = ""
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaScreen(
    state: MediaUiState,
    conversionTasks: List<MediaConversionTask>,
    downloadedVideos: List<DownloadedFileItem>,
    destinationLabel: String,
    formatSupportLookup: (AudioOutputFormat) -> Pair<Boolean, String?>,
    onSelectCategory: (MediaCategoryTab) -> Unit,
    onUrlInputChange: (String) -> Unit,
    onInspectUrl: () -> Unit,
    onSelectVariant: (String) -> Unit,
    onProceedToDownloadConfirmation: () -> Unit,
    onOpenInOriginalApp: (SocialPlatformInfo) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onPickLocalVideoOrAudio: () -> Unit,
    onSelectDownloadedVideoForConvert: (DownloadedFileItem) -> Unit,
    onSelectOutputFormat: (AudioOutputFormat) -> Unit,
    onSelectQualityPreset: (AudioQualityPreset) -> Unit,
    onOutputBaseNameChange: (String) -> Unit,
    onStartConversion: () -> Unit,
    onCancelConversion: (Long) -> Unit,
    onDismissConversion: (Long) -> Unit,
    onOpenConvertedFile: (MediaConversionTask) -> Unit,
    onShareConvertedFile: (MediaConversionTask) -> Unit,
    modifier: Modifier = Modifier
) {
    val adaptive = LocalTurboAdaptiveSpec.current
    var showQualityDialog by remember { mutableStateOf(false) }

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
            // Header
            item(key = "media_header") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Media Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Authorized media downloads, quality inspection, and on-device audio conversion",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4 Media Category Tabs: Scrollable row on phones, expanded FlowRow on foldables/tablets
            item(key = "media_category_tabs") {
                if (adaptive.useScrollableCategoryTabs) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MediaCategoryTab.entries) { tab ->
                            MediaCategoryChip(
                                tab = tab,
                                selected = state.selectedCategory == tab,
                                onClick = { onSelectCategory(tab) }
                            )
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MediaCategoryTab.entries.forEach { tab ->
                            MediaCategoryChip(
                                tab = tab,
                                selected = state.selectedCategory == tab,
                                onClick = { onSelectCategory(tab) }
                            )
                        }
                    }
                }
            }

            when (state.selectedCategory) {
                MediaCategoryTab.VIDEO,
                MediaCategoryTab.AUDIO,
                MediaCategoryTab.SOCIAL_LINKS -> {
                    if (adaptive.mediaColumns >= 2) {
                        item(key = "media_two_pane_remote") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                                ) {
                                    RemoteMediaInputCard(
                                        state = state,
                                        onUrlInputChange = onUrlInputChange,
                                        onInspectUrl = onInspectUrl
                                    )
                                    if (state.selectedCategory == MediaCategoryTab.SOCIAL_LINKS &&
                                        state.inspectedSource !is InspectedMediaSource.SocialLink
                                    ) {
                                        SocialImportCard(onPickLocalVideoOrAudio = onPickLocalVideoOrAudio)
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                                ) {
                                    when (val inspected = state.inspectedSource) {
                                        is InspectedMediaSource.SocialLink -> {
                                            InspectedSocialCard(
                                                info = inspected.info,
                                                onOpenInOriginalApp = onOpenInOriginalApp,
                                                onOpenInBrowser = onOpenInBrowser,
                                                onPickLocalVideoOrAudio = onPickLocalVideoOrAudio
                                            )
                                        }
                                        is InspectedMediaSource.DirectMedia -> {
                                            InspectedDirectMediaCard(
                                                inspected = inspected,
                                                selectedVariantId = state.selectedVariantId,
                                                onSelectVariant = onSelectVariant,
                                                onOpenQualityDialog = { showQualityDialog = true },
                                                onProceedToDownloadConfirmation = onProceedToDownloadConfirmation
                                            )
                                        }
                                        null -> {
                                            MediaInspectorHintCard(category = state.selectedCategory)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "media_url_input_card") {
                            RemoteMediaInputCard(
                                state = state,
                                onUrlInputChange = onUrlInputChange,
                                onInspectUrl = onInspectUrl
                            )
                        }

                        if (state.selectedCategory == MediaCategoryTab.SOCIAL_LINKS &&
                            state.inspectedSource !is InspectedMediaSource.SocialLink
                        ) {
                            item(key = "social_import_card") {
                                SocialImportCard(onPickLocalVideoOrAudio = onPickLocalVideoOrAudio)
                            }
                        }

                        when (val inspected = state.inspectedSource) {
                            is InspectedMediaSource.SocialLink -> {
                                item(key = "inspected_social") {
                                    InspectedSocialCard(
                                        info = inspected.info,
                                        onOpenInOriginalApp = onOpenInOriginalApp,
                                        onOpenInBrowser = onOpenInBrowser,
                                        onPickLocalVideoOrAudio = onPickLocalVideoOrAudio
                                    )
                                }
                            }
                            is InspectedMediaSource.DirectMedia -> {
                                item(key = "inspected_direct") {
                                    InspectedDirectMediaCard(
                                        inspected = inspected,
                                        selectedVariantId = state.selectedVariantId,
                                        onSelectVariant = onSelectVariant,
                                        onOpenQualityDialog = { showQualityDialog = true },
                                        onProceedToDownloadConfirmation = onProceedToDownloadConfirmation
                                    )
                                }
                            }
                            null -> Unit
                        }
                    }
                }

                MediaCategoryTab.CONVERT -> {
                    if (adaptive.mediaColumns >= 2) {
                        item(key = "convert_two_pane") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(adaptive.itemSpacing),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                                ) {
                                    ConvertPickerCard(
                                        state = state,
                                        downloadedVideos = downloadedVideos,
                                        destinationLabel = destinationLabel,
                                        onPickLocalVideoOrAudio = onPickLocalVideoOrAudio,
                                        onSelectDownloadedVideoForConvert = onSelectDownloadedVideoForConvert
                                    )
                                    if (conversionTasks.isNotEmpty()) {
                                        Text(
                                            text = "Conversion Queue & Results",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        conversionTasks.forEach { task ->
                                            MediaConversionTaskCard(
                                                task = task,
                                                onCancel = { onCancelConversion(task.id) },
                                                onDismiss = { onDismissConversion(task.id) },
                                                onOpenFile = task.destinationUri?.let { { onOpenConvertedFile(task) } },
                                                onShareFile = task.destinationUri?.let { { onShareConvertedFile(task) } }
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
                                ) {
                                    val track = state.localTrackMetadata
                                    if (track != null) {
                                        ConvertConfigCard(
                                            state = state,
                                            track = track,
                                            formatSupportLookup = formatSupportLookup,
                                            onOutputBaseNameChange = onOutputBaseNameChange,
                                            onSelectOutputFormat = onSelectOutputFormat,
                                            onSelectQualityPreset = onSelectQualityPreset,
                                            onStartConversion = onStartConversion
                                        )
                                    } else {
                                        MediaInspectorHintCard(category = MediaCategoryTab.CONVERT)
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "convert_picker_card") {
                            ConvertPickerCard(
                                state = state,
                                downloadedVideos = downloadedVideos,
                                destinationLabel = destinationLabel,
                                onPickLocalVideoOrAudio = onPickLocalVideoOrAudio,
                                onSelectDownloadedVideoForConvert = onSelectDownloadedVideoForConvert
                            )
                        }

                        state.localTrackMetadata?.let { track ->
                            item(key = "convert_config_card") {
                                ConvertConfigCard(
                                    state = state,
                                    track = track,
                                    formatSupportLookup = formatSupportLookup,
                                    onOutputBaseNameChange = onOutputBaseNameChange,
                                    onSelectOutputFormat = onSelectOutputFormat,
                                    onSelectQualityPreset = onSelectQualityPreset,
                                    onStartConversion = onStartConversion
                                )
                            }
                        }

                        if (conversionTasks.isNotEmpty()) {
                            item(key = "convert_tasks_header") {
                                Text(
                                    text = "Conversion Queue & Results",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            items(items = conversionTasks, key = { "media_conv_${it.id}" }) { task ->
                                MediaConversionTaskCard(
                                    task = task,
                                    onCancel = { onCancelConversion(task.id) },
                                    onDismiss = { onDismissConversion(task.id) },
                                    onOpenFile = task.destinationUri?.let { { onOpenConvertedFile(task) } },
                                    onShareFile = task.destinationUri?.let { { onShareConvertedFile(task) } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Readable Video Quality Selection Dialog when multiple variants exist
    val inspectedDirect = state.inspectedSource as? InspectedMediaSource.DirectMedia
    if (showQualityDialog && inspectedDirect != null && inspectedDirect.videoVariants.isNotEmpty()) {
        VideoQualitySelectionDialog(
            title = inspectedDirect.title,
            variants = inspectedDirect.videoVariants,
            selectedVariantId = state.selectedVariantId ?: inspectedDirect.videoVariants.first().id,
            onSelect = { variantId ->
                onSelectVariant(variantId)
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false }
        )
    }
}

@Composable
private fun MediaCategoryChip(
    tab: MediaCategoryTab,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(tab.label) },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier.testTag("media_tab_${tab.name.lowercase()}")
    )
}

@Composable
private fun RemoteMediaInputCard(
    state: MediaUiState,
    onUrlInputChange: (String) -> Unit,
    onInspectUrl: () -> Unit
) {
    val turbo = LocalTurboColors.current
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
            val (icon, title, placeholder, helper) = when (state.selectedCategory) {
                MediaCategoryTab.VIDEO -> Quad(
                    Icons.Outlined.VideoLibrary,
                    "Direct Video or HLS Stream URL",
                    "https://example.com/video.mp4 or playlist.m3u8",
                    "Inspects real server headers and HLS variants (up to 4K when genuinely offered by the server)."
                )
                MediaCategoryTab.AUDIO -> Quad(
                    Icons.Outlined.Audiotrack,
                    "Direct Audio URL",
                    "https://example.com/track.flac or audio.m4a",
                    "Downloads authorized audio files in original format without altering or upscaling."
                )
                else -> Quad(
                    Icons.Outlined.Link,
                    "YouTube & Instagram Link Check",
                    "https://youtube.com/watch?v=... or instagram.com/reel/...",
                    "Recognizes YouTube and Instagram links and opens safe authorized actions (Original App, Browser, or Local Export Import)."
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }

            OutlinedTextField(
                value = state.urlInput,
                onValueChange = onUrlInputChange,
                placeholder = { Text(placeholder) },
                singleLine = false,
                maxLines = 3,
                isError = state.urlError != null,
                supportingText = state.urlError?.let { err -> { Text(err) } },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("media_url_input")
            )

            Text(
                text = helper,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = onInspectUrl,
                enabled = state.urlInput.isNotBlank() && !state.isInspectingUrl,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("media_inspect_button")
            ) {
                if (state.isInspectingUrl) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Inspecting Media...")
                } else {
                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (state.selectedCategory == MediaCategoryTab.SOCIAL_LINKS) {
                            "Check Link"
                        } else {
                            "Inspect Available Qualities"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SocialImportCard(onPickLocalVideoOrAudio: () -> Unit) {
    val turbo = LocalTurboColors.current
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
            Text(
                text = "Authorized Platform Exports",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Turbo Download Manager respects platform policies and never scrapes restricted YouTube or Instagram streams. You can import videos you own or exported via YouTube Studio, Google Takeout, or Instagram Data Download for file management and local audio conversion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onPickLocalVideoOrAudio,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("media_import_local_button")
            ) {
                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Import Authorized Local Media")
            }
        }
    }
}

@Composable
private fun InspectedSocialCard(
    info: SocialPlatformInfo,
    onOpenInOriginalApp: (SocialPlatformInfo) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onPickLocalVideoOrAudio: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = info.linkKind.label,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = info.message,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("media_social_notice")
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
                    .height(48.dp)
                    .testTag("media_open_original_app")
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
                    onClick = { onOpenInBrowser(info.originalUrl) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Browser")
                }
                OutlinedButton(
                    onClick = onPickLocalVideoOrAudio,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import File")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectedDirectMediaCard(
    inspected: InspectedMediaSource.DirectMedia,
    selectedVariantId: String?,
    onSelectVariant: (String) -> Unit,
    onOpenQualityDialog: () -> Unit,
    onProceedToDownloadConfirmation: () -> Unit
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = inspected.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val sizeStr = if (inspected.metadata.contentLength > 0L) {
                Formatters.formatBytes(inspected.metadata.contentLength)
            } else {
                "Size determined during transfer"
            }
            Text(
                text = "${inspected.mediaType.name} • $sizeStr • ${inspected.metadata.mimeType}",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (inspected.mediaType == DownloadMediaType.AUDIO) {
                Surface(
                    color = if (inspected.isSourceLossless) turbo.successContainer else turbo.infoContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (inspected.isSourceLossless) {
                            "Lossless audio source detected (${inspected.audioFormatHint ?: "Original"}). Original quality will be preserved."
                        } else {
                            "Direct audio file (${inspected.audioFormatHint ?: inspected.metadata.mimeType}). Saved in original format without re-encoding."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (inspected.isSourceLossless) turbo.success else turbo.info,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (inspected.videoVariants.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Available Qualities",
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (inspected.videoVariants.size > 1) {
                        TextButton(
                            onClick = onOpenQualityDialog,
                            modifier = Modifier.testTag("media_choose_quality_dialog_button")
                        ) {
                            Icon(Icons.Outlined.HighQuality, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("All Details")
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    inspected.videoVariants.forEach { variant ->
                        val activeId = selectedVariantId ?: inspected.videoVariants.first().id
                        FilterChip(
                            selected = variant.id == activeId,
                            onClick = { onSelectVariant(variant.id) },
                            label = { Text(variant.label) },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("media_variant_${variant.id}")
                        )
                    }
                }

                val selected = inspected.videoVariants.firstOrNull { it.id == selectedVariantId }
                    ?: inspected.videoVariants.first()
                val metaParts = buildList {
                    if (selected.width != null && selected.height != null) add("${selected.width}x${selected.height}")
                    selected.codec?.let { add("Codec: $it") }
                    selected.frameRate?.let { add("${it.toInt()} fps") }
                    selected.bandwidthBps?.let { add("${it / 1000L} kbps") }
                    add("Container: ${selected.containerFormat}")
                    add(if (selected.hasAudio) "Audio included" else "Video-only track")
                }
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Button(
                onClick = onProceedToDownloadConfirmation,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("media_review_confirm_button")
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Review & Confirm Download")
            }
        }
    }
}

@Composable
private fun ConvertPickerCard(
    state: MediaUiState,
    downloadedVideos: List<DownloadedFileItem>,
    destinationLabel: String,
    onPickLocalVideoOrAudio: () -> Unit,
    onSelectDownloadedVideoForConvert: (DownloadedFileItem) -> Unit
) {
    val turbo = LocalTurboColors.current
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("On-Device Video to Audio Converter", style = MaterialTheme.typography.titleMedium)
            }

            Text(
                text = "Extracts or converts audio 100% locally on your device using Android MediaExtractor & MediaCodec. Your original video file is preserved untouched, and converted audio is saved to $destinationLabel.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onPickLocalVideoOrAudio,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("convert_pick_file_button")
            ) {
                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (state.localTrackMetadata == null) "Select Local Video or Audio File" else "Choose Different File")
            }

            if (downloadedVideos.isNotEmpty() && state.localTrackMetadata == null) {
                Text(
                    text = "Or pick from downloaded videos:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(downloadedVideos.take(8), key = { it.uriString }) { vid ->
                        FilterChip(
                            selected = false,
                            onClick = { onSelectDownloadedVideoForConvert(vid) },
                            label = {
                                Text(
                                    text = vid.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 180.dp)
                                )
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            if (state.isInspectingLocalFile) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Inspecting local media tracks...", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (!state.localFileError.isNullOrBlank()) {
                Surface(
                    color = turbo.dangerContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.localFileError,
                        style = MaterialTheme.typography.bodySmall,
                        color = turbo.danger,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConvertConfigCard(
    state: MediaUiState,
    track: AudioTrackMetadata,
    formatSupportLookup: (AudioOutputFormat) -> Pair<Boolean, String?>,
    onOutputBaseNameChange: (String) -> Unit,
    onSelectOutputFormat: (AudioOutputFormat) -> Unit,
    onSelectQualityPreset: (AudioQualityPreset) -> Unit,
    onStartConversion: () -> Unit
) {
    val turbo = LocalTurboColors.current
    val (formatSupported, unsupportedReason) = formatSupportLookup(state.selectedOutputFormat)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = track.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(track.qualitySummary)
                    if (track.durationMs > 0L) {
                        append(" • ")
                        append(Formatters.formatElapsed(track.durationMs))
                    }
                },
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                color = MaterialTheme.colorScheme.secondary
            )

            Surface(
                color = if (track.isSourceLossless) turbo.successContainer else turbo.infoContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (track.isSourceLossless) {
                        "Lossless source audio detected. Choose Original, WAV, or FLAC to keep full lossless quality."
                    } else if (state.selectedOutputFormat.isLosslessContainer) {
                        "Source audio is lossy (${track.audioCodecLabel}). Converting to ${state.selectedOutputFormat.label} writes uncompressed/lossless output of the decoded audio without recreating lost detail."
                    } else {
                        "Source audio is ${track.audioCodecLabel}. Choosing Original / Best extracts the track directly with zero quality loss."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (track.isSourceLossless) turbo.success else turbo.info,
                    modifier = Modifier.padding(10.dp)
                )
            }

            OutlinedTextField(
                value = state.outputBaseNameInput,
                onValueChange = onOutputBaseNameChange,
                label = { Text("Output audio filename (without extension)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("convert_output_name_input")
            )

            Text("Output Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioOutputFormat.entries.forEach { fmt ->
                    val (isSupported, _) = formatSupportLookup(fmt)
                    FilterChip(
                        selected = state.selectedOutputFormat == fmt,
                        onClick = { onSelectOutputFormat(fmt) },
                        label = { Text(if (isSupported) fmt.label else "${fmt.label} (N/A)") },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("convert_format_${fmt.name.lowercase()}")
                    )
                }
            }

            Text(
                text = state.selectedOutputFormat.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!formatSupported && !unsupportedReason.isNullOrBlank()) {
                Surface(
                    color = turbo.warningContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = turbo.warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = unsupportedReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = turbo.warning
                        )
                    }
                }
            }

            if (state.selectedOutputFormat == AudioOutputFormat.M4A ||
                state.selectedOutputFormat == AudioOutputFormat.AAC ||
                state.selectedOutputFormat == AudioOutputFormat.MP3
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Target Audio Quality", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioQualityPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = state.selectedQualityPreset == preset,
                            onClick = { onSelectQualityPreset(preset) },
                            label = { Text(preset.label) },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("convert_quality_${preset.name.lowercase()}")
                        )
                    }
                }
            }

            Button(
                onClick = onStartConversion,
                enabled = track.hasAudioTrack && formatSupported,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("convert_start_button")
            ) {
                Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Extract / Convert to ${state.selectedOutputFormat.label}")
            }
        }
    }
}

@Composable
private fun MediaInspectorHintCard(category: MediaCategoryTab) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = when (category) {
                    MediaCategoryTab.VIDEO -> "Quality Inspection Preview"
                    MediaCategoryTab.AUDIO -> "Audio Stream Inspector"
                    MediaCategoryTab.SOCIAL_LINKS -> "Authorized Platform Check"
                    MediaCategoryTab.CONVERT -> "Audio Track & Format Panel"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = when (category) {
                    MediaCategoryTab.VIDEO -> "Paste a direct video or HLS (.m3u8) URL on the left to inspect real resolutions, codecs, bitrates, and confirm before downloading."
                    MediaCategoryTab.AUDIO -> "Inspect direct MP3, M4A, AAC, FLAC, WAV, or OGG links to verify headers and preserve original audio quality."
                    MediaCategoryTab.SOCIAL_LINKS -> "Paste a YouTube or Instagram link to open it in the official app, browser, or import authorized local exports."
                    MediaCategoryTab.CONVERT -> "Choose a local video or downloaded clip on the left to inspect its audio track and configure output format and quality here."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun VideoQualitySelectionDialog(
    title: String,
    variants: List<VideoVariantOption>,
    selectedVariantId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Select Video Quality")
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                variants.forEach { variant ->
                    val isSelected = variant.id == selectedVariantId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(variant.id) }
                            .testTag("quality_dialog_option_${variant.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(selected = isSelected, onClick = { onSelect(variant.id) })
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = variant.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                val details = buildList {
                                    if (variant.width != null && variant.height != null) add("${variant.width}x${variant.height}")
                                    variant.frameRate?.let { add("${it.toInt()} fps") }
                                    variant.bandwidthBps?.let { add("${it / 1000L} kbps") }
                                    variant.codec?.let { add(it) }
                                    add(variant.containerFormat)
                                    add(if (variant.hasAudio) "Audio" else "Video-only")
                                }
                                Text(
                                    text = details.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
