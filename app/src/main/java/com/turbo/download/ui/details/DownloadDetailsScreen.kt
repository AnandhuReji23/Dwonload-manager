package com.turbo.download.ui.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.SegmentStatus
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.components.StatusPill
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailsScreen(
    item: DownloadItem?,
    onBack: () -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onOpenFile: (DownloadItem) -> Unit,
    onShareFile: ((DownloadItem) -> Unit)? = null,
    onCopyUrlFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val turbo = LocalTurboColors.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Download Details", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("details_back_button")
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
        if (item == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Download record not found.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 780.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Summary & Progress Card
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
                            StatusPill(status = item.status)
                            Text(
                                text = "${item.progressPercent}%",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = MonoMetricsFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = item.filename,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        LinearProgressIndicator(
                            progress = { item.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = when (item.status) {
                                DownloadStatus.COMPLETED -> turbo.success
                                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> turbo.danger
                                DownloadStatus.PAUSED -> turbo.warning
                                else -> MaterialTheme.colorScheme.secondary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )

                        // Primary Action Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (item.status) {
                                DownloadStatus.DOWNLOADING,
                                DownloadStatus.CONNECTING,
                                DownloadStatus.QUEUED -> {
                                    Button(
                                        onClick = { onPause(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pause")
                                    }
                                    OutlinedButton(
                                        onClick = { onCancel(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Cancel")
                                    }
                                }

                                DownloadStatus.PAUSED -> {
                                    Button(
                                        onClick = { onResume(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Resume")
                                    }
                                    OutlinedButton(
                                        onClick = { onCancel(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Cancel")
                                    }
                                }

                                DownloadStatus.FAILED,
                                DownloadStatus.CANCELLED -> {
                                    Button(
                                        onClick = { onRetry(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                    OutlinedButton(
                                        onClick = { onDelete(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Remove")
                                    }
                                }

                                DownloadStatus.COMPLETED -> {
                                    Button(
                                        onClick = { onOpenFile(item) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open")
                                    }
                                    if (onShareFile != null) {
                                        OutlinedButton(
                                            onClick = { onShareFile(item) },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Share")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { onDelete(item.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(0.9f)
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                }

                                else -> Unit
                            }
                        }
                    }
                }

                // Error Diagnostic Banner (when applicable)
                if (!item.errorMessage.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (item.status == DownloadStatus.FAILED) {
                                turbo.dangerContainer
                            } else {
                                turbo.warningContainer
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            val fg = if (item.status == DownloadStatus.FAILED) turbo.danger else turbo.warning
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (item.status == DownloadStatus.FAILED) "Error Details" else "Status Notice",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = fg
                                )
                                Text(
                                    text = item.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = fg
                                )
                            }
                        }
                    }
                }

                // Complete Real-Time Metrics Table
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
                            text = "Transfer Telemetry",
                            style = MaterialTheme.typography.titleMedium
                        )
                        MetricRow("File Size", Formatters.formatBytes(item.totalBytes))
                        MetricRow("Downloaded", Formatters.formatBytes(item.downloadedBytes))
                        MetricRow(
                            "Remaining",
                            if (item.remainingBytes >= 0L) Formatters.formatBytes(item.remainingBytes) else "Unknown"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        MetricRow("Current Speed", Formatters.formatSpeed(item.currentSpeedBytesPerSec))
                        MetricRow("Average Speed", Formatters.formatSpeed(item.averageSpeedBytesPerSec))
                        MetricRow("Elapsed Time", Formatters.formatElapsed(item.elapsedMs))
                        MetricRow("Estimated Remaining", Formatters.formatEta(item.etaSeconds))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        MetricRow("Priority", item.priority.label)
                        MetricRow("Allocation Mode", item.connectionMode.name)
                        MetricRow("Active Connections", "${item.actualConnectionCount}")
                        MetricRow("HTTP Range Support", if (item.supportsRange) "HTTP 206 Partial Content" else "Single Stream")
                        MetricRow("MIME Type", item.mimeType)
                        if (!item.sourcePlatform.isNullOrBlank()) {
                            MetricRow("Source", item.sourcePlatform)
                        }
                        if (!item.selectedQuality.isNullOrBlank()) {
                            MetricRow("Quality", item.selectedQuality)
                        }
                        if (!item.resolution.isNullOrBlank()) {
                            MetricRow("Resolution", item.resolution)
                        }
                        if (!item.videoCodec.isNullOrBlank()) {
                            MetricRow("Video Codec", item.videoCodec)
                        }
                        if (!item.audioFormat.isNullOrBlank()) {
                            MetricRow("Audio Format", item.audioFormat)
                        }
                        if (item.audioBitrateKbps != null && item.audioBitrateKbps > 0) {
                            MetricRow("Audio Bitrate", "${item.audioBitrateKbps} kbps")
                        }
                        if (item.sampleRateHz != null && item.sampleRateHz > 0) {
                            MetricRow("Sample Rate", String.format("%.1f kHz", item.sampleRateHz / 1000.0))
                        }
                    }
                }

                // Download URL Card with Copy Action
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, turbo.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Download URL", style = MaterialTheme.typography.titleMedium)
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(item.url))
                                    onCopyUrlFeedback()
                                },
                                modifier = Modifier.testTag("copy_url_button")
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy URL")
                            }
                        }
                        Text(
                            text = item.url,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!item.etag.isNullOrBlank()) {
                            Text(
                                text = "ETag: ${item.etag}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!item.lastModified.isNullOrBlank()) {
                            Text(
                                text = "Last-Modified: ${item.lastModified}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // File Integrity Verification Card
                if (item.status == DownloadStatus.COMPLETED || !item.verifiedSha256.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, turbo.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = turbo.success
                                )
                                Text("Integrity Verification", style = MaterialTheme.typography.titleMedium)
                            }
                            val verificationNote = if (!item.expectedSha256.isNullOrBlank() &&
                                item.verifiedSha256.equals(item.expectedSha256, ignoreCase = true)
                            ) {
                                "Cryptographic SHA-256 checksum matched the expected hash."
                            } else {
                                "Expected file size and non-overlapping segment coverage verified (not a cryptographic guarantee unless compared against a trusted SHA-256)."
                            }
                            Text(
                                text = verificationNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!item.verifiedSha256.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "SHA-256: ${item.verifiedSha256}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Read-Only Segment Allocation Map (shows real multi-threaded byte segments)
                if (item.segments.isNotEmpty()) {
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
                                text = "Segment Map (${item.segments.size} segments)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            item.segments.forEach { seg ->
                                SegmentBarRow(segment = seg)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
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

@Composable
private fun SegmentBarRow(segment: DownloadSegment) {
    val turbo = LocalTurboColors.current
    val color = when (segment.status) {
        SegmentStatus.COMPLETED -> turbo.success
        SegmentStatus.DOWNLOADING -> MaterialTheme.colorScheme.secondary
        SegmentStatus.FAILED -> turbo.danger
        SegmentStatus.PAUSED -> turbo.warning
        SegmentStatus.PENDING -> MaterialTheme.colorScheme.outline
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Seg #${segment.segmentIndex + 1} (${Formatters.formatBytes(segment.startByte)}–${
                    if (segment.endByte >= 0L) Formatters.formatBytes(segment.endByte) else "?"
                })",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${(segment.progressFraction * 100f).toInt()}% • ${segment.status.name}",
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(segment.progressFraction.coerceIn(0f, 1f))
                    .height(6.dp)
                    .background(color)
            )
        }
    }
}
