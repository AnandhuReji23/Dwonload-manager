package com.turbo.download.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.media.MediaConversionStatus
import com.turbo.download.media.MediaConversionTask
import com.turbo.download.ui.adaptive.rememberReducedMotion
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@Composable
fun DownloadCard(
    item: DownloadItem,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
    onShareFile: (() -> Unit)? = null,
    onCopyUrl: (() -> Unit)? = null,
    queuePosition: Int? = null,
    onCyclePriority: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val turboColors = LocalTurboColors.current
    val clipboard = LocalClipboardManager.current
    val reducedMotion = rememberReducedMotion()
    var showMoreMenu by remember { mutableStateOf(false) }

    val animatedProgress by animateFloatAsState(
        targetValue = item.progressFraction,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 260),
        label = "download_progress"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("download_card_${item.id}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turboColors.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FileTypeAvatar(filename = item.filename, mimeType = item.mimeType)

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.filename,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(status = item.status)
                        val qualityBadge = item.selectedQuality ?: item.audioFormat
                        if (!qualityBadge.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = qualityBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        val sizeText = if (item.totalBytes > 0L) {
                            "${Formatters.formatBytes(item.downloadedBytes)} / ${Formatters.formatBytes(item.totalBytes)}"
                        } else {
                            Formatters.formatBytes(item.downloadedBytes)
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Action controls (strictly >= 48dp touch targets; NO connection controls on cards)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    when (item.status) {
                        DownloadStatus.DOWNLOADING,
                        DownloadStatus.CONNECTING,
                        DownloadStatus.QUEUED -> {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("pause_button_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Pause,
                                    contentDescription = "Pause download",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        DownloadStatus.PAUSED -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("resume_button_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = "Resume download",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        DownloadStatus.FAILED,
                        DownloadStatus.CANCELLED -> {
                            IconButton(
                                onClick = onRetry,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("retry_button_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "Retry download",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        DownloadStatus.COMPLETED -> {
                            if (onOpenFile != null) {
                                IconButton(
                                    onClick = onOpenFile,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("open_file_button_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.OpenInNew,
                                        contentDescription = "Open file",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        DownloadStatus.ASSEMBLING,
                        DownloadStatus.VERIFYING -> Unit
                    }

                    // Overflow More Actions menu (Cancel/Remove, Share, Copy URL, Details)
                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("more_actions_button_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "More actions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Details") },
                                leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    onClick()
                                }
                            )
                            if (item.status == DownloadStatus.COMPLETED && onShareFile != null) {
                                DropdownMenuItem(
                                    text = { Text("Share File") },
                                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onShareFile()
                                    }
                                )
                            }
                            if (item.url.startsWith("http", ignoreCase = true)) {
                                DropdownMenuItem(
                                    text = { Text("Copy URL") },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        clipboard.setText(AnnotatedString(item.url))
                                        onCopyUrl?.invoke()
                                    }
                                )
                            }
                            if (item.status != DownloadStatus.ASSEMBLING && item.status != DownloadStatus.VERIFYING) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (item.status == DownloadStatus.COMPLETED ||
                                                item.status == DownloadStatus.FAILED ||
                                                item.status == DownloadStatus.CANCELLED
                                            ) "Remove" else "Cancel Download",
                                            color = turboColors.danger
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (item.status == DownloadStatus.COMPLETED ||
                                                item.status == DownloadStatus.FAILED ||
                                                item.status == DownloadStatus.CANCELLED
                                            ) Icons.Outlined.DeleteOutline else Icons.Outlined.Close,
                                            contentDescription = null,
                                            tint = turboColors.danger
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onCancel()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Queue Position, Priority & Manual Reorder Strip (for Queued downloads)
            if (item.status == DownloadStatus.QUEUED && (queuePosition != null || onCyclePriority != null || onMoveUp != null || onMoveDown != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (queuePosition != null) {
                            Text(
                                text = "Queue #$queuePosition",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        PriorityPill(
                            priority = item.priority,
                            onClick = onCyclePriority,
                            modifier = Modifier.testTag("priority_pill_${item.id}")
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (onMoveUp != null) {
                            IconButton(
                                onClick = onMoveUp,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("queue_move_up_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "Move up in queue",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (onMoveDown != null) {
                            IconButton(
                                onClick = onMoveDown,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("queue_move_down_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDownward,
                                    contentDescription = "Move down in queue",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Progress bar (determinate when total size is known; indeterminate while connecting or unknown size)
            if (item.status != DownloadStatus.COMPLETED) {
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                val indicatorColor = when (item.status) {
                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> turboColors.danger
                    DownloadStatus.PAUSED -> turboColors.warning
                    else -> MaterialTheme.colorScheme.secondary
                }

                if ((item.status == DownloadStatus.CONNECTING || item.status == DownloadStatus.VERIFYING || item.status == DownloadStatus.ASSEMBLING) ||
                    (item.status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0L)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = indicatorColor,
                        trackColor = trackColor,
                        strokeCap = StrokeCap.Round
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = indicatorColor,
                        trackColor = trackColor,
                        strokeCap = StrokeCap.Round
                    )
                }
            }

            // Bottom telemetry line: real speed, ETA, percentage
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    DownloadStatus.DOWNLOADING -> {
                        Text(
                            text = Formatters.formatSpeed(item.currentSpeedBytesPerSec),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = MonoMetricsFont,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = if (item.totalBytes > 0L) {
                                "${item.progressPercent}%  •  ETA ${Formatters.formatEta(item.etaSeconds)}"
                            } else {
                                "Streaming"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DownloadStatus.FAILED -> {
                        Text(
                            text = item.errorMessage ?: "Download failed",
                            style = MaterialTheme.typography.bodySmall,
                            color = turboColors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    DownloadStatus.PAUSED -> {
                        Text(
                            text = item.errorMessage ?: "Paused at ${item.progressPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${item.progressPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = turboColors.warning
                        )
                    }

                    DownloadStatus.COMPLETED -> {
                        Text(
                            text = "Completed ${Formatters.formatTimestamp(item.updatedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "100%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = turboColors.success
                        )
                    }

                    else -> {
                        Text(
                            text = item.errorMessage ?: statusDescription(item.status),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${item.progressPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPill(status: DownloadStatus) {
    val turbo = LocalTurboColors.current
    val (label, bg, fg) = when (status) {
        DownloadStatus.DOWNLOADING -> Triple("Downloading", turbo.infoContainer, turbo.info)
        DownloadStatus.CONNECTING -> Triple("Connecting", turbo.infoContainer, turbo.info)
        DownloadStatus.QUEUED -> Triple("Queued", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        DownloadStatus.PAUSED -> Triple("Paused", turbo.warningContainer, turbo.warning)
        DownloadStatus.ASSEMBLING -> Triple("Finalizing", turbo.infoContainer, turbo.info)
        DownloadStatus.VERIFYING -> Triple("Verifying", turbo.infoContainer, turbo.info)
        DownloadStatus.COMPLETED -> Triple("Completed", turbo.successContainer, turbo.success)
        DownloadStatus.FAILED -> Triple("Failed", turbo.dangerContainer, turbo.danger)
        DownloadStatus.CANCELLED -> Triple("Cancelled", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun FileTypeAvatar(
    filename: String,
    mimeType: String,
    modifier: Modifier = Modifier
) {
    val icon = fileTypeIcon(filename, mimeType)
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp)
        )
    }
}

fun fileTypeIcon(filename: String, mimeType: String): ImageVector {
    val lower = filename.lowercase()
    return when {
        mimeType.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") ->
            Icons.Outlined.VideoFile
        mimeType.startsWith("audio/") || lower.endsWith(".mp3") || lower.endsWith(".flac") || lower.endsWith(".wav") ->
            Icons.Outlined.AudioFile
        mimeType.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".webp") ->
            Icons.Outlined.Image
        lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") || lower.endsWith(".tar") || lower.endsWith(".gz") ->
            Icons.Outlined.FolderZip
        mimeType == "application/pdf" || lower.endsWith(".pdf") || lower.endsWith(".doc") || lower.endsWith(".docx") || lower.endsWith(".txt") ->
            Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun statusDescription(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "Waiting in download queue..."
    DownloadStatus.CONNECTING -> "Connecting to server and checking range support..."
    DownloadStatus.ASSEMBLING -> "Finalizing file to storage..."
    DownloadStatus.VERIFYING -> "Verifying downloaded file integrity..."
    DownloadStatus.CANCELLED -> "Download was cancelled"
    else -> ""
}

@Composable
fun FileCopyTaskCard(
    task: com.turbo.download.storage.FileCopyTask,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = task.progressFraction,
        animationSpec = tween(durationMillis = 220),
        label = "file_copy_progress"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("file_copy_card_${task.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FileTypeAvatar(filename = task.filename, mimeType = task.mimeType)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.filename,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Copy from ${task.sourceApp} • ${task.destinationLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when (task.status) {
                    com.turbo.download.storage.FileCopyStatus.QUEUED,
                    com.turbo.download.storage.FileCopyStatus.COPYING,
                    com.turbo.download.storage.FileCopyStatus.VERIFYING -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Cancel copy")
                        }
                    }
                    com.turbo.download.storage.FileCopyStatus.COMPLETED -> {
                        if (onOpenFile != null) {
                            IconButton(
                                onClick = onOpenFile,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.Outlined.OpenInNew,
                                    contentDescription = "Open copied file",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss")
                        }
                    }
                    else -> {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }

            if (task.status != com.turbo.download.storage.FileCopyStatus.COMPLETED) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (task.status == com.turbo.download.storage.FileCopyStatus.FAILED) {
                        turbo.danger
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val leftText = when (task.status) {
                    com.turbo.download.storage.FileCopyStatus.COPYING ->
                        "${Formatters.formatBytes(task.copiedBytes)} / ${Formatters.formatBytes(task.totalBytes)} • ${Formatters.formatSpeed(task.speedBytesPerSec)}"
                    com.turbo.download.storage.FileCopyStatus.VERIFYING -> "Verifying copied file size..."
                    com.turbo.download.storage.FileCopyStatus.COMPLETED ->
                        "Copied ${Formatters.formatBytes(task.copiedBytes)} successfully"
                    com.turbo.download.storage.FileCopyStatus.FAILED -> task.errorMessage ?: "File copy failed"
                    com.turbo.download.storage.FileCopyStatus.CANCELLED -> "Copy cancelled"
                    com.turbo.download.storage.FileCopyStatus.QUEUED -> "Preparing file copy..."
                }
                Text(
                    text = leftText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (task.status == com.turbo.download.storage.FileCopyStatus.FAILED) {
                        turbo.danger
                    } else if (task.status == com.turbo.download.storage.FileCopyStatus.COMPLETED) {
                        turbo.success
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${task.progressPercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PriorityPill(
    priority: DownloadPriority,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val (bg, fg) = when (priority) {
        DownloadPriority.HIGH -> turbo.warningContainer to turbo.warning
        DownloadPriority.NORMAL -> turbo.infoContainer to turbo.info
        DownloadPriority.LOW -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    ) {
        Text(
            text = "Priority: ${priority.label}",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun MediaConversionTaskCard(
    task: MediaConversionTask,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
    onShareFile: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = task.progressFraction,
        animationSpec = tween(durationMillis = 200),
        label = "conversion_progress"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("conversion_card_${task.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.outputFilename,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${task.outputFormat.label} • From ${task.sourceName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when (task.status) {
                    MediaConversionStatus.QUEUED,
                    MediaConversionStatus.EXTRACTING,
                    MediaConversionStatus.CONVERTING,
                    MediaConversionStatus.FINALIZING -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cancel_conversion_${task.id}")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Cancel conversion")
                        }
                    }

                    MediaConversionStatus.COMPLETED -> {
                        if (onShareFile != null) {
                            IconButton(
                                onClick = onShareFile,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.Outlined.Share,
                                    contentDescription = "Share audio file",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        if (onOpenFile != null) {
                            IconButton(
                                onClick = onOpenFile,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.Outlined.OpenInNew,
                                    contentDescription = "Open audio file",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss")
                        }
                    }

                    MediaConversionStatus.FAILED,
                    MediaConversionStatus.CANCELLED -> {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }

            if (task.status != MediaConversionStatus.COMPLETED) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (task.status == MediaConversionStatus.FAILED) turbo.danger else MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.errorMessage ?: task.statusNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (task.status) {
                        MediaConversionStatus.FAILED -> turbo.danger
                        MediaConversionStatus.COMPLETED -> turbo.success
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (task.status == MediaConversionStatus.COMPLETED && task.outputSizeBytes > 0L) {
                        Formatters.formatBytes(task.outputSizeBytes)
                    } else {
                        "${task.progressPercent}%"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoMetricsFont),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


