package com.turbo.download.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.turbo.download.settings.SettingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DownloadLocationRepository(
    context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val storageManager: StorageManager
) {
    private val appContext = context.applicationContext

    val locationConfigFlow: Flow<DownloadLocationConfig> = settingsDataStore.settingsFlow.map { settings ->
        if (settings.destinationType == DestinationType.CUSTOM_SAF && !settings.customTreeUri.isNullOrBlank()) {
            val baseConfig = DownloadLocationConfig(
                destinationType = DestinationType.CUSTOM_SAF,
                displayName = settings.customFolderDisplayName ?: settings.downloadLocation,
                locationPath = settings.downloadLocation,
                treeUri = settings.customTreeUri,
                permissionStatus = settings.storagePermissionStatus
            )
            val liveHealth = storageManager.evaluateStorageHealth(baseConfig)
            baseConfig.copy(permissionStatus = liveHealth.permissionStatus)
        } else {
            DownloadLocationConfig.default()
        }
    }

    suspend fun getCurrentLocationConfig(): DownloadLocationConfig {
        val settings = settingsDataStore.getCurrentSettings()
        return if (settings.destinationType == DestinationType.CUSTOM_SAF && !settings.customTreeUri.isNullOrBlank()) {
            val baseConfig = DownloadLocationConfig(
                destinationType = DestinationType.CUSTOM_SAF,
                displayName = settings.customFolderDisplayName ?: settings.downloadLocation,
                locationPath = settings.downloadLocation,
                treeUri = settings.customTreeUri,
                permissionStatus = settings.storagePermissionStatus
            )
            val liveHealth = storageManager.evaluateStorageHealth(baseConfig)
            baseConfig.copy(permissionStatus = liveHealth.permissionStatus)
        } else {
            DownloadLocationConfig.default()
        }
    }

    fun evaluateHealth(config: DownloadLocationConfig): StorageHealth {
        return storageManager.evaluateStorageHealth(config)
    }

    suspend fun selectCustomFolder(treeUri: Uri): Result<DownloadLocationConfig> {
        return runCatching {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, takeFlags)

            val (folderName, fullPathLabel) = storageManager.describeTreeUri(treeUri)
            val candidate = DownloadLocationConfig(
                destinationType = DestinationType.CUSTOM_SAF,
                displayName = folderName,
                locationPath = fullPathLabel,
                treeUri = treeUri.toString(),
                permissionStatus = StoragePermissionStatus.GRANTED
            )
            val health = storageManager.evaluateStorageHealth(candidate)
            if (!health.isAvailable) {
                throw StorageDestinationUnavailableException(health.permissionStatus, health.detailMessage)
            }

            settingsDataStore.setCustomDownloadLocation(
                displayName = folderName,
                locationPath = fullPathLabel,
                treeUri = treeUri.toString(),
                permissionStatus = health.permissionStatus
            )
            candidate.copy(permissionStatus = health.permissionStatus)
        }
    }

    suspend fun restoreDefaultLocation(): DownloadLocationConfig {
        settingsDataStore.restoreDefaultDownloadLocation()
        return DownloadLocationConfig.default()
    }
}
