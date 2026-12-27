package com.turbo.download.torrent.diagnostics

import com.turbo.download.torrent.model.TorrentSettings

data class TorrentDiagnosticsUiState(
    val selectedTorrentId: Long? = null,
    val liveSnapshot: LiveTorrentDiagnosticSnapshot = LiveTorrentDiagnosticSnapshot(),
    val activeTorrentSettings: TorrentSettings = TorrentSettings(),
    val selectedPreset: BenchmarkConfigPreset = BenchmarkConfigPreset.AUTO,
    /** Null means manual stop; otherwise auto-stops recording after target seconds */
    val targetDurationSeconds: Int? = 30,
    val isRecording: Boolean = false,
    val recordingElapsedSeconds: Int = 0,
    val recordingSampleCount: Int = 0,
    /** Locked baseline torrent & network from the first recorded run in this session */
    val sessionTorrentId: Long? = null,
    val sessionTorrentName: String? = null,
    val sessionNetworkType: String? = null,
    val results: List<BenchmarkConfigResult> = emptyList(),
    val fastestStableResult: BenchmarkConfigResult? = null
) {
    val activeEngineConfigLabel: String
        get() = BenchmarkConfigPreset.describeSettings(activeTorrentSettings)

    val selectedPresetMatchesEngine: Boolean
        get() = selectedPreset.matchesSettings(activeTorrentSettings)

    val hasSessionTorrentMismatch: Boolean
        get() = sessionTorrentId != null && selectedTorrentId != null && sessionTorrentId != selectedTorrentId

    val hasSessionNetworkMismatch: Boolean
        get() = sessionNetworkType != null &&
            liveSnapshot.networkType.isNotBlank() &&
            sessionNetworkType != liveSnapshot.networkType
}
