package com.turbo.download.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.DownloadLocationRepository
import com.turbo.download.storage.StorageHealth
import com.turbo.download.storage.StoragePermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StorageSettingsUiState(
    val locationConfig: DownloadLocationConfig = DownloadLocationConfig.default(),
    val storageHealth: StorageHealth = StorageHealth(
        isAvailable = true,
        permissionStatus = StoragePermissionStatus.NOT_REQUIRED,
        availableBytes = null,
        statusLabel = "Available",
        detailMessage = "Saving directly to Internal Storage / Download."
    ),
    val alwaysConfirmBeforeDownload: Boolean = true,
    val lastStatusMessage: String? = null
)

class StorageSettingsViewModel(
    private val locationRepository: DownloadLocationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageSettingsUiState())
    val uiState: StateFlow<StorageSettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            locationRepository.locationConfigFlow.collect { config ->
                val health = locationRepository.evaluateHealth(config)
                _uiState.update {
                    it.copy(
                        locationConfig = config,
                        storageHealth = health,
                        alwaysConfirmBeforeDownload = true
                    )
                }
            }
        }
    }

    fun refreshStorageHealth() {
        viewModelScope.launch {
            val config = locationRepository.getCurrentLocationConfig()
            val health = locationRepository.evaluateHealth(config)
            _uiState.update {
                it.copy(locationConfig = config, storageHealth = health)
            }
        }
    }

    fun onCustomFolderSelected(treeUri: Uri, onFeedback: (String) -> Unit) {
        viewModelScope.launch {
            val result = locationRepository.selectCustomFolder(treeUri)
            result.fold(
                onSuccess = { updated ->
                    val health = locationRepository.evaluateHealth(updated)
                    _uiState.update {
                        it.copy(
                            locationConfig = updated,
                            storageHealth = health,
                            lastStatusMessage = "Download location updated to ${updated.locationPath}"
                        )
                    }
                    onFeedback("Download location set to ${updated.locationPath}")
                },
                onFailure = { error ->
                    val msg = error.message ?: "Selected folder is unavailable or cannot be written to."
                    _uiState.update { it.copy(lastStatusMessage = msg) }
                    onFeedback(msg)
                }
            )
        }
    }

    fun restoreDefaultLocation(onFeedback: (String) -> Unit) {
        viewModelScope.launch {
            val defaultConfig = locationRepository.restoreDefaultLocation()
            val health = locationRepository.evaluateHealth(defaultConfig)
            _uiState.update {
                it.copy(
                    locationConfig = defaultConfig,
                    storageHealth = health,
                    lastStatusMessage = "Restored default location: ${defaultConfig.locationPath}"
                )
            }
            onFeedback("Restored default location: ${defaultConfig.locationPath}")
        }
    }

    class Factory(
        private val locationRepository: DownloadLocationRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StorageSettingsViewModel(locationRepository) as T
        }
    }
}
