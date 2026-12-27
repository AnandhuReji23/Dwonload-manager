package com.turbo.download.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.AppThemeMode
import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StoragePermissionStatus
import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.torrent.model.TorrentSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.turboSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "turbo_download_settings"
)

class SettingsDataStore(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.turboSettingsDataStore)

    private object Keys {
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val MANUAL_CONNECTION_COUNT = intPreferencesKey("manual_connection_count")
        val MAX_ACTIVE_DOWNLOADS = intPreferencesKey("maximum_active_downloads")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val NOTIFICATION_ENABLED = booleanPreferencesKey("notification_enabled")
        val DESTINATION_TYPE = stringPreferencesKey("destination_type")
        val DOWNLOAD_LOCATION = stringPreferencesKey("download_location")
        val CUSTOM_FOLDER_DISPLAY_NAME = stringPreferencesKey("custom_folder_display_name")
        val CUSTOM_TREE_URI = stringPreferencesKey("custom_tree_uri")
        val STORAGE_PERMISSION_STATUS = stringPreferencesKey("storage_permission_status")
        val ALWAYS_CONFIRM_BEFORE_DOWNLOAD = booleanPreferencesKey("always_confirm_before_download")
        val DYNAMIC_OPTIMIZATION_ENABLED = booleanPreferencesKey("dynamic_optimization_enabled")
        val PREFERRED_VIDEO_QUALITY = stringPreferencesKey("preferred_video_quality")
        val PREFERRED_AUDIO_FORMAT = stringPreferencesKey("preferred_audio_format")
        val THEME_MODE = stringPreferencesKey("theme_mode")

        // Separate BitTorrent Engine Settings (never mixed with HTTP 1..32 threads)
        val TORRENT_PEER_MODE = stringPreferencesKey("torrent_peer_mode")
        val TORRENT_MANUAL_PEERS = intPreferencesKey("torrent_manual_peers_per_torrent")
        val TORRENT_MAX_ACTIVE = intPreferencesKey("torrent_max_active")
        val TORRENT_GLOBAL_PEER_LIMIT = intPreferencesKey("torrent_global_peer_limit")
        val TORRENT_DL_SPEED_LIMIT = longPreferencesKey("torrent_download_speed_limit_bps")
        val TORRENT_UL_SPEED_LIMIT = longPreferencesKey("torrent_upload_speed_limit_bps")
        val TORRENT_SEEDING_ENABLED = booleanPreferencesKey("torrent_seeding_enabled")
        val TORRENT_PAUSE_SEEDING_AFTER_COMPLETE = booleanPreferencesKey("torrent_pause_seeding_after_complete")
        val TORRENT_SEQUENTIAL_DEFAULT = booleanPreferencesKey("torrent_sequential_default")
        val TORRENT_DEFAULT_PRIORITY = intPreferencesKey("torrent_default_priority")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val mode = prefs[Keys.CONNECTION_MODE]?.let {
                runCatching { ConnectionMode.valueOf(it) }.getOrNull()
            } ?: ConnectionMode.DYNAMIC

            val manualCount = ConnectionLimits.sanitizeManualCount(
                prefs[Keys.MANUAL_CONNECTION_COUNT] ?: 8
            )

            val maxActive = (prefs[Keys.MAX_ACTIVE_DOWNLOADS] ?: 3).coerceIn(1, 5)

            val themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { AppThemeMode.valueOf(it) }.getOrNull()
            } ?: AppThemeMode.SYSTEM

            val savedTreeUri = prefs[Keys.CUSTOM_TREE_URI]
            val destinationType = prefs[Keys.DESTINATION_TYPE]?.let {
                runCatching { DestinationType.valueOf(it) }.getOrNull()
            } ?: if (!savedTreeUri.isNullOrBlank()) DestinationType.CUSTOM_SAF else DestinationType.DEFAULT_DOWNLOADS

            val rawLocation = prefs[Keys.DOWNLOAD_LOCATION]
            val normalizedLocation = when {
                destinationType == DestinationType.DEFAULT_DOWNLOADS -> DownloadLocationConfig.DEFAULT_LOCATION_PATH
                rawLocation.isNullOrBlank() || rawLocation == "Downloads/TurboDownload" -> DownloadLocationConfig.DEFAULT_LOCATION_PATH
                else -> rawLocation
            }

            val permStatus = prefs[Keys.STORAGE_PERMISSION_STATUS]?.let {
                runCatching { StoragePermissionStatus.valueOf(it) }.getOrNull()
            } ?: if (destinationType == DestinationType.CUSTOM_SAF) {
                StoragePermissionStatus.GRANTED
            } else {
                StoragePermissionStatus.NOT_REQUIRED
            }

            val torrentPeerMode = prefs[Keys.TORRENT_PEER_MODE]?.let {
                runCatching { TorrentPeerMode.valueOf(it) }.getOrNull()
            } ?: TorrentPeerMode.AUTO

            val torrentSettings = TorrentSettings(
                peerMode = torrentPeerMode,
                manualMaxPeersPerTorrent = TorrentPeerLimits.sanitizeManualPeerCount(
                    prefs[Keys.TORRENT_MANUAL_PEERS] ?: 18
                ),
                maxActiveTorrents = TorrentPeerLimits.sanitizeMaxActiveTorrents(
                    prefs[Keys.TORRENT_MAX_ACTIVE] ?: TorrentPeerLimits.DEFAULT_ACTIVE_TORRENTS
                ),
                globalPeerLimit = TorrentPeerLimits.sanitizeGlobalPeerLimit(
                    prefs[Keys.TORRENT_GLOBAL_PEER_LIMIT] ?: TorrentPeerLimits.DEFAULT_GLOBAL_PEER_LIMIT
                ),
                downloadSpeedLimitBytesPerSec = (prefs[Keys.TORRENT_DL_SPEED_LIMIT] ?: 0L).coerceAtLeast(0L),
                uploadSpeedLimitBytesPerSec = (prefs[Keys.TORRENT_UL_SPEED_LIMIT] ?: 0L).coerceAtLeast(0L),
                seedingEnabled = prefs[Keys.TORRENT_SEEDING_ENABLED] ?: true,
                pauseSeedingAfterCompletion = prefs[Keys.TORRENT_PAUSE_SEEDING_AFTER_COMPLETE] ?: false,
                sequentialDownloadDefault = prefs[Keys.TORRENT_SEQUENTIAL_DEFAULT] ?: false,
                defaultPriority = DownloadPriority.fromWeight(
                    prefs[Keys.TORRENT_DEFAULT_PRIORITY] ?: DownloadPriority.NORMAL.weight
                )
            )

            AppSettings(
                connectionMode = mode,
                manualConnectionCount = manualCount,
                maximumActiveDownloads = maxActive,
                wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
                notificationEnabled = prefs[Keys.NOTIFICATION_ENABLED] ?: true,
                destinationType = destinationType,
                downloadLocation = normalizedLocation,
                customFolderDisplayName = prefs[Keys.CUSTOM_FOLDER_DISPLAY_NAME],
                customTreeUri = if (destinationType == DestinationType.CUSTOM_SAF) savedTreeUri else null,
                storagePermissionStatus = permStatus,
                alwaysConfirmBeforeDownload = prefs[Keys.ALWAYS_CONFIRM_BEFORE_DOWNLOAD] ?: true,
                dynamicOptimizationEnabled = prefs[Keys.DYNAMIC_OPTIMIZATION_ENABLED] ?: true,
                preferredVideoQuality = prefs[Keys.PREFERRED_VIDEO_QUALITY] ?: "Highest Available",
                preferredAudioFormat = prefs[Keys.PREFERRED_AUDIO_FORMAT] ?: "Original / Best Available",
                themeMode = themeMode,
                torrentSettings = torrentSettings
            )
        }

    suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

    suspend fun setConnectionMode(mode: ConnectionMode) {
        dataStore.edit { prefs ->
            prefs[Keys.CONNECTION_MODE] = mode.name
            prefs[Keys.DYNAMIC_OPTIMIZATION_ENABLED] = (mode == ConnectionMode.DYNAMIC)
        }
    }

    suspend fun setManualConnectionCount(count: Int) {
        val valid = ConnectionLimits.sanitizeManualCount(count)
        dataStore.edit { prefs ->
            prefs[Keys.MANUAL_CONNECTION_COUNT] = valid
        }
    }

    suspend fun setMaximumActiveDownloads(maxActive: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.MAX_ACTIVE_DOWNLOADS] = maxActive.coerceIn(1, 5)
        }
    }

    suspend fun setPreferredVideoQuality(quality: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PREFERRED_VIDEO_QUALITY] = quality
        }
    }

    suspend fun setPreferredAudioFormat(format: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PREFERRED_AUDIO_FORMAT] = format
        }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.WIFI_ONLY] = wifiOnly
        }
    }

    suspend fun setNotificationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.NOTIFICATION_ENABLED] = enabled
        }
    }

    suspend fun setCustomDownloadLocation(
        displayName: String,
        locationPath: String,
        treeUri: String,
        permissionStatus: StoragePermissionStatus
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.DESTINATION_TYPE] = DestinationType.CUSTOM_SAF.name
            prefs[Keys.DOWNLOAD_LOCATION] = locationPath
            prefs[Keys.CUSTOM_FOLDER_DISPLAY_NAME] = displayName
            prefs[Keys.CUSTOM_TREE_URI] = treeUri
            prefs[Keys.STORAGE_PERMISSION_STATUS] = permissionStatus.name
        }
    }

    suspend fun restoreDefaultDownloadLocation() {
        dataStore.edit { prefs ->
            prefs[Keys.DESTINATION_TYPE] = DestinationType.DEFAULT_DOWNLOADS.name
            prefs[Keys.DOWNLOAD_LOCATION] = DownloadLocationConfig.DEFAULT_LOCATION_PATH
            prefs[Keys.STORAGE_PERMISSION_STATUS] = StoragePermissionStatus.NOT_REQUIRED.name
            prefs.remove(Keys.CUSTOM_FOLDER_DISPLAY_NAME)
            prefs.remove(Keys.CUSTOM_TREE_URI)
        }
    }

    suspend fun setDownloadLocation(displayLabel: String, customTreeUri: String?) {
        if (customTreeUri.isNullOrBlank()) {
            restoreDefaultDownloadLocation()
        } else {
            setCustomDownloadLocation(
                displayName = displayLabel,
                locationPath = displayLabel,
                treeUri = customTreeUri,
                permissionStatus = StoragePermissionStatus.GRANTED
            )
        }
    }

    suspend fun setDynamicOptimizationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.DYNAMIC_OPTIMIZATION_ENABLED] = enabled
            prefs[Keys.CONNECTION_MODE] = if (enabled) ConnectionMode.DYNAMIC.name else ConnectionMode.MANUAL.name
        }
    }

    suspend fun setThemeMode(themeMode: AppThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
        }
    }

    // --- Separate BitTorrent Settings Setters ---

    suspend fun setTorrentPeerMode(mode: TorrentPeerMode) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_PEER_MODE] = mode.name }
    }

    suspend fun setTorrentManualPeerCount(count: Int) {
        val valid = TorrentPeerLimits.sanitizeManualPeerCount(count)
        dataStore.edit { prefs -> prefs[Keys.TORRENT_MANUAL_PEERS] = valid }
    }

    suspend fun setTorrentMaxActive(maxActive: Int) {
        val valid = TorrentPeerLimits.sanitizeMaxActiveTorrents(maxActive)
        dataStore.edit { prefs -> prefs[Keys.TORRENT_MAX_ACTIVE] = valid }
    }

    suspend fun setTorrentGlobalPeerLimit(limit: Int) {
        val valid = TorrentPeerLimits.sanitizeGlobalPeerLimit(limit)
        dataStore.edit { prefs -> prefs[Keys.TORRENT_GLOBAL_PEER_LIMIT] = valid }
    }

    suspend fun setTorrentDownloadSpeedLimit(bytesPerSec: Long) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_DL_SPEED_LIMIT] = bytesPerSec.coerceAtLeast(0L) }
    }

    suspend fun setTorrentUploadSpeedLimit(bytesPerSec: Long) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_UL_SPEED_LIMIT] = bytesPerSec.coerceAtLeast(0L) }
    }

    suspend fun setTorrentSeedingEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_SEEDING_ENABLED] = enabled }
    }

    suspend fun setTorrentPauseSeedingAfterComplete(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_PAUSE_SEEDING_AFTER_COMPLETE] = enabled }
    }

    suspend fun setTorrentSequentialDefault(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_SEQUENTIAL_DEFAULT] = enabled }
    }

    suspend fun setTorrentDefaultPriority(priority: DownloadPriority) {
        dataStore.edit { prefs -> prefs[Keys.TORRENT_DEFAULT_PRIORITY] = priority.weight }
    }
}
