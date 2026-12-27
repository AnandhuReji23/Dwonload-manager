package com.turbo.download.torrent.engine

import android.util.Log
import com.turbo.download.torrent.model.TorrentLiveStats
import com.turbo.download.torrent.model.TorrentMixedMode
import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentSettings
import com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot
import com.turbo.download.torrent.optimizer.TorrentResourceProfile
import com.turbo.download.torrent.optimizer.TorrentResourceProfiler
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus as LibTorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.BlockTimeoutAlert
import org.libtorrent4j.alerts.HashFailedAlert
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.PeerDisconnectedAlert
import org.libtorrent4j.alerts.PeerErrorAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.alerts.TrackerErrorAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.bdecode_node
import org.libtorrent4j.swig.byte_vector
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.peer_info
import org.libtorrent4j.swig.peer_info_vector
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Production Android BitTorrent engine backed by org.libtorrent4j (libtorrent-rasterbar 2.1.x).
 *
 * Protocol & Performance features:
 * - Peer discovery: DHT (bootstrap routers), PEX (ut_pex built-in), LPD (LSD), UDP + HTTP/HTTPS
 *   multi-trackers (all tiers), UPnP, NAT-PMP, dual-stack IPv4 + IPv6, and forced tracker/DHT/LSD reannounce.
 * - Piece & pipeline optimization: Rarest-first piece selection (when sequential is off),
 *   strict endgame mode, parole mode for corrupt peers, deep outgoing/incoming block request queues,
 *   rate-based choking with optimistic unchoke slots, and adaptive TCP/uTP mixed-mode selection
 *   (prefer_tcp vs peer_proportional) evaluated from real RTT, timeout, and transport telemetry.
 * - Peer hygiene: Fast connect/handshake/request/inactivity timeouts plus active peer turnover
 *   so stalled or unresponsive peers are rotated out in favor of useful peers.
 * - Adaptive memory & disk buffering: Scales disk queue, watermarks, socket buffers, and AIO/hashing
 *   threads from measured device RAM, CPU cores, and flash storage speed tier.
 */
