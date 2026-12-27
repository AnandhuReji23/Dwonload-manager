package com.turbo.download.torrent.engine

import com.turbo.download.torrent.model.TorrentLiveStats
import com.turbo.download.torrent.model.TorrentMixedMode
import com.turbo.download.torrent.model.TorrentSettings
import java.io.File

interface TorrentEngineListener {
    fun onResumeDataReady(infoHash: String, resumeBytes: ByteArray)
    fun onMetadataReceived(infoHash: String, torrentBytes: ByteArray)
    fun onTorrentFinished(infoHash: String)
    fun onTorrentError(infoHash: String, message: String)
    fun onPeerConnectionFailure(infoHash: String, reason: String) {}
}

/**
 * Abstraction over the native BitTorrent session (backed by org.libtorrent4j.SessionManager on Android).
 * Kept completely independent of the HTTP/HTTPS segmented download engine.
 */
interface TorrentEngineBackend {
    val isRunning: Boolean

    fun start(settings: TorrentSettings, listener: TorrentEngineListener)
    fun stop()
    fun applySessionSettings(settings: TorrentSettings)
    fun applyMixedModeAlgorithm(mode: TorrentMixedMode) {}
    fun getActiveMixedMode(): TorrentMixedMode = TorrentMixedMode.PREFER_TCP

    /**
     * Fetches BEP-9 torrent metadata bytes for a magnet link without starting a full download.
     */
    fun fetchMagnetMetadata(magnetUri: String, timeoutSeconds: Int, tempDir: File): ByteArray?

    fun addTorrent(
        infoHash: String,
        torrentFile: File?,
        magnetUri: String?,
        saveDir: File,
        resumeDataFile: File?,
        selectedFileIndices: Set<Int>?,
        totalFileCount: Int,
        maxConnections: Int,
        sequential: Boolean,
        startPaused: Boolean
    ): Boolean

    fun pauseTorrent(infoHash: String)
    fun resumeTorrent(infoHash: String)
    fun removeTorrent(infoHash: String, deleteFiles: Boolean)
    fun setTorrentMaxConnections(infoHash: String, maxConnections: Int)
    fun setFileSelection(infoHash: String, selectedFileIndices: Set<Int>, totalFileCount: Int)
    fun setSequentialDownload(infoHash: String, enabled: Boolean)
    fun requestSaveResumeData(infoHash: String)
    fun forceRecheck(infoHash: String)
    fun reannounceTorrent(infoHash: String) {}
    fun getTorrentStats(infoHash: String): TorrentLiveStats?
}
