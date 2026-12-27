package com.turbo.download.ui.filemanager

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.turbo.download.domain.model.DownloadedFileItem
import com.turbo.download.ui.FileCategoryFilter
import com.turbo.download.ui.FileSortOrder
import com.turbo.download.ui.FileViewMode
import com.turbo.download.ui.adaptive.LocalTurboAdaptiveSpec
import com.turbo.download.ui.components.EmptyStateCard
import com.turbo.download.ui.components.FileTypeAvatar
import com.turbo.download.ui.components.Formatters
import com.turbo.download.ui.theme.LocalTurboColors
import com.turbo.download.ui.theme.MonoMetricsFont

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileManagerScreen(
    files: List<DownloadedFileItem>,
    sortOrder: FileSortOrder,
    categoryFilter: FileCategoryFilter,
    viewMode: FileViewMode,
    searchQuery: String,
    downloadLocationLabel: String,
    onSortChange: (FileSortOrder) -> Unit,
    onCategoryFilterChange: (FileCategoryFilter) -> Unit,
    onViewModeChange: (FileViewMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenFile: (DownloadedFileItem) -> Unit,
    onShareFile: (DownloadedFileItem) -> Unit,
    onRenameFile: (DownloadedFileItem, String) -> Unit,
    onDeleteFile: (DownloadedFileItem) -> Unit,
    onOpenDownloadLocation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    val adaptive = LocalTurboAdaptiveSpec.current
    var fileToRename by remember { mutableStateOf<DownloadedFileItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var fileToDelete by remember { mutableStateOf<DownloadedFileItem?>(null) }
    var fileDetails by remember { mutableStateOf<DownloadedFileItem?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.maxContentWidth)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = adaptive.horizontalPadding, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "File Manager",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = downloadLocationLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                onViewModeChange(
                                    if (viewMode == FileViewMode.LIST) FileViewMode.GRID else FileViewMode.LIST
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("file_view_mode_toggle")
                        ) {
                            Icon(
                                imageVector = if (viewMode == FileViewMode.LIST) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda,
                                contentDescription = if (viewMode == FileViewMode.LIST) "Switch to grid view" else "Switch to list view"
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenDownloadLocation,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("open_location_button")
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Folder")
                        }
                    }
                }

                // Search bar + Sort chips (side-by-side on large tablets, stacked on phones)
                if (adaptive.isTabletOrFoldable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FileSearchField(
                            query = searchQuery,
                            onQueryChange = onSearchChange,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileSortOrder.entries.forEach { order ->
                                FileSortChip(
                                    order = order,
                                    selected = sortOrder == order,
                                    onClick = { onSortChange(order) }
                                )
                            }
                        }
                    }
                } else {
                    FileSearchField(
                        query = searchQuery,
                        onQueryChange = onSearchChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(FileSortOrder.entries) { order ->
                            FileSortChip(
                                order = order,
                                selected = sortOrder == order,
                                onClick = { onSortChange(order) }
                            )
                        }
                    }
                }

                // File-Type Category Filter Chips
                if (adaptive.useScrollableCategoryTabs) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(FileCategoryFilter.entries) { category ->
                            FileCategoryChip(
                                category = category,
                                selected = categoryFilter == category,
                                onClick = { onCategoryFilterChange(category) }
                            )
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FileCategoryFilter.entries.forEach { category ->
                            FileCategoryChip(
                                category = category,
                                selected = categoryFilter == category,
                                onClick = { onCategoryFilterChange(category) }
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = adaptive.horizontalPadding,
                    end = adaptive.horizontalPadding,
                    bottom = if (adaptive.isCompactPhone) 96.dp else 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (files.isEmpty()) {
                    item(key = "files_empty") {
                        EmptyStateCard(
                            icon = Icons.Outlined.Folder,
                            title = if (searchQuery.isBlank() && categoryFilter == FileCategoryFilter.ALL) {
                                "No downloaded files yet"
                            } else {
                                "No matching files"
                            },
                            subtitle = if (searchQuery.isBlank() && categoryFilter == FileCategoryFilter.ALL) {
                                "Completed downloads appear here where you can open, share, inspect, rename, or delete them."
                            } else {
                                "Try switching file category or clearing the search keyword."
                            }
                        )
                    }
                } else if (viewMode == FileViewMode.GRID) {
                    val cols = adaptive.fileGridColumns.coerceAtLeast(1)
                    val rows = files.chunked(cols)
                    items(
                        items = rows,
                        key = { row -> "grid_${row.first().uriString}" }
                    ) { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            rowItems.forEach { file ->
                                FileGridCard(
                                    file = file,
                                    onDetails = { fileDetails = file },
                                    onOpen = { onOpenFile(file) },
                                    onShare = { onShareFile(file) },
                                    onRename = {
                                        fileToRename = file
                                        renameInput = file.name
                                    },
                                    onDelete = { fileToDelete = file },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(cols - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    val listCols = if (adaptive.downloadGridColumns >= 2) 2 else 1
                    if (listCols == 1) {
                        items(items = files, key = { it.uriString }) { file ->
                            FileListCard(
                                file = file,
                                onDetails = { fileDetails = file },
                                onOpen = { onOpenFile(file) },
                                onShare = { onShareFile(file) },
                                onRename = {
                                    fileToRename = file
                                    renameInput = file.name
                                },
                                onDelete = { fileToDelete = file }
                            )
                        }
                    } else {
                        val rows = files.chunked(listCols)
                        items(
                            items = rows,
                            key = { row -> "list_${row.first().uriString}" }
                        ) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                rowItems.forEach { file ->
                                    FileListCard(
                                        file = file,
                                        onDetails = { fileDetails = file },
                                        onOpen = { onOpenFile(file) },
                                        onShare = { onShareFile(file) },
                                        onRename = {
                                            fileToRename = file
                                            renameInput = file.name
                                        },
                                        onDelete = { fileToDelete = file },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(listCols - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    // File Details Modal Dialog
    val detailItem = fileDetails
    if (detailItem != null) {
        AlertDialog(
            onDismissRequest = { fileDetails = null },
            title = {
                Text(
                    text = detailItem.name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FileDetailRow("File Type", Formatters.shortFileType(detailItem.name, detailItem.mimeType))
                    FileDetailRow("MIME Type", detailItem.mimeType.ifBlank { "application/octet-stream" })
                    FileDetailRow("Size", Formatters.formatBytes(detailItem.sizeBytes))
                    FileDetailRow("Location", detailItem.locationLabel)
                    FileDetailRow("Modified", Formatters.formatTimestamp(detailItem.lastModified))
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onShareFile(detailItem)
                            fileDetails = null
                        }
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }
                    Button(
                        onClick = {
                            onOpenFile(detailItem)
                            fileDetails = null
                        }
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { fileDetails = null }) {
                    Text("Close")
                }
            }
        )
    }

    // Rename Dialog
    val renaming = fileToRename
    if (renaming != null) {
        AlertDialog(
            onDismissRequest = { fileToRename = null },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New file name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInput.isNotBlank()) {
                            onRenameFile(renaming, renameInput.trim())
                        }
                        fileToRename = null
                    }
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete Confirmation Dialog
    val deleting = fileToDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Delete File?") },
            text = {
                Text("Permanently remove \"${deleting.name}\" from storage and download history?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFile(deleting)
                        fileToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = turbo.danger)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun FileSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.testTag("file_search_input"),
        placeholder = { Text("Search downloaded files...") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun FileSortChip(
    order: FileSortOrder,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(order.label) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier.testTag("sort_${order.name.lowercase()}")
    )
}

@Composable
private fun FileCategoryChip(
    category: FileCategoryFilter,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(category.label) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondary,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondary
        ),
        modifier = Modifier.testTag("file_category_${category.name.lowercase()}")
    )
}

@Composable
private fun FileListCard(
    file: DownloadedFileItem,
    onDetails: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable(onClick = onDetails)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FileTypeAvatar(filename = file.name, mimeType = file.mimeType)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = Formatters.shortFileType(file.name, file.mimeType),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = "${Formatters.formatBytes(file.sizeBytes)} • ${Formatters.formatTimestamp(file.lastModified)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = file.locationLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onDetails, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.Info, contentDescription = "File details")
                    }
                    IconButton(onClick = onOpen, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = "Open file", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onShare, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share file", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onRename, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "Rename file")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete file", tint = turbo.danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileGridCard(
    file: DownloadedFileItem,
    onDetails: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val turbo = LocalTurboColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, turbo.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onDetails)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileTypeAvatar(filename = file.name, mimeType = file.mimeType)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = Formatters.shortFileType(file.name, file.mimeType),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Text(
                text = file.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = Formatters.formatBytes(file.sizeBytes),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoMetricsFont),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = "Open file", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share file", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "Rename file", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete file", tint = turbo.danger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun FileDetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoMetricsFont),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
