package com.turbo.download.storage

enum class DestinationType {
    DEFAULT_DOWNLOADS,
    CUSTOM_SAF
}

enum class StoragePermissionStatus {
    NOT_REQUIRED,
    GRANTED,
    REVOKED,
    UNAVAILABLE
}

data class DownloadLocationConfig(
    val destinationType: DestinationType = DestinationType.DEFAULT_DOWNLOADS,
    val displayName: String = DEFAULT_DISPLAY_NAME,
    val locationPath: String = DEFAULT_LOCATION_PATH,
    val treeUri: String? = null,
    val permissionStatus: StoragePermissionStatus = StoragePermissionStatus.NOT_REQUIRED
) {
    val isDefault: Boolean
        get() = destinationType == DestinationType.DEFAULT_DOWNLOADS || treeUri.isNullOrBlank()

    companion object {
        const val DEFAULT_DISPLAY_NAME = "Download"
        const val DEFAULT_LOCATION_PATH = "Internal Storage / Download"

        fun default(): DownloadLocationConfig = DownloadLocationConfig()
    }
}

data class StorageHealth(
    val isAvailable: Boolean,
    val permissionStatus: StoragePermissionStatus,
    val availableBytes: Long?,
    val statusLabel: String,
    val detailMessage: String
)
