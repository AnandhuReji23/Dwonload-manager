package com.turbo.download.storage

import android.content.Context
import android.net.Uri
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadItem
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.repository.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class FileCopyDescriptor(
    val sourceUri: Uri,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long
)

enum class FileCopyStatus {
    QUEUED,
    COPYING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class FileCopyTask(
    val id: Long,
    val sourceUri: Uri,
    val sourceApp: String,
    val filename: String,
    val mimeType: String,
    val totalBytes: Long,
    val copiedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: FileCopyStatus = FileCopyStatus.QUEUED,
    val destinationLabel: String,
    val destinationUri: String? = null,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = when {
            status == FileCopyStatus.COMPLETED -> 1f
            totalBytes > 0L -> (copiedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

/**
 * Separate file-copy manager for already-downloaded files shared from Telegram, WhatsApp,
 * and other Android apps via ContentResolver. Never conflated with remote HTTP downloads.
 */
class FileCopyManager(
    context: Context,
    private val storageManager: StorageManager,
    private val repository: DownloadRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idGenerator = AtomicLong(1L)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    private val _copyTasks = MutableStateFlow<List<FileCopyTask>>(emptyList())
    val copyTasks: StateFlow<List<FileCopyTask>> = _copyTasks.asStateFlow()

    fun enqueueCopy(
        descriptor: FileCopyDescriptor,
        desiredFilename: String,
        sourceApp: String,
        destination: DownloadLocationConfig,
        onCompleted: ((FileCopyTask) -> Unit)? = null
    ): Long {
        val taskId = idGenerator.getAndIncrement()
        val initialTask = FileCopyTask(
            id = taskId,
            sourceUri = descriptor.sourceUri,
            sourceApp = sourceApp,
            filename = desiredFilename.ifBlank { descriptor.filename },
            mimeType = descriptor.mimeType,
            totalBytes = descriptor.sizeBytes,
            status = FileCopyStatus.QUEUED,
            destinationLabel = destination.locationPath
        )

        _copyTasks.update { list -> listOf(initialTask) + list }

        val job = scope.launch {
            try {
                val finished = executeCopy(initialTask, destination)
                if (finished != null) {
                    onCompleted?.invoke(finished)
                }
            } finally {
                activeJobs.remove(taskId)
            }
        }
        activeJobs[taskId] = job
        return taskId
    }

    fun cancelCopy(taskId: Long) {
        activeJobs.remove(taskId)?.cancel()
        updateTask(taskId) {
            if (it.status == FileCopyStatus.COMPLETED) it
            else it.copy(status = FileCopyStatus.CANCELLED, speedBytesPerSec = 0L, errorMessage = "Cancelled by user.")
        }
    }

    fun dismissTask(taskId: Long) {
        activeJobs.remove(taskId)?.cancel()
        _copyTasks.update { list -> list.filterNot { it.id == taskId } }
    }

    suspend fun executeCopy(
        task: FileCopyTask,
        destination: DownloadLocationConfig
    ): FileCopyTask? = withContext(Dispatchers.IO) {
        var target: CopyDestinationTarget? = null
        val startTimeMs = System.currentTimeMillis()
        try {
            // 1. Validate destination folder health and available disk space
            val health = storageManager.evaluateStorageHealth(destination)
            if (!health.isAvailable) {
                throw StorageDestinationUnavailableException(health.permissionStatus, health.detailMessage)
            }
            if (task.totalBytes > 0L) {
                storageManager.ensureEnoughSpace(task.totalBytes, destination)
            }

            // 2. Open source stream strictly via ContentResolver
            val inputStream = appContext.contentResolver.openInputStream(task.sourceUri)
                ?: throw IOException("Unable to open shared file from ${task.sourceApp}. Permission may have expired.")

            // 3. Create unique destination entry (MediaStore pending or SAF document)
            target = storageManager.createDestinationTargetForCopy(
                desiredFilename = task.filename,
                mimeType = task.mimeType,
                destination = destination
            )

            updateTask(task.id) {
                it.copy(
                    filename = target.finalFilename,
                    status = FileCopyStatus.COPYING,
                    errorMessage = null
                )
            }

            val outputStream = appContext.contentResolver.openOutputStream(target.uri)
                ?: throw IOException("Unable to open destination file for writing.")

            var copiedBytes = 0L
            var lastReportMs = startTimeMs
            var lastReportedBytes = 0L
            val buffer = ByteArray(64 * 1024) // Bounded 64 KB buffer

            inputStream.use { input ->
                outputStream.use { output ->
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copiedBytes += read

                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 200L) {
                            val dt = (now - lastReportMs).coerceAtLeast(1L)
                            val speed = ((copiedBytes - lastReportedBytes) * 1000L) / dt
                            updateTask(task.id) {
                                it.copy(
                                    copiedBytes = copiedBytes,
                                    speedBytesPerSec = speed
                                )
                            }
                            lastReportMs = now
                            lastReportedBytes = copiedBytes
                        }
                    }
                    output.flush()
                }
            }

            // 4. Verify copied size integrity BEFORE publishing
            updateTask(task.id) {
                it.copy(
                    copiedBytes = copiedBytes,
                    status = FileCopyStatus.VERIFYING,
                    speedBytesPerSec = 0L
                )
            }

            if (task.totalBytes > 0L && copiedBytes != task.totalBytes) {
                throw IOException("File copy verification failed: expected ${task.totalBytes} bytes, copied $copiedBytes bytes.")
            }

            storageManager.publishCopyTarget(target)

            val elapsedMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            val completedTask = task.copy(
                filename = target.finalFilename,
                totalBytes = if (task.totalBytes > 0L) task.totalBytes else copiedBytes,
                copiedBytes = copiedBytes,
                speedBytesPerSec = 0L,
                status = FileCopyStatus.COMPLETED,
                destinationLabel = target.locationLabel,
                destinationUri = target.uri.toString(),
                errorMessage = null
            )
            updateTask(task.id) { completedTask }

            // Record saved file in Room history so it appears in Completed & File Manager immediately
            val recordId = repository.createDownload(
                DownloadItem(
                    url = "shared://${task.sourceApp.lowercase().replace(" ", "_")}/${target.finalFilename}",
                    filename = target.finalFilename,
                    mimeType = task.mimeType,
                    totalBytes = completedTask.totalBytes,
                    downloadedBytes = copiedBytes,
                    status = DownloadStatus.COMPLETED,
                    destinationUri = target.uri.toString(),
                    elapsedMs = elapsedMs,
                    connectionMode = ConnectionMode.DYNAMIC,
                    actualConnectionCount = 1,
                    supportsRange = false,
                    customDestinationTreeUri = destination.treeUri
                )
            )
            repository.markCompleted(
                downloadId = recordId,
                finalBytes = copiedBytes,
                destinationUri = target.uri.toString(),
                finalFilename = target.finalFilename,
                verifiedSha256 = null,
                elapsedMs = elapsedMs
            )

            completedTask
        } catch (ce: CancellationException) {
            target?.let { storageManager.cleanupFailedCopyTarget(it) }
            updateTask(task.id) {
                it.copy(status = FileCopyStatus.CANCELLED, speedBytesPerSec = 0L, errorMessage = "File copy cancelled.")
            }
            throw ce
        } catch (e: Throwable) {
            target?.let { storageManager.cleanupFailedCopyTarget(it) }
            val message = when (e) {
                is StorageDestinationUnavailableException -> e.message
                is InsufficientStorageException -> e.message
                is SecurityException -> "Permission denied reading shared file from ${task.sourceApp}."
                else -> e.message ?: "File copy failed."
            }
            updateTask(task.id) {
                it.copy(
                    status = FileCopyStatus.FAILED,
                    speedBytesPerSec = 0L,
                    errorMessage = message
                )
            }
            null
        }
    }

    private fun updateTask(taskId: Long, transform: (FileCopyTask) -> FileCopyTask) {
        _copyTasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }
}