class Libtorrent4jBackend(
    private val resourceProfileProvider: () -> TorrentResourceProfile = {
        TorrentResourceProfiler.computeProfile(
            DeviceHardwareSnapshot(
                totalRamMb = 4096L,
                availableRamMb = 2048L,
                isLowRamDevice = false,
                cpuCores = Runtime.getRuntime().availableProcessors()
            )
        )
    }
) : TorrentEngineBackend {

    companion object {
        private const val TAG = "Libtorrent4jBackend"
        private const val USEFUL_PEER_MIN_BYTES_PER_SEC = 1024L
        private const val DHT_BOOTSTRAP_NODES =
            "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881,dht.libtorrent.org:25401"
    }

    private val sessionLock = Any()
    private var sessionManager: SessionManager? = null
    private var activeListener: TorrentEngineListener? = null
    private var alertListener: AlertListener? = null
    @Volatile
    private var activeMixedMode: TorrentMixedMode = TorrentMixedMode.PREFER_TCP
    private val peerFailureCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val lastAppliedMaxConnections = ConcurrentHashMap<String, Int>()

    override val isRunning: Boolean
        get() = synchronized(sessionLock) {
            sessionManager?.isRunning == true
        }

    override fun start(settings: TorrentSettings, listener: TorrentEngineListener) {
        synchronized(sessionLock) {
            activeListener = listener
            val existing = sessionManager
            if (existing != null && existing.isRunning) {
                applySessionSettings(settings)
                return
            }

            try {
                val sm = SessionManager()
                val al = object : AlertListener {
                    override fun types(): IntArray = intArrayOf(
                        AlertType.SAVE_RESUME_DATA.swig(),
                        AlertType.METADATA_RECEIVED.swig(),
                        AlertType.TORRENT_FINISHED.swig(),
                        AlertType.TORRENT_ERROR.swig(),
                        AlertType.PEER_DISCONNECTED.swig(),
                        AlertType.PEER_ERROR.swig(),
                        AlertType.TRACKER_ERROR.swig(),
                        AlertType.BLOCK_TIMEOUT.swig(),
                        AlertType.HASH_FAILED.swig()
                    )

                    override fun alert(alert: Alert<*>) {
                        handleAlert(alert)
                    }
                }
                sm.addListener(al)

                val sp = buildSettingsPack(settings)
                val params = SessionParams(sp)
                sm.start(params)
                sessionManager = sm
                alertListener = al
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to start libtorrent4j session", t)
            }
        }
    }

    override fun stop() {
        synchronized(sessionLock) {
            val sm = sessionManager ?: return
            try {
                alertListener?.let { sm.removeListener(it) }
                if (sm.isRunning) {
                    sm.stop()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Error stopping libtorrent4j session", t)
            } finally {
                sessionManager = null
                alertListener = null
                activeListener = null
                peerFailureCounts.clear()
                lastAppliedMaxConnections.clear()
            }
        }
    }

    override fun applySessionSettings(settings: TorrentSettings) {
        synchronized(sessionLock) {
            val sm = sessionManager ?: return
            if (!sm.isRunning) return
            runCatching {
                sm.applySettings(buildSettingsPack(settings))
            }.onFailure {
                Log.w(TAG, "Failed applying torrent session settings", it)
            }
        }
    }

    override fun applyMixedModeAlgorithm(mode: TorrentMixedMode) {
        synchronized(sessionLock) {
            if (activeMixedMode == mode && sessionManager?.isRunning == true) return
            activeMixedMode = mode
            val sm = sessionManager ?: return
            if (!sm.isRunning) return
            runCatching {
                val delta = SettingsPack()
                delta.setInteger(
                    settings_pack.int_types.mixed_mode_algorithm.swigValue(),
                    mixedModeSwigValue(mode)
                )
                sm.applySettings(delta)
            }.onFailure {
                Log.w(TAG, "Failed applying mixed_mode_algorithm=$mode", it)
            }
        }
    }

    override fun getActiveMixedMode(): TorrentMixedMode = activeMixedMode

    override fun fetchMagnetMetadata(magnetUri: String, timeoutSeconds: Int, tempDir: File): ByteArray? {
        val sm = synchronized(sessionLock) { sessionManager } ?: return null
        if (!sm.isRunning) return null
        if (!tempDir.exists()) tempDir.mkdirs()
        return runCatching {
            sm.fetchMagnet(magnetUri, timeoutSeconds.coerceIn(5, 60), tempDir)
        }.onFailure {
            Log.w(TAG, "fetchMagnetMetadata failed", it)
        }.getOrNull()
    }

    override fun addTorrent(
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
    ): Boolean {
        val sm = synchronized(sessionLock) { sessionManager } ?: return false
        if (!sm.isRunning) return false
        if (!saveDir.exists()) saveDir.mkdirs()
        val normalizedHash = infoHash.lowercase()

        return try {
            val existing = findHandle(sm, normalizedHash)
            if (existing != null && existing.isValid) {
                configureHandle(
                    infoHash = normalizedHash,
                    handle = existing,
                    maxConnections = maxConnections,
                    selectedFileIndices = selectedFileIndices,
                    totalFileCount = totalFileCount,
                    sequential = sequential
                )
                if (startPaused) existing.pause() else existing.resume()
                return true
            }

            // Build AddTorrentParams (prefer fast-resume if valid on disk)
            val swigParams: add_torrent_params = loadFastResumeParams(resumeDataFile) ?: run {
                if (torrentFile != null && torrentFile.exists()) {
                    val ti = TorrentInfo(torrentFile)
                    val p = AddTorrentParams()
                    p.setTorrentInfo(ti)
                    p.swig()
                } else if (!magnetUri.isNullOrBlank()) {
                    val ec = error_code()
                    val parsed = libtorrent.parse_magnet_uri(magnetUri, ec)
                    if (ec.value() != 0) {
                        Log.w(TAG, "parse_magnet_uri failed: ${ec.message()}")
                        return false
                    }
                    parsed
                } else {
                    return false
                }
            }

            // Re-attach TorrentInfo if fast-resume didn't embed it
            if (torrentFile != null && torrentFile.exists() && swigParams.ti_ptr() == null) {
                val ti = TorrentInfo(torrentFile)
                swigParams.set_ti(ti.swig())
            }

            val clampedConnections = maxConnections.coerceIn(
                TorrentPeerLimits.MIN_PEERS_PER_TORRENT,
                TorrentPeerLimits.MAX_PEERS_PER_TORRENT
            )
            swigParams.setSave_path(saveDir.absolutePath)
            swigParams.setMax_connections(clampedConnections)

            // Disable libtorrent internal auto-managed queue so TorrentManager controls exact active count & queue order
            var flags = swigParams.flags
            flags = flags.and_(TorrentFlags.AUTO_MANAGED.inv())
            flags = if (startPaused) {
                flags.or_(TorrentFlags.PAUSED)
            } else {
                flags.and_(TorrentFlags.PAUSED.inv())
            }
            flags = if (sequential) {
                flags.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            } else {
                flags.and_(TorrentFlags.SEQUENTIAL_DOWNLOAD.inv())
            }
            swigParams.setFlags(flags)

            val sessionHandle = sm.swig() ?: return false
            val ec = error_code()
            val swigHandle = sessionHandle.add_torrent(swigParams, ec)
            if (ec.value() != 0 || !swigHandle.is_valid) {
                Log.e(TAG, "add_torrent failed for $normalizedHash: ${ec.message()}")
                return false
            }

            val handle = TorrentHandle(swigHandle)
            lastAppliedMaxConnections[normalizedHash] = clampedConnections
            configureHandle(
                infoHash = normalizedHash,
                handle = handle,
                maxConnections = clampedConnections,
                selectedFileIndices = selectedFileIndices,
                totalFileCount = totalFileCount,
                sequential = sequential
            )
            if (startPaused) {
                handle.pause()
            } else {
                handle.resume()
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Error adding torrent $normalizedHash", t)
            false
        }
    }

    override fun pauseTorrent(infoHash: String) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            handle.saveResumeData()
        }
    }

    override fun resumeTorrent(infoHash: String) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
        }
    }

    override fun removeTorrent(infoHash: String, deleteFiles: Boolean) {
        val normalizedHash = infoHash.lowercase()
        peerFailureCounts.remove(normalizedHash)
        lastAppliedMaxConnections.remove(normalizedHash)
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, normalizedHash) ?: return
        runCatching {
            if (deleteFiles) {
                sm.remove(handle, org.libtorrent4j.SessionHandle.DELETE_FILES)
            } else {
                sm.remove(handle)
            }
        }
    }

    override fun setTorrentMaxConnections(infoHash: String, maxConnections: Int) {
        val normalizedHash = infoHash.lowercase()
        val clamped = maxConnections.coerceIn(1, TorrentPeerLimits.MAX_PEERS_PER_TORRENT)
        if (lastAppliedMaxConnections[normalizedHash] == clamped) return
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, normalizedHash) ?: return
        runCatching {
            handle.swig().set_max_connections(clamped)
            lastAppliedMaxConnections[normalizedHash] = clamped
        }
    }

    override fun setFileSelection(infoHash: String, selectedFileIndices: Set<Int>, totalFileCount: Int) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            val fileCount = handle.torrentFile()?.numFiles() ?: totalFileCount
            if (fileCount <= 0) return
            val priorities = Array(fileCount) { idx ->
                if (selectedFileIndices.isEmpty() || idx in selectedFileIndices) {
                    Priority.DEFAULT
                } else {
                    Priority.IGNORE
                }
            }
            handle.prioritizeFiles(priorities)
        }
    }

    override fun setSequentialDownload(infoHash: String, enabled: Boolean) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            if (enabled) {
                handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            } else {
                handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            }
        }
    }

    override fun requestSaveResumeData(infoHash: String) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            if (handle.isValid) {
                handle.saveResumeData()
            }
        }
    }

    override fun forceRecheck(infoHash: String) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        val handle = findHandle(sm, infoHash) ?: return
        runCatching {
            if (handle.isValid) {
                handle.forceRecheck()
            }
        }
    }

    override fun reannounceTorrent(infoHash: String) {
        val sm = synchronized(sessionLock) { sessionManager } ?: return
        if (!sm.isRunning) return
        val handle = findHandle(sm, infoHash) ?: return
        if (!handle.isValid) return
        runCatching {
            handle.forceReannounce(0, -1, TorrentHandle.IGNORE_MIN_INTERVAL)
            handle.forceDHTAnnounce()
            handle.forceLSDAnnounce()
        }.onFailure {
            Log.w(TAG, "reannounceTorrent warning for $infoHash", it)
        }
    }

    override fun getTorrentStats(infoHash: String): TorrentLiveStats? {
        val sm = synchronized(sessionLock) { sessionManager } ?: return null
        if (!sm.isRunning) return null
        val normalizedHash = infoHash.lowercase()
        val handle = findHandle(sm, normalizedHash) ?: return null
        if (!handle.isValid) return null

        return runCatching {
            val status = handle.status()
            val state = status.state()
            val isChecking = state == LibTorrentStatus.State.CHECKING_FILES ||
                state == LibTorrentStatus.State.CHECKING_RESUME_DATA
            val hasMetadata = status.hasMetadata()
            val fileProgress = if (hasMetadata) {
                runCatching { handle.fileProgress() }.getOrElse { LongArray(0) }
            } else {
                LongArray(0)
            }
            val err = status.errorCode()?.takeIf { it.isError }?.message
            val isPaused = status.flags().and_(TorrentFlags.PAUSED).non_zero()
            val isFinished = status.isFinished || status.isSeeding
            val connectedPeers = status.numPeers().coerceAtLeast(0)

            // Inspect real connected peers via SWIG peer_info_vector for throughput, RTT, timeouts, TCP/uTP, and disk backpressure
            var usefulActivePeers = 0
            var stalledPeers = 0
            var usefulSpeedSum = 0L
            var rttSum = 0L
            var rttCount = 0
            var timedOutRequests = 0
            var tcpPeers = 0
            var utpPeers = 0
            var diskBackpressurePeers = 0
            var pendingDiskBytes = 0L

            if (connectedPeers > 0 && !isPaused) {
                val peerVec = peer_info_vector()
                runCatching { handle.swig().get_peer_info(peerVec) }
                val count = peerVec.size
                for (i in 0 until count) {
                    val p = peerVec[i]
                    val flags = p.flags
                    val isHandshakeOrConnecting =
                        flags.and_(peer_info.connecting).non_zero() ||
                        flags.and_(peer_info.handshake).non_zero()
                    val isUtp = flags.and_(peer_info.utp_socket).non_zero()
                    if (!isHandshakeOrConnecting) {
                        if (isUtp) utpPeers++ else tcpPeers++
                    }

                    val peerRate = if (isFinished) {
                        p.payload_up_speed.toLong().coerceAtLeast(p.up_speed.toLong()).coerceAtLeast(0L)
                    } else {
                        p.payload_down_speed.toLong().coerceAtLeast(p.down_speed.toLong()).coerceAtLeast(0L)
                    }
                    if (peerRate >= USEFUL_PEER_MIN_BYTES_PER_SEC) {
                        usefulActivePeers++
                        usefulSpeedSum += peerRate
                    } else if (!isHandshakeOrConnecting) {
                        stalledPeers++
                    }

                    val rtt = p.rtt
                    if (rtt > 0) {
                        rttSum += rtt
                        rttCount++
                    }
                    timedOutRequests += p.timed_out_requests.coerceAtLeast(0)
                    val peerPendingDisk = p.pending_disk_bytes.toLong().coerceAtLeast(0L)
                    pendingDiskBytes += peerPendingDisk
                    val diskBlocked = p.read_state.and_(peer_info.bw_disk).non_zero() ||
                        peerPendingDisk > 0L
                    if (diskBlocked) {
                        diskBackpressurePeers++
                    }
                }
            }
            val avgUsefulSpeed = if (usefulActivePeers > 0) usefulSpeedSum / usefulActivePeers else 0L
            val avgRttMs = if (rttCount > 0) (rttSum / rttCount).toInt() else 0
            val failureCount = peerFailureCounts[normalizedHash]?.get() ?: 0

            TorrentLiveStats(
                infoHash = normalizedHash,
                downloadedBytes = status.totalWantedDone().coerceAtLeast(0L),
                uploadedBytes = status.allTimeUpload().coerceAtLeast(0L),
                totalWantedBytes = status.totalWanted().coerceAtLeast(0L),
                progress = status.progress().coerceIn(0f, 1f),
                downloadSpeedBytesPerSec = status.downloadPayloadRate().toLong().coerceAtLeast(0L),
                uploadSpeedBytesPerSec = status.uploadPayloadRate().toLong().coerceAtLeast(0L),
                connectedPeers = connectedPeers,
                usefulActivePeers = usefulActivePeers,
                stalledPeers = stalledPeers,
                seeders = status.numSeeds().coerceAtLeast(0),
                leechers = (connectedPeers - status.numSeeds()).coerceAtLeast(0),
                listPeers = status.listPeers().coerceAtLeast(0),
                peerConnectionFailures = failureCount,
                avgUsefulPeerSpeedBytesPerSec = avgUsefulSpeed,
                averagePeerRttMs = avgRttMs,
                timedOutRequests = timedOutRequests,
                tcpPeers = tcpPeers,
                utpPeers = utpPeers,
                diskBackpressurePeers = diskBackpressurePeers,
                pendingDiskBytes = pendingDiskBytes,
                activeMixedMode = activeMixedMode,
                isFinished = isFinished,
                isPaused = isPaused,
                isChecking = isChecking,
                hasMetadata = hasMetadata,
                errorMessage = err,
                fileDownloadedBytes = fileProgress
            )
        }.getOrNull()
    }

    private fun configureHandle(
        infoHash: String,
        handle: TorrentHandle,
        maxConnections: Int,
        selectedFileIndices: Set<Int>?,
        totalFileCount: Int,
        sequential: Boolean
    ) {
        val clamped = maxConnections.coerceIn(1, TorrentPeerLimits.MAX_PEERS_PER_TORRENT)
        runCatching {
            handle.swig().set_max_connections(clamped)
            lastAppliedMaxConnections[infoHash] = clamped
        }
        if (sequential) {
            runCatching { handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }
        } else {
            runCatching { handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }
        }
        if (selectedFileIndices != null) {
            val fileCount = handle.torrentFile()?.numFiles() ?: totalFileCount
            if (fileCount > 0) {
                val priorities = Array(fileCount) { idx ->
                    if (selectedFileIndices.isEmpty() || idx in selectedFileIndices) {
                        Priority.DEFAULT
                    } else {
                        Priority.IGNORE
                    }
                }
                runCatching { handle.prioritizeFiles(priorities) }
            }
        }
    }

    private fun mixedModeSwigValue(mode: TorrentMixedMode): Int {
        return when (mode) {
            TorrentMixedMode.PREFER_TCP -> settings_pack.bandwidth_mixed_algo_t.prefer_tcp.swigValue()
            TorrentMixedMode.PEER_PROPORTIONAL -> settings_pack.bandwidth_mixed_algo_t.peer_proportional.swigValue()
        }
    }

    private fun buildSettingsPack(settings: TorrentSettings): SettingsPack {
        val sp = SettingsPack()
        val globalLimit = TorrentPeerLimits.sanitizeGlobalPeerLimit(settings.globalPeerLimit)
        val maxActive = TorrentPeerLimits.sanitizeMaxActiveTorrents(settings.maxActiveTorrents)
        val profile = resourceProfileProvider()

        // --- 1. Peer Discovery & Transport (DHT, PEX built-in, LPD, UDP/HTTP/HTTPS trackers, IPv4 & IPv6) ---
        sp.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
        sp.setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), DHT_BOOTSTRAP_NODES)
        sp.setString(settings_pack.string_types.listen_interfaces.swigValue(), "0.0.0.0:0,[::]:0")

        // --- 2. Adaptive TCP/uTP Congestion Control & Protocol Encryption ---
        sp.setInteger(
            settings_pack.int_types.mixed_mode_algorithm.swigValue(),
            mixedModeSwigValue(activeMixedMode)
        )
        sp.setInteger(settings_pack.int_types.utp_target_delay.swigValue(), 150)
        sp.setInteger(settings_pack.int_types.utp_gain_factor.swigValue(), 3000)
        sp.setInteger(
            settings_pack.int_types.out_enc_policy.swigValue(),
            settings_pack.enc_policy.pe_enabled.swigValue()
        )
        sp.setInteger(
            settings_pack.int_types.in_enc_policy.swigValue(),
            settings_pack.enc_policy.pe_enabled.swigValue()
        )
        sp.setBoolean(settings_pack.bool_types.prefer_rc4.swigValue(), false)

        // --- 3. Global Peer & Active Torrent Limits (strictly independent from HTTP 32-thread engine) ---
        sp.setInteger(settings_pack.int_types.connections_limit.swigValue(), globalLimit)
        sp.setInteger(settings_pack.int_types.active_downloads.swigValue(), maxActive)
        sp.setInteger(
            settings_pack.int_types.active_seeds.swigValue(),
            if (settings.seedingEnabled && !settings.pauseSeedingAfterCompletion) maxActive else 0
        )
        sp.setInteger(settings_pack.int_types.active_limit.swigValue(), maxActive * 2)

        // --- 4. Piece Request Pipeline, Endgame, Choking & Piece Verification ---
        // Rarest-first piece selection is libtorrent's default whenever SEQUENTIAL_DOWNLOAD is unset.
        sp.setBoolean(settings_pack.bool_types.strict_end_game_mode.swigValue(), true)
        sp.setBoolean(settings_pack.bool_types.use_parole_mode.swigValue(), true)
        sp.setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), profile.maxOutRequestQueue)
        sp.setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), profile.maxAllowedInRequestQueue)
        sp.setInteger(settings_pack.int_types.request_queue_time.swigValue(), 3)
        sp.setInteger(settings_pack.int_types.whole_pieces_threshold.swigValue(), 20)
        sp.setInteger(settings_pack.int_types.predictive_piece_announce.swigValue(), 20)
        sp.setInteger(
            settings_pack.int_types.choking_algorithm.swigValue(),
            settings_pack.choking_algorithm_t.rate_based_choker.swigValue()
        )
        sp.setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), 8)
        sp.setInteger(settings_pack.int_types.num_optimistic_unchoke_slots.swigValue(), 2)

        // --- 5. Fast Peer Acquisition & Eviction of Stalled / Unresponsive Peers ---
        sp.setInteger(settings_pack.int_types.connection_speed.swigValue(), profile.connectionSpeed)
        sp.setInteger(settings_pack.int_types.torrent_connect_boost.swigValue(), profile.torrentConnectBoost)
        sp.setInteger(settings_pack.int_types.max_peerlist_size.swigValue(), profile.maxPeerListSize)
        sp.setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 7)
        sp.setInteger(settings_pack.int_types.handshake_timeout.swigValue(), 10)
        sp.setInteger(settings_pack.int_types.peer_timeout.swigValue(), 30)
        sp.setInteger(settings_pack.int_types.inactivity_timeout.swigValue(), 45)
        sp.setInteger(settings_pack.int_types.request_timeout.swigValue(), 15)
        sp.setInteger(settings_pack.int_types.piece_timeout.swigValue(), 12)
        sp.setInteger(settings_pack.int_types.max_failcount.swigValue(), 3)
        sp.setInteger(settings_pack.int_types.min_reconnect_time.swigValue(), 20)
        // Proactively rotate out slowest/stalled peers when near connection cap so better peers can join
        sp.setInteger(settings_pack.int_types.peer_turnover.swigValue(), 8)
        sp.setInteger(settings_pack.int_types.peer_turnover_cutoff.swigValue(), 85)
        sp.setInteger(settings_pack.int_types.peer_turnover_interval.swigValue(), 90)

        // --- 6. Bandwidth Limits (0 = Unlimited) ---
        val dlLimit = settings.downloadSpeedLimitBytesPerSec.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val ulLimit = if (!settings.seedingEnabled) {
            16 * 1024 // minimal protocol acks when seeding disabled
        } else {
            settings.uploadSpeedLimitBytesPerSec.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }
        sp.setInteger(settings_pack.int_types.download_rate_limit.swigValue(), dlLimit)
        sp.setInteger(settings_pack.int_types.upload_rate_limit.swigValue(), ulLimit)

        // --- 7. Device-Adaptive Disk Write Queues, Parallel Hashing & Socket Buffers ---
        sp.setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), profile.maxQueuedDiskBytes)
        sp.setInteger(settings_pack.int_types.send_buffer_watermark.swigValue(), profile.sendBufferWatermarkBytes)
        sp.setInteger(settings_pack.int_types.send_buffer_watermark_factor.swigValue(), profile.sendBufferWatermarkFactor)
        sp.setInteger(settings_pack.int_types.recv_socket_buffer_size.swigValue(), profile.recvSocketBufferBytes)
        sp.setInteger(settings_pack.int_types.send_socket_buffer_size.swigValue(), profile.sendSocketBufferBytes)
        sp.setInteger(settings_pack.int_types.aio_threads.swigValue(), profile.aioThreads)
        sp.setInteger(settings_pack.int_types.hashing_threads.swigValue(), profile.hashingThreads)
        sp.setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), profile.checkingMemUsageBlocks)
        sp.setInteger(
            settings_pack.int_types.disk_io_write_mode.swigValue(),
            settings_pack.io_buffer_mode_t.enable_os_cache.swigValue()
        )
        sp.setInteger(
            settings_pack.int_types.disk_io_read_mode.swigValue(),
            settings_pack.io_buffer_mode_t.enable_os_cache.swigValue()
        )
        sp.setInteger(settings_pack.int_types.alert_queue_size.swigValue(), 4000)

        return sp
    }

    private fun findHandle(sm: SessionManager, infoHash: String): TorrentHandle? {
        return runCatching {
            val sha1 = Sha1Hash.parseHex(infoHash.lowercase())
            val found = sm.find(sha1)
            if (found != null && found.isValid) found else null
        }.getOrNull()
    }

    private fun loadFastResumeParams(resumeDataFile: File?): add_torrent_params? {
        if (resumeDataFile == null || !resumeDataFile.exists() || resumeDataFile.length() <= 0L) {
            return null
        }
        return runCatching {
            val bytes = resumeDataFile.readBytes()
            val vec: byte_vector = Vectors.bytes2byte_vector(bytes)
            val ec = error_code()
            val node = bdecode_node()
            val ret = bdecode_node.bdecode(vec, node, ec)
            if (ret != 0 || ec.value() != 0) return null
            val params = libtorrent.read_resume_data_ex(vec, ec)
            if (ec.value() != 0) null else params
        }.getOrNull()
    }

    private fun handleAlert(alert: Alert<*>) {
        val listener = activeListener ?: return
        try {
            when (alert) {
                is SaveResumeDataAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        val entry = libtorrent.write_resume_data(alert.params().swig())
                        val bytes = Vectors.byte_vector2bytes(entry.bencode())
                        if (bytes.isNotEmpty()) {
                            listener.onResumeDataReady(hash, bytes)
                        }
                    }
                }

                is MetadataReceivedAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        val ti = handle.torrentFile()
                        if (ti != null && ti.isValid) {
                            val bytes = buildTorrentFileBytesFromInfo(ti)
                            if (bytes != null && bytes.isNotEmpty()) {
                                listener.onMetadataReceived(hash, bytes)
                            }
                        }
                    }
                }

                is TorrentFinishedAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        handle.saveResumeData()
                        listener.onTorrentFinished(hash)
                    }
                }

                is TorrentErrorAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        val msg = alert.error()?.message?.takeIf { it.isNotBlank() }
                            ?: "Torrent engine reported a transfer error."
                        recordPeerFailure(hash, msg, listener)
                        listener.onTorrentError(hash, msg)
                    }
                }

                is PeerDisconnectedAlert -> {
                    val err = alert.error()
                    if (err != null && err.isError) {
                        val handle = alert.handle()
                        if (handle != null && handle.isValid) {
                            val hash = handle.infoHash().toHex().lowercase()
                            recordPeerFailure(hash, err.message ?: "Peer disconnected", listener)
                        }
                    }
                }

                is PeerErrorAlert -> {
                    val err = alert.error()
                    if (err != null && err.isError) {
                        val handle = alert.handle()
                        if (handle != null && handle.isValid) {
                            val hash = handle.infoHash().toHex().lowercase()
                            recordPeerFailure(hash, err.message ?: "Peer error", listener)
                        }
                    }
                }

                is TrackerErrorAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        val msg = alert.errorMessage()?.takeIf { it.isNotBlank() }
                            ?: alert.error()?.message
                            ?: "Tracker error"
                        recordPeerFailure(hash, msg, listener)
                    }
                }

                is BlockTimeoutAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        recordPeerFailure(hash, "Block request timeout", listener)
                    }
                }

                is HashFailedAlert -> {
                    val handle = alert.handle()
                    if (handle != null && handle.isValid) {
                        val hash = handle.infoHash().toHex().lowercase()
                        recordPeerFailure(hash, "Piece hash verification failed", listener)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Error handling libtorrent alert ${alert.type()}", t)
        }
    }

    private fun recordPeerFailure(hash: String, reason: String, listener: TorrentEngineListener) {
        peerFailureCounts.computeIfAbsent(hash) { AtomicInteger(0) }.incrementAndGet()
        listener.onPeerConnectionFailure(hash, reason)
    }

    private fun buildTorrentFileBytesFromInfo(ti: TorrentInfo): ByteArray? {
        val span = ti.swig().get_info_section() ?: return null
        val len = span.size().toInt()
        if (len <= 0 || len > 16 * 1024 * 1024) return null
        val prefix = "d4:info".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(prefix.size + len + 1)
        System.arraycopy(prefix, 0, out, 0, prefix.size)
        for (i in 0 until len) {
            out[prefix.size + i] = span.at(i.toLong())
        }
        out[out.lastIndex] = 'e'.code.toByte()
        return out
    }
}
