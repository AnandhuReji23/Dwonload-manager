package com.turbo.download.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadedFileItem
import com.turbo.download.network.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

data class FinalizedFileResult(
    val finalFilename: String,
    val destinationUri: String,
    val byteCount: Long,
    val destinationLabel: String
)

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long
) : IOException(
    "Insufficient storage space. Required: ${formatStorageBytes(requiredBytes)}, Available: ${formatStorageBytes(availableBytes)}."
)

class StorageDestinationUnavailableException(
    val permissionStatus: StoragePermissionStatus,
    message: String
) : IOException(message)

private fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return String.format(Locale.US, "%.1f %s", value, units[idx])
}

class StorageManager(
    private val context: Context
) {
    private val appContext = context.applicationContext

    private val tempDirectory: File
        get() = File(appContext.filesDir, "turbo_temp").apply {
            if (!exists()) mkdirs()
        }

    private val fallbackDownloadsDirectory: File
        get() = File(
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
            "Download"
        ).apply {
            if (!exists()) mkdirs()
        }

    fun getTempFile(downloadId: Long): File {
        return File(tempDirectory, "turbo_dl_${downloadId}.part")
    }

    fun getAvailableBytes(): Long {
        return runCatching {
            val stat = StatFs(tempDirectory.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    fun evaluateStorageHealth(config: DownloadLocationConfig): StorageHealth {
        if (config.isDefault) {
            val free = getAvailableBytes()
            return StorageHealth(
                isAvailable = true,
                permissionStatus = StoragePermissionStatus.NOT_REQUIRED,
                availableBytes = free,
                statusLabel = "Available",
                detailMessage = "Saving directly to Android public Downloads (Internal Storage / Download)."
            )
        }

        val uriStr = config.treeUri
        if (uriStr.isNullOrBlank()) {
            return StorageHealth(
                isAvailable = false,
                permissionStatus = StoragePermissionStatus.UNAVAILABLE,
                availableBytes = null,
                statusLabel = "Unavailable",
                detailMessage = "Selected custom folder URI is missing. Choose a folder or restore default."
            )
        }

        val treeUri = Uri.parse(uriStr)
        val hasPersistedPermission = appContext.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isWritePermission
        }
        if (!hasPersistedPermission) {
            return StorageHealth(
                isAvailable = false,
                permissionStatus = StoragePermissionStatus.REVOKED,
                availableBytes = null,
                statusLabel = "Permission Revoked",
                detailMessage = "Folder write access was revoked. Re-select the folder or restore Default Download Location."
            )
        }

        val treeDoc = runCatching { DocumentFile.fromTreeUri(appContext, treeUri) }.getOrNull()
        if (treeDoc == null || !treeDoc.exists() || !treeDoc.isDirectory || !treeDoc.canWrite()) {
            val isExternalVolume = isLikelyRemovableSdCard(treeUri)
            val detail = if (isExternalVolume) {
                "Selected SD card or external storage folder is currently unmounted or unavailable."
            } else {
                "Selected download folder no longer exists or is not writable."
            }
            return StorageHealth(
                isAvailable = false,
                permissionStatus = StoragePermissionStatus.UNAVAILABLE,
                availableBytes = null,
                statusLabel = if (isExternalVolume) "SD Card Unavailable" else "Folder Unavailable",
                detailMessage = detail
            )
        }

        val freeBytes = querySafAvailableBytes(treeUri)
        return StorageHealth(
            isAvailable = true,
            permissionStatus = StoragePermissionStatus.GRANTED,
            availableBytes = freeBytes,
            statusLabel = "Available",
            detailMessage = "Custom folder ready with persistent write access."
        )
    }

    fun describeTreeUri(treeUri: Uri): Pair<String, String> {
        val docName = runCatching { DocumentFile.fromTreeUri(appContext, treeUri)?.name }.getOrNull()
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val volumeLabel = when {
            treeDocId.startsWith("primary:", ignoreCase = true) -> "Internal Storage"
            treeDocId.contains(":") -> "SD Card / External"
            else -> "Selected Storage"
        }
        val relativePath = treeDocId.substringAfter(':', "").trim('/')
        val folderDisplay = docName?.takeIf { it.isNotBlank() }
            ?: relativePath.substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "Custom Folder"
        val fullLabel = if (relativePath.isNotBlank()) {
            "$volumeLabel / $relativePath"
        } else {
            "$volumeLabel / $folderDisplay"
        }
        return folderDisplay to fullLabel
    }

    fun ensureEnoughSpace(
        requiredBytes: Long,
        destination: DownloadLocationConfig = DownloadLocationConfig.default(),
        safetyBufferBytes: Long = 32L * 1024L * 1024L
    ) {
        if (!destination.isDefault) {
            val health = evaluateStorageHealth(destination)
            if (!health.isAvailable) {
                throw StorageDestinationUnavailableException(
                    permissionStatus = health.permissionStatus,
                    message = health.detailMessage
                )
            }
            if (requiredBytes > 0L && health.availableBytes != null) {
                val needed = requiredBytes + safetyBufferBytes
                if (health.availableBytes < needed) {
                    throw InsufficientStorageException(requiredBytes, health.availableBytes)
                }
            }
        }
        if (requiredBytes <= 0L) return
        val internalAvailable = getAvailableBytes()
        val needed = requiredBytes + safetyBufferBytes
        if (internalAvailable < needed) {
            throw InsufficientStorageException(requiredBytes = requiredBytes, availableBytes = internalAvailable)
        }
    }

    fun deleteTempFile(tempPath: String?) {
        if (tempPath.isNullOrBlank()) return
        runCatching {
            val file = File(tempPath)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    /**
     * Finalizes a verified staging file into the configured destination.
     * - Default destination: Android public Downloads (Internal Storage / Download) via MediaStore.Downloads (API 29+)
     * - Custom SAF destination: Controlled copy into the persisted SAF folder; NEVER silently falls back to another folder!
     */
    suspend fun finalizeDownload(
        tempFile: File,
        desiredFilename: String,
        mimeType: String,
        customTreeUri: String?
    ): FinalizedFileResult = withContext(Dispatchers.IO) {
        if (!tempFile.exists()) {
            throw IOException("Temporary download file is missing before finalization.")
        }
        val cleanFilename = UrlValidator.sanitizeFilename(desiredFilename)
        val cleanMime = mimeType.ifBlank { "application/octet-stream" }

        // 1. Custom SAF destination (strict: never silently switch to a different folder!)
        if (!customTreeUri.isNullOrBlank()) {
            val config = DownloadLocationConfig(
                destinationType = DestinationType.CUSTOM_SAF,
                treeUri = customTreeUri
            )
            val health = evaluateStorageHealth(config)
            if (!health.isAvailable) {
                throw StorageDestinationUnavailableException(
                    permissionStatus = health.permissionStatus,
                    message = health.detailMessage
                )
            }
            val treeUri = Uri.parse(customTreeUri)
            val treeDir = DocumentFile.fromTreeUri(appContext, treeUri)
                ?: throw StorageDestinationUnavailableException(
                    permissionStatus = StoragePermissionStatus.UNAVAILABLE,
                    message = "Unable to open selected custom folder. Re-select it in Settings."
                )

            val uniqueName = resolveUniqueSafFilename(treeDir, cleanFilename)
            val targetDoc = treeDir.createFile(cleanMime, uniqueName)
                ?: throw IOException("Failed to create file '$uniqueName' in selected folder.")
            try {
                val copied = streamFileToUri(tempFile, targetDoc.uri)
                if (copied != tempFile.length()) {
                    runCatching { targetDoc.delete() }
                    throw IOException("Copied size mismatch ($copied vs ${tempFile.length()} bytes). Incomplete file removed.")
                }
                tempFile.delete()
                val (_, locationLabel) = describeTreeUri(treeUri)
                return@withContext FinalizedFileResult(
                    finalFilename = targetDoc.name ?: uniqueName,
                    destinationUri = targetDoc.uri.toString(),
                    byteCount = copied,
                    destinationLabel = locationLabel
                )
            } catch (e: Exception) {
                runCatching { targetDoc.delete() }
                throw e
            }
        }

        // 2. Default destination: Public Internal Storage / Download via MediaStore.Downloads (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uniqueName = resolveUniqueMediaStoreDownloadFilename(cleanFilename)
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
                put(MediaStore.Downloads.MIME_TYPE, cleanMime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (insertedUri != null) {
                try {
                    val copied = streamFileToUri(tempFile, insertedUri)
                    if (copied != tempFile.length()) {
                        throw IOException("MediaStore write mismatch ($copied vs ${tempFile.length()} bytes).")
                    }
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, doneValues, null, null)
                    tempFile.delete()
                    return@withContext FinalizedFileResult(
                        finalFilename = uniqueName,
                        destinationUri = insertedUri.toString(),
                        byteCount = copied,
                        destinationLabel = DownloadLocationConfig.DEFAULT_LOCATION_PATH
                    )
                } catch (e: Exception) {
                    runCatching { resolver.delete(insertedUri, null, null) }
                    throw e
                }
            }
        }

        // 3. Fallback for pre-Android 10 (API 24-28) or headless Robolectric unit test environments
        val targetFile = resolveUniqueLocalFile(fallbackDownloadsDirectory, cleanFilename)
        val copied = if (tempFile.renameTo(targetFile)) {
            targetFile.length()
        } else {
            val bytes = copyFileBounded(tempFile, targetFile)
            tempFile.delete()
            bytes
        }
        FinalizedFileResult(
            finalFilename = targetFile.name,
            destinationUri = Uri.fromFile(targetFile).toString(),
            byteCount = copied,
            destinationLabel = DownloadLocationConfig.DEFAULT_LOCATION_PATH
        )
    }

    /**
     * Opens a new destination target (MediaStore pending entry or SAF DocumentFile) for direct
     * streamed copying (used by FileCopyManager for Telegram/WhatsApp shared files).
     */
    fun createDestinationTargetForCopy(
        desiredFilename: String,
        mimeType: String,
        destination: DownloadLocationConfig
    ): CopyDestinationTarget {
        val cleanFilename = UrlValidator.sanitizeFilename(desiredFilename)
        val cleanMime = mimeType.ifBlank { "application/octet-stream" }

        if (!destination.isDefault) {
            val health = evaluateStorageHealth(destination)
            if (!health.isAvailable) {
                throw StorageDestinationUnavailableException(
                    permissionStatus = health.permissionStatus,
                    message = health.detailMessage
                )
            }
            val treeUri = Uri.parse(destination.treeUri!!)
            val treeDir = DocumentFile.fromTreeUri(appContext, treeUri)
                ?: throw StorageDestinationUnavailableException(
                    permissionStatus = StoragePermissionStatus.UNAVAILABLE,
                    message = "Unable to access selected custom folder."
                )
            val uniqueName = resolveUniqueSafFilename(treeDir, cleanFilename)
            val created = treeDir.createFile(cleanMime, uniqueName)
                ?: throw IOException("Unable to create '$uniqueName' inside ${destination.displayName}.")
            return CopyDestinationTarget(
                uri = created.uri,
                finalFilename = created.name ?: uniqueName,
                isMediaStorePending = false,
                documentFile = created,
                localFile = null,
                locationLabel = destination.locationPath
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uniqueName = resolveUniqueMediaStoreDownloadFilename(cleanFilename)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
                put(MediaStore.Downloads.MIME_TYPE, cleanMime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val inserted = appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                return CopyDestinationTarget(
                    uri = inserted,
                    finalFilename = uniqueName,
                    isMediaStorePending = true,
                    documentFile = null,
                    localFile = null,
                    locationLabel = DownloadLocationConfig.DEFAULT_LOCATION_PATH
                )
            }
        }

        val localTarget = resolveUniqueLocalFile(fallbackDownloadsDirectory, cleanFilename)
        return CopyDestinationTarget(
            uri = Uri.fromFile(localTarget),
            finalFilename = localTarget.name,
            isMediaStorePending = false,
            documentFile = null,
            localFile = localTarget,
            locationLabel = DownloadLocationConfig.DEFAULT_LOCATION_PATH
        )
    }

    fun publishCopyTarget(target: CopyDestinationTarget) {
        if (target.isMediaStorePending && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            appContext.contentResolver.update(target.uri, values, null, null)
        }
    }

    fun cleanupFailedCopyTarget(target: CopyDestinationTarget) {
        runCatching {
            when {
                target.documentFile != null -> target.documentFile.delete()
                target.localFile != null -> target.localFile.delete()
                target.uri.scheme == "content" -> appContext.contentResolver.delete(target.uri, null, null)
            }
        }
    }

    fun getShareableUri(uriString: String): Uri? {
        val parsed = Uri.parse(uriString)
        return when (parsed.scheme) {
            "content" -> parsed
            "file" -> {
                val file = File(parsed.path ?: return null)
                if (!file.exists()) return null
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            }
            else -> null
        }
    }

    fun buildOpenIntent(uriString: String, mimeType: String): Intent? {
        val shareableUri = getShareableUri(uriString) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareableUri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(uriString: String, mimeType: String, filename: String): Intent? {
        val shareableUri = getShareableUri(uriString) ?: return null
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, shareableUri)
            putExtra(Intent.EXTRA_TITLE, filename)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share $filename").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun listCompletedFiles(completedDownloads: List<DownloadItem>): List<DownloadedFileItem> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<DownloadedFileItem>()
            for (item in completedDownloads) {
                val uriStr = item.destinationUri ?: continue
                if (!existsOnDisk(uriStr)) continue
                result.add(
                    DownloadedFileItem(
                        downloadId = item.id,
                        name = item.filename,
                        uriString = uriStr,
                        sizeBytes = item.totalBytes.coerceAtLeast(item.downloadedBytes),
                        mimeType = item.mimeType,
                        lastModified = item.updatedAt,
                        locationLabel = if (uriStr.startsWith("content://com.android.externalstorage")) {
                            "Custom Folder"
                        } else {
                            DownloadLocationConfig.DEFAULT_LOCATION_PATH
                        },
                        isLocalFile = uriStr.startsWith("file://")
                    )
                )
            }
            result
        }

    suspend fun renameCompletedFile(uriString: String, newName: String): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            val sanitized = UrlValidator.sanitizeFilename(newName)
            val uri = Uri.parse(uriString)
            return@withContext when (uri.scheme) {
                "file" -> {
                    val file = File(uri.path ?: return@withContext null)
                    if (!file.exists()) return@withContext null
                    val target = resolveUniqueLocalFile(file.parentFile ?: fallbackDownloadsDirectory, sanitized)
                    if (file.renameTo(target)) {
                        target.name to Uri.fromFile(target).toString()
                    } else null
                }
                "content" -> {
                    val doc = DocumentFile.fromSingleUri(appContext, uri)
                    if (doc != null && doc.renameTo(sanitized)) {
                        (doc.name ?: sanitized) to doc.uri.toString()
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, sanitized)
                        }
                        val updated = runCatching {
                            appContext.contentResolver.update(uri, values, null, null)
                        }.getOrDefault(0)
                        if (updated > 0) sanitized to uriString else null
                    } else {
                        null
                    }
                }
                else -> null
            }
        }

    suspend fun deleteCompletedFile(uriString: String): Boolean = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        return@withContext when (uri.scheme) {
            "file" -> {
                val file = File(uri.path ?: return@withContext false)
                !file.exists() || file.delete()
            }
            "content" -> {
                val doc = DocumentFile.fromSingleUri(appContext, uri)
                if (doc != null && doc.exists()) {
                    doc.delete()
                } else {
                    runCatching { appContext.contentResolver.delete(uri, null, null) > 0 }
                        .getOrDefault(false)
                }
            }
            else -> false
        }
    }

    private fun isLikelyRemovableSdCard(treeUri: Uri): Boolean {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        return docId.contains(":") && !docId.startsWith("primary:", ignoreCase = true)
    }

    private fun querySafAvailableBytes(treeUri: Uri): Long? {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            if (docId.startsWith("primary:", ignoreCase = true)) {
                return@runCatching getAvailableBytes()
            }
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            appContext.contentResolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                val stat = Os.fstatvfs(pfd.fileDescriptor)
                stat.f_bavail * stat.f_frsize
            }
        }.getOrNull()
    }

    private fun existsOnDisk(uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        return when (uri.scheme) {
            "file" -> File(uri.path ?: return false).exists()
            "content" -> runCatching {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            else -> false
        }
    }

    private fun streamFileToUri(source: File, destinationUri: Uri): Long {
        val buffer = ByteArray(64 * 1024) // Bounded 64 KB buffer
        var totalCopied = 0L
        FileInputStream(source).use { input ->
            val output = appContext.contentResolver.openOutputStream(destinationUri)
                ?: throw IOException("Unable to open output stream for $destinationUri")
            output.use { out ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    totalCopied += read
                }
                out.flush()
            }
        }
        return totalCopied
    }

    private fun copyFileBounded(source: File, target: File): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
                output.flush()
            }
        }
        return total
    }

    private fun resolveUniqueSafFilename(dir: DocumentFile, filename: String): String {
        if (dir.findFile(filename) == null) return filename
        val (base, ext) = splitNameAndExtension(filename)
        var index = 1
        while (index < 10_000) {
            val candidate = if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
            if (dir.findFile(candidate) == null) return candidate
            index++
        }
        return "${base}_${System.currentTimeMillis()}.$ext"
    }

    private fun resolveUniqueMediaStoreDownloadFilename(filename: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return filename
        val existing = mutableSetOf<String>()
        val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/", Environment.DIRECTORY_DOWNLOADS)
        runCatching {
            appContext.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                if (idx >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(idx)?.let { existing.add(it) }
                    }
                }
            }
        }
        if (filename !in existing) return filename
        val (base, ext) = splitNameAndExtension(filename)
        var index = 1
        while (index < 10_000) {
            val candidate = if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
            if (candidate !in existing) return candidate
            index++
        }
        return "${base}_${System.currentTimeMillis()}.$ext"
    }

    private fun resolveUniqueLocalFile(directory: File, filename: String): File {
        var candidate = File(directory, filename)
        if (!candidate.exists()) return candidate
        val (base, ext) = splitNameAndExtension(filename)
        var index = 1
        while (index < 10_000) {
            val name = if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
            candidate = File(directory, name)
            if (!candidate.exists()) return candidate
            index++
        }
        return File(directory, "${base}_${System.currentTimeMillis()}.$ext")
    }

    private fun splitNameAndExtension(filename: String): Pair<String, String> {
        val dot = filename.lastIndexOf('.')
        return if (dot > 0 && dot < filename.lastIndex) {
            filename.substring(0, dot) to filename.substring(dot + 1)
        } else {
            filename to ""
        }
    }

    // --- BitTorrent Storage Integration (Public Downloads + Custom SAF + Multi-File Subfolders) ---

    private val torrentsRootDir: File
        get() = File(appContext.filesDir, "turbo_torrents").apply { if (!exists()) mkdirs() }

    fun getTorrentWorkspaceDir(infoHash: String): File =
        File(File(torrentsRootDir, "data"), infoHash.lowercase()).apply { if (!exists()) mkdirs() }

    fun getTorrentMetaFile(infoHash: String): File =
        File(File(torrentsRootDir, "meta").apply { if (!exists()) mkdirs() }, "${infoHash.lowercase()}.torrent")

    fun getTorrentResumeFile(infoHash: String): File =
        File(File(torrentsRootDir, "resume").apply { if (!exists()) mkdirs() }, "${infoHash.lowercase()}.fastresume")

    fun getTorrentTempDir(): File =
        File(torrentsRootDir, "tmp").apply { if (!exists()) mkdirs() }

    fun deleteTorrentWorkspace(infoHash: String, deleteMetaAndResume: Boolean = true) {
        runCatching { getTorrentWorkspaceDir(infoHash).deleteRecursively() }
        if (deleteMetaAndResume) {
            runCatching { getTorrentMetaFile(infoHash).delete() }
            runCatching { getTorrentResumeFile(infoHash).delete() }
        }
    }

    /**
     * Checks whether a target file or top-level folder with the same name already exists in the
     * selected destination so the confirmation screen can warn the user before overwriting/renaming.
     */
    fun hasExistingDestinationName(name: String, destination: DownloadLocationConfig): Boolean {
        val clean = UrlValidator.sanitizeFilename(name)
        if (!destination.isDefault && !destination.treeUri.isNullOrBlank()) {
            val tree = runCatching { DocumentFile.fromTreeUri(appContext, Uri.parse(destination.treeUri)) }.getOrNull()
            return tree?.findFile(clean) != null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ?"
            return runCatching {
                appContext.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    arrayOf(clean),
                    null
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        }
        return File(fallbackDownloadsDirectory, clean).exists()
    }

    /**
     * Exports completed, piece-verified torrent files from the staging workspace into the user's
     * configured destination (Internal Storage / Download via MediaStore.Downloads or Custom SAF folder).
     * Multi-file torrents automatically create a dedicated subfolder named after the torrent.
     * Staging data is preserved if seeding continues, or cleaned up when seeding stops.
     */
    suspend fun exportCompletedTorrentFiles(
        workspaceDir: File,
        torrentName: String,
        selectedRelativePaths: List<String>,
        isMultiFile: Boolean,
        customTreeUri: String?
    ): List<FinalizedFileResult> = withContext(Dispatchers.IO) {
        val exported = mutableListOf<FinalizedFileResult>()
        val safeFolderName = UrlValidator.sanitizeFilename(torrentName)

        // Locate all actual completed files on disk under workspaceDir
        val filesToExport: List<Pair<File, String>> = if (selectedRelativePaths.isNotEmpty()) {
            selectedRelativePaths.mapNotNull { relPath ->
                val direct = File(workspaceDir, relPath)
                val nested = File(File(workspaceDir, safeFolderName), relPath)
                when {
                    direct.exists() && direct.isFile -> direct to relPath
                    nested.exists() && nested.isFile -> nested to relPath
                    else -> null
                }
            }
        } else {
            workspaceDir.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(".parts") }
                .map { f -> f to f.relativeTo(workspaceDir).path.replace('\\', '/') }
                .toList()
        }

        if (filesToExport.isEmpty()) return@withContext emptyList()

        for ((sourceFile, relPath) in filesToExport) {
            val fileName = UrlValidator.sanitizeFilename(relPath.substringAfterLast('/'))
            val mime = guessMimeTypeForFilename(fileName)
            val subFolderPath = if (isMultiFile) {
                val parentPart = relPath.substringBeforeLast('/', "").trim('/')
                if (parentPart.isBlank()) safeFolderName
                else if (parentPart.startsWith(safeFolderName)) parentPart
                else "$safeFolderName/$parentPart"
            } else {
                ""
            }

            if (!customTreeUri.isNullOrBlank()) {
                val treeUri = Uri.parse(customTreeUri)
                var currentDir = DocumentFile.fromTreeUri(appContext, treeUri) ?: continue
                if (subFolderPath.isNotBlank()) {
                    for (seg in subFolderPath.split('/').filter { it.isNotBlank() }) {
                        val safeSeg = UrlValidator.sanitizeFilename(seg)
                        currentDir = currentDir.findFile(safeSeg)?.takeIf { it.isDirectory }
                            ?: currentDir.createDirectory(safeSeg)
                            ?: currentDir
                    }
                }
                val uniqueName = resolveUniqueSafFilename(currentDir, fileName)
                val created = currentDir.createFile(mime, uniqueName) ?: continue
                val copied = streamFileToUri(sourceFile, created.uri)
                val (_, locationLabel) = describeTreeUri(treeUri)
                exported.add(
                    FinalizedFileResult(
                        finalFilename = created.name ?: uniqueName,
                        destinationUri = created.uri.toString(),
                        byteCount = copied,
                        destinationLabel = if (subFolderPath.isNotBlank()) "$locationLabel / $subFolderPath" else locationLabel
                    )
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relativeMediaPath = if (subFolderPath.isNotBlank()) {
                    "${Environment.DIRECTORY_DOWNLOADS}/$subFolderPath"
                } else {
                    Environment.DIRECTORY_DOWNLOADS
                }
                val uniqueName = resolveUniqueMediaStoreDownloadFilename(fileName)
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativeMediaPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val inserted = appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (inserted != null) {
                    try {
                        val copied = streamFileToUri(sourceFile, inserted)
                        appContext.contentResolver.update(
                            inserted,
                            ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                            null,
                            null
                        )
                        exported.add(
                            FinalizedFileResult(
                                finalFilename = uniqueName,
                                destinationUri = inserted.toString(),
                                byteCount = copied,
                                destinationLabel = if (subFolderPath.isNotBlank()) {
                                    "${DownloadLocationConfig.DEFAULT_LOCATION_PATH} / $subFolderPath"
                                } else {
                                    DownloadLocationConfig.DEFAULT_LOCATION_PATH
                                }
                            )
                        )
                    } catch (_: Exception) {
                        runCatching { appContext.contentResolver.delete(inserted, null, null) }
                    }
                }
            } else {
                val targetDir = if (subFolderPath.isNotBlank()) {
                    File(fallbackDownloadsDirectory, subFolderPath).apply { mkdirs() }
                } else {
                    fallbackDownloadsDirectory
                }
                val targetFile = resolveUniqueLocalFile(targetDir, fileName)
                val copied = copyFileBounded(sourceFile, targetFile)
                exported.add(
                    FinalizedFileResult(
                        finalFilename = targetFile.name,
                        destinationUri = Uri.fromFile(targetFile).toString(),
                        byteCount = copied,
                        destinationLabel = DownloadLocationConfig.DEFAULT_LOCATION_PATH
                    )
                )
            }
        }
        exported
    }

    private fun guessMimeTypeForFilename(filename: String): String {
        return when (filename.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "iso" -> "application/x-iso9660-image"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}

data class CopyDestinationTarget(
    val uri: Uri,
    val finalFilename: String,
    val isMediaStorePending: Boolean,
    val documentFile: DocumentFile?,
    val localFile: File?,
    val locationLabel: String
)
