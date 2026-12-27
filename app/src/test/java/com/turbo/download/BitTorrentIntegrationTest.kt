package com.turbo.download

import com.turbo.download.data.database.dao.TorrentDao
import com.turbo.download.data.database.entities.TorrentEntity
import com.turbo.download.domain.model.AppSettings
import com.turbo.download.domain.model.ConnectionLimits
import com.turbo.download.domain.model.DownloadPriority
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageHealth
import com.turbo.download.storage.StoragePermissionStatus
import com.turbo.download.torrent.diagnostics.BenchmarkConfigPreset
import com.turbo.download.torrent.diagnostics.LiveTorrentDiagnosticSnapshot
import com.turbo.download.torrent.diagnostics.TorrentBenchmarkCsvExporter
import com.turbo.download.torrent.diagnostics.TorrentBenchmarkRecorder
import com.turbo.download.torrent.diagnostics.TorrentDiagnosticsUiState
import com.turbo.download.torrent.model.TorrentFileEntry
import com.turbo.download.torrent.model.TorrentItem
import com.turbo.download.torrent.model.TorrentMixedMode
import com.turbo.download.torrent.model.TorrentPeerLimits
import com.turbo.download.torrent.model.TorrentPeerMode
import com.turbo.download.torrent.model.TorrentSettings
import com.turbo.download.torrent.model.TorrentStatus
import com.turbo.download.torrent.optimizer.TorrentPeerOptimizer
import com.turbo.download.torrent.optimizer.TorrentSwarmSnapshot
import com.turbo.download.torrent.parser.TorrentMetadataParser
import com.turbo.download.torrent.parser.TorrentParseException
import com.turbo.download.torrent.repository.TorrentRepository
import com.turbo.download.ui.torrent.TorrentConfirmationUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class BitTorrentIntegrationTest {

    // --- 1. .torrent & Magnet Parsing + Security Validation ---

    @Test
    fun parseSingleFileTorrent_computesDeterministicSha1AndMetadata() {
        val bytes = TorrentMetadataParser.buildValidTorrentBytes(
            name = "ubuntu-24.04-desktop-amd64.iso",
            files = listOf(listOf("ubuntu-24.04-desktop-amd64.iso") to 5_242_880L),
            pieceLength = 262_144L,
            trackers = listOf("udp://tracker.opentrackr.org:1337/announce"),
            comment = "Official Linux ISO"
        )

        assertTrue(TorrentMetadataParser.looksLikeBencodeTorrent(bytes))

        val parsed1 = TorrentMetadataParser.parseTorrentBytes(bytes)
        val parsed2 = TorrentMetadataParser.parseTorrentBytes(bytes)

        assertEquals(parsed1.infoHash, parsed2.infoHash)
        assertEquals(40, parsed1.infoHash.length)
        assertEquals("ubuntu-24.04-desktop-amd64.iso", parsed1.name)
        assertEquals(5_242_880L, parsed1.totalSizeBytes)
        assertEquals(1, parsed1.files.size)
        assertFalse(parsed1.isMultiFile)
        assertEquals(20, parsed1.pieceCount)
        assertEquals(listOf("udp://tracker.opentrackr.org:1337/announce"), parsed1.trackers)
        assertEquals("Official Linux ISO", parsed1.comment)
        assertFalse(parsed1.isMagnetPendingMetadata)
    }

    @Test
    fun parseMultiFileTorrent_parsesAllFilesAndMultiTierTrackers() {
        val trackers = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "https://torrent.ubuntu.com/announce"
        )
        val bytes = TorrentMetadataParser.buildValidTorrentBytes(
            name = "OpenMediaPack",
            files = listOf(
                listOf("docs", "readme.pdf") to 120_000L,
                listOf("video", "trailer.mp4") to 4_500_000L,
                listOf("audio", "theme.flac") to 1_380_000L
            ),
            pieceLength = 524_288L,
            trackers = trackers
        )

        val parsed = TorrentMetadataParser.parseTorrentBytes(bytes)
        assertTrue(parsed.isMultiFile)
        assertEquals(3, parsed.files.size)
        assertEquals(6_000_000L, parsed.totalSizeBytes)
        assertEquals("docs/readme.pdf", parsed.files[0].relativePath)
        assertEquals("video/trailer.mp4", parsed.files[1].relativePath)
        assertEquals("audio/theme.flac", parsed.files[2].relativePath)
        assertEquals(trackers, parsed.trackers)
    }

    @Test(expected = TorrentParseException::class)
    fun parseMalformedTorrent_rejectsCorruptPayload() {
        TorrentMetadataParser.parseTorrentBytes("not a valid bencode payload".toByteArray())
    }

    @Test(expected = TorrentParseException::class)
    fun parseTruncatedTorrent_rejectsSafely() {
        val valid = TorrentMetadataParser.buildValidTorrentBytes(
            name = "sample.bin",
            files = listOf(listOf("sample.bin") to 512_000L)
        )
        TorrentMetadataParser.parseTorrentBytes(valid.copyOf(valid.size / 2))
    }

    @Test(expected = TorrentParseException::class)
    fun parseTorrent_rejectsExcessiveBencodeNesting() {
        val deep = "l".repeat(64) + "e".repeat(64)
        TorrentMetadataParser.parseTorrentBytes(deep.toByteArray(StandardCharsets.US_ASCII))
    }

    @Test(expected = TorrentParseException::class)
    fun sanitizeTorrentRelativePath_rejectsDotDotTraversal() {
        TorrentMetadataParser.sanitizeTorrentRelativePath(listOf("..", "etc", "passwd"))
    }

    @Test(expected = TorrentParseException::class)
    fun sanitizeTorrentRelativePath_rejectsWindowsDrivePrefix() {
        TorrentMetadataParser.sanitizeTorrentRelativePath(listOf("C:\\Windows\\System32\\cmd.exe"))
    }

    @Test(expected = TorrentParseException::class)
    fun sanitizeTorrentRelativePath_rejectsNullByte() {
        TorrentMetadataParser.sanitizeTorrentRelativePath(listOf("safe", "bad\u0000name.txt"))
    }

    @Test
    fun parseMagnetUri_supportsHexAndBase32AndExtractsFromSharedText() {
        val hexHash = "0123456789abcdef0123456789abcdef01234567"
        val magnet = "magnet:?xt=urn:btih:$hexHash&dn=Debian%20Netinst&xl=650117120&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=https%3A%2F%2Ftracker.example.org%2Fannounce"

        val parsed = TorrentMetadataParser.parseMagnetUri(magnet)
        assertEquals(hexHash, parsed.infoHash)
        assertEquals("Debian Netinst", parsed.name)
        assertEquals(650_117_120L, parsed.totalSizeBytes)
        assertEquals(2, parsed.trackers.size)
        assertTrue(parsed.isMagnetPendingMetadata)

        // 32-char Base32 hash ("A" * 32 -> 20 zero bytes -> 40 hex zeros)
        val base32Magnet = "magnet:?xt=urn:btih:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&dn=Base32Test"
        val parsedBase32 = TorrentMetadataParser.parseMagnetUri(base32Magnet)
        assertEquals("0".repeat(40), parsedBase32.infoHash)

        // Extraction from Telegram/WhatsApp/Chrome shared message text
        val extracted = TorrentMetadataParser.extractMagnetFromText("Check this release: $magnet thanks!")
        assertEquals(magnet, extracted)
    }

    @Test(expected = TorrentParseException::class)
    fun parseMagnetUri_rejectsMissingBtih() {
        TorrentMetadataParser.parseMagnetUri("magnet:?dn=NoHashHere")
    }

    // --- 2. BitTorrent Peer Connection Optimizer (AUTO, MANUAL 5/6/10/18/32/36, Global 20..150) ---

    @Test
    fun peerOptimizer_manualModeSupportsExactRequestedCountsAndEnforcesMax36() {
        val optimizer = TorrentPeerOptimizer()
        val expectedCounts = listOf(5, 6, 10, 18, 32, 36)
        assertEquals(expectedCounts, TorrentPeerLimits.SUPPORTED_MANUAL_PEER_COUNTS)

        for (count in expectedCounts) {
            val settings = TorrentSettings(
                peerMode = TorrentPeerMode.MANUAL,
                manualMaxPeersPerTorrent = count,
                globalPeerLimit = 100
            )
            val plan = optimizer.computeAllocationPlan(
                settings = settings,
                activeSwarms = listOf(TorrentSwarmSnapshot(infoHash = "a".repeat(40)))
            )
            assertEquals("Manual peer count $count must match", count, plan.perTorrentPeerLimits["a".repeat(40)])
        }

        // Invalid count above 36 is sanitized and never exceeds 36
        assertTrue(TorrentPeerLimits.sanitizeManualPeerCount(99) <= TorrentPeerLimits.MAX_PEERS_PER_TORRENT)
    }

    @Test
    fun peerOptimizer_globalPeerLimitEnforcedIndependentlyAcrossMultipleTorrents() {
        val optimizer = TorrentPeerOptimizer()
        // 5 active torrents all asking for 36 manual peers (= 180 desired), but global limit is default 50
        val settings = TorrentSettings(
            peerMode = TorrentPeerMode.MANUAL,
            manualMaxPeersPerTorrent = 36,
            globalPeerLimit = 50,
            maxActiveTorrents = 5
        )
        val swarms = listOf(
            TorrentSwarmSnapshot(infoHash = "1".repeat(40), priorityWeight = DownloadPriority.HIGH.weight),
            TorrentSwarmSnapshot(infoHash = "2".repeat(40), priorityWeight = DownloadPriority.NORMAL.weight),
            TorrentSwarmSnapshot(infoHash = "3".repeat(40), priorityWeight = DownloadPriority.NORMAL.weight),
            TorrentSwarmSnapshot(infoHash = "4".repeat(40), priorityWeight = DownloadPriority.LOW.weight),
            TorrentSwarmSnapshot(infoHash = "5".repeat(40), priorityWeight = DownloadPriority.LOW.weight)
        )

        val plan = optimizer.computeAllocationPlan(settings, swarms)
        assertEquals(50, plan.globalPeerLimit)
        assertTrue("Total allocated peers must never exceed global cap 50", plan.totalAllocatedPeers <= 50)
        assertTrue("All 5 torrents receive >= 1 peer", plan.perTorrentPeerLimits.values.all { it in 1..36 })

        val highPeers = plan.perTorrentPeerLimits["1".repeat(40)]!!
        val lowPeers = plan.perTorrentPeerLimits["5".repeat(40)]!!
        assertTrue("High-priority torrent should receive >= low-priority peers ($highPeers vs $lowPeers)", highPeers >= lowPeers)
    }

    @Test
    fun peerOptimizer_autoModeAdaptsToSwarmHealthNetworkAndMemoryConstraints() {
        val optimizer = TorrentPeerOptimizer()
        val settings = TorrentSettings(peerMode = TorrentPeerMode.AUTO, globalPeerLimit = 100)

        // Healthy high-speed seeder-rich swarm on Wi-Fi / normal RAM scales high (up to 36)
        val richPlan = optimizer.computeAllocationPlan(
            settings = settings,
            activeSwarms = listOf(
                TorrentSwarmSnapshot(
                    infoHash = "a".repeat(40),
                    availablePeers = 80,
                    seeders = 40,
                    connectedPeers = 24,
                    downloadSpeedBytesPerSec = 4_500_000L,
                    previousDownloadSpeedBytesPerSec = 3_000_000L,
                    uploadSpeedBytesPerSec = 400_000L,
                    isMeteredOrWeakNetwork = false,
                    isLowMemoryDevice = false
                )
            )
        )
        val richPeers = richPlan.perTorrentPeerLimits["a".repeat(40)]!!
        assertTrue("Rich fast swarm should scale well ($richPeers)", richPeers in 26..36)

        // Metered / weak network + low RAM caps conservatively
        val constrainedPlan = optimizer.computeAllocationPlan(
            settings = settings,
            activeSwarms = listOf(
                TorrentSwarmSnapshot(
                    infoHash = "b".repeat(40),
                    availablePeers = 80,
                    seeders = 40,
                    downloadSpeedBytesPerSec = 4_500_000L,
                    isMeteredOrWeakNetwork = true,
                    isLowMemoryDevice = true,
                    recentConnectionErrors = 4
                )
            )
        )
        val constrainedPeers = constrainedPlan.perTorrentPeerLimits["b".repeat(40)]!!
        assertTrue("Constrained device/network must scale down ($constrainedPeers < $richPeers)", constrainedPeers < richPeers)
        assertTrue(constrainedPeers in TorrentPeerLimits.MIN_PEERS_PER_TORRENT..16)
    }

    @Test
    fun peerOptimizer_autoScalesUpTo36OnBothWifiAndCellularWhenQualitySupportsIt() {
        val optimizer = TorrentPeerOptimizer()
        val settings = TorrentSettings(peerMode = TorrentPeerMode.AUTO, globalPeerLimit = 60)

        // Healthy Wi-Fi swarm with 13 seeders and 65 candidates scales up to 36
        val wifiSnapshot = TorrentSwarmSnapshot(
            infoHash = "c".repeat(40),
            availablePeers = 65,
            seeders = 13,
            connectedPeers = 16,
            usefulActivePeers = 10,
            stalledPeers = 6,
            downloadSpeedBytesPerSec = 973_824L,
            rollingDownloadSpeedBytesPerSec = 973_824L,
            previousRollingSpeedBytesPerSec = 880_000L,
            currentAllocatedPeers = 16,
            lastEvaluatedPeerLimit = 16,
            isCellularNetwork = false,
            downstreamBandwidthKbps = 150_000,
            averagePeerRttMs = 45,
            timedOutRequests = 0,
            isLowMemoryDevice = false,
            recentConnectionErrors = 0
        )
        val wifiPlan = optimizer.computeAllocationPlan(settings, listOf(wifiSnapshot))
        val wifiPeers = wifiPlan.perTorrentPeerLimits["c".repeat(40)]!!
        assertEquals("Healthy Wi-Fi AUTO should reach 36 peers", 36, wifiPeers)

        // Healthy high-speed cellular (5G/LTE) MUST ALSO scale up to 36 (no artificial 24-peer cap!)
        val cellularPlan = optimizer.computeAllocationPlan(
            settings,
            listOf(wifiSnapshot.copy(isCellularNetwork = true, isMeteredOrWeakNetwork = true, downstreamBandwidthKbps = 120_000))
        )
        val cellularPeers = cellularPlan.perTorrentPeerLimits["c".repeat(40)]!!
        assertEquals("Healthy cellular AUTO must scale to 36 peers just like Wi-Fi", 36, cellularPeers)

        // Constrained real link quality (low bandwidth, high RTT + timeouts, or disk backpressure) must NOT force 36
        val slowLinkPeers = optimizer.computeAllocationPlan(
            settings,
            listOf(wifiSnapshot.copy(isCellularNetwork = true, downstreamBandwidthKbps = 2_000))
        ).perTorrentPeerLimits["c".repeat(40)]!!
        assertTrue("Slow <3Mbps link should stay <= 14 peers (got $slowLinkPeers)", slowLinkPeers <= 14)

        val congestedPeers = optimizer.computeAllocationPlan(
            settings,
            listOf(wifiSnapshot.copy(averagePeerRttMs = 420, timedOutRequests = 6, currentAllocatedPeers = 24))
        ).perTorrentPeerLimits["c".repeat(40)]!!
        assertTrue("High-latency lossy link should back off (got $congestedPeers)", congestedPeers <= 20)

        val diskBackpressurePeers = optimizer.computeAllocationPlan(
            settings,
            listOf(wifiSnapshot.copy(diskBackpressurePeers = 4, currentAllocatedPeers = 28))
        ).perTorrentPeerLimits["c".repeat(40)]!!
        assertTrue("Disk backpressure should step back peers (got $diskBackpressurePeers)", diskBackpressurePeers <= 24)
    }

    @Test
    fun transportTuner_comparesPreferTcpAndPeerProportionalWithoutThrashing() {
        val tuner = com.turbo.download.torrent.optimizer.TorrentTransportTuner(
            minSwitchCooldownMs = 90_000L,
            requiredConsecutiveTriggers = 3
        )

        // High-speed Wi-Fi initializes to PREFER_TCP
        val initial = tuner.selectInitialMode(isWifi = true, isCellular = false, downstreamBandwidthKbps = 100_000)
        assertEquals(com.turbo.download.torrent.model.TorrentMixedMode.PREFER_TCP, initial)

        val congestedUtpSample = com.turbo.download.torrent.optimizer.TransportTelemetrySample(
            isWifi = true,
            isCellular = false,
            downstreamBandwidthKbps = 100_000,
            tcpPeers = 4,
            utpPeers = 12,
            usefulActivePeers = 8,
            averagePeerRttMs = 310,
            timedOutRequests = 8,
            recentConnectionErrors = 3,
            rollingDownloadSpeedBytesPerSec = 900_000L,
            previousRollingSpeedBytesPerSec = 1_500_000L,
            avgUsefulPeerSpeedBytesPerSec = 112_500L
        )

        // Inside 90s dwell cooldown: must NOT switch prematurely
        val tooEarly = tuner.evaluate(congestedUtpSample, nowMs = 30_000L)
        assertFalse(tooEarly.changed)
        assertEquals(com.turbo.download.torrent.model.TorrentMixedMode.PREFER_TCP, tooEarly.selectedMode)

        // After 90s dwell: requires 3 consecutive degraded windows before switching to PEER_PROPORTIONAL
        assertFalse(tuner.evaluate(congestedUtpSample, nowMs = 95_000L).changed)
        assertFalse(tuner.evaluate(congestedUtpSample, nowMs = 101_000L).changed)
        val switched = tuner.evaluate(congestedUtpSample, nowMs = 107_000L)
        assertTrue("Should switch to PEER_PROPORTIONAL after 3 consecutive congested windows", switched.changed)
        assertEquals(com.turbo.download.torrent.model.TorrentMixedMode.PEER_PROPORTIONAL, switched.selectedMode)

        // Prevents mid-download oscillation: no second switch in the same network session
        val cleanTcpSample = congestedUtpSample.copy(
            tcpPeers = 14,
            utpPeers = 2,
            averagePeerRttMs = 40,
            timedOutRequests = 0,
            recentConnectionErrors = 0,
            avgUsefulPeerSpeedBytesPerSec = 90_000L
        )
        assertFalse(tuner.evaluate(cleanTcpSample, nowMs = 250_000L).changed)
        assertFalse(tuner.evaluate(cleanTcpSample, nowMs = 260_000L).changed)
        assertFalse(tuner.evaluate(cleanTcpSample, nowMs = 270_000L).changed)

        // Fresh slower cellular session starts with PEER_PROPORTIONAL and can promote to PREFER_TCP on clean TCP-dominant swarm
        val cellularTuner = com.turbo.download.torrent.optimizer.TorrentTransportTuner(
            minSwitchCooldownMs = 90_000L,
            requiredConsecutiveTriggers = 3
        )
        assertEquals(
            com.turbo.download.torrent.model.TorrentMixedMode.PEER_PROPORTIONAL,
            cellularTuner.selectInitialMode(isWifi = false, isCellular = true, downstreamBandwidthKbps = 25_000)
        )
        val cleanCellularTcp = cleanTcpSample.copy(isWifi = false, isCellular = true, downstreamBandwidthKbps = 25_000)
        assertFalse(cellularTuner.evaluate(cleanCellularTcp, nowMs = 95_000L).changed)
        assertFalse(cellularTuner.evaluate(cleanCellularTcp, nowMs = 101_000L).changed)
        val promoted = cellularTuner.evaluate(cleanCellularTcp, nowMs = 107_000L)
        assertTrue("Clean low-latency TCP-dominant swarm should promote to PREFER_TCP", promoted.changed)
        assertEquals(com.turbo.download.torrent.model.TorrentMixedMode.PREFER_TCP, promoted.selectedMode)
    }

    @Test
    fun resourceProfiler_selectsSafeAdaptiveDiskSocketAndThreadBudgets() {
        val lowRam = com.turbo.download.torrent.optimizer.TorrentResourceProfiler.computeProfile(
            com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot(
                totalRamMb = 2048L,
                availableRamMb = 512L,
                isLowRamDevice = true,
                cpuCores = 4,
                storageTier = com.turbo.download.torrent.optimizer.StorageSpeedTier.CONSTRAINED
            )
        )
        assertEquals(4 * 1024 * 1024, lowRam.maxQueuedDiskBytes)
        assertEquals(2, lowRam.aioThreads)
        assertEquals(1, lowRam.hashingThreads)

        val midRange = com.turbo.download.torrent.optimizer.TorrentResourceProfiler.computeProfile(
            com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot(
                totalRamMb = 4096L,
                availableRamMb = 1800L,
                isLowRamDevice = false,
                cpuCores = 8,
                storageTier = com.turbo.download.torrent.optimizer.StorageSpeedTier.STANDARD
            )
        )
        assertEquals(10 * 1024 * 1024, midRange.maxQueuedDiskBytes)
        assertEquals(36, midRange.recommendedMaxPeersPerTorrent)

        val highRamFastFlash = com.turbo.download.torrent.optimizer.TorrentResourceProfiler.computeProfile(
            com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot(
                totalRamMb = 8192L,
                availableRamMb = 4096L,
                isLowRamDevice = false,
                cpuCores = 8,
                storageTier = com.turbo.download.torrent.optimizer.StorageSpeedTier.FAST
            )
        )
        assertEquals(20 * 1024 * 1024, highRamFastFlash.maxQueuedDiskBytes)
        assertTrue("Disk queue must stay bounded <= 20 MB to avoid memory pressure", highRamFastFlash.maxQueuedDiskBytes <= 20 * 1024 * 1024)
        assertEquals(4, highRamFastFlash.aioThreads)
        assertEquals(2, highRamFastFlash.hashingThreads)

        // Even an 8 GB device falls back to Low-RAM safe tier when Android reports active memory pressure
        val pressured = com.turbo.download.torrent.optimizer.TorrentResourceProfiler.computeProfile(
            com.turbo.download.torrent.optimizer.DeviceHardwareSnapshot(
                totalRamMb = 8192L,
                availableRamMb = 300L,
                isLowRamDevice = false,
                isMemoryLow = true,
                cpuCores = 8,
                storageTier = com.turbo.download.torrent.optimizer.StorageSpeedTier.FAST
            )
        )
        assertEquals("Low-RAM Safe", pressured.tierLabel)
        assertTrue(pressured.maxQueuedDiskBytes <= 6 * 1024 * 1024)
    }

    @Test
    fun peerOptimizer_antiRegressionBacksOffWhenAddingPeersDegradesRollingSpeed() {
        val optimizer = TorrentPeerOptimizer()
        val settings = TorrentSettings(peerMode = TorrentPeerMode.AUTO, globalPeerLimit = 80)

        // Previously scaled from 24 -> 32 peers, but rolling speed dropped from 3.0 MB/s to 2.1 MB/s
        val degradedSnapshot = TorrentSwarmSnapshot(
            infoHash = "d".repeat(40),
            availablePeers = 90,
            seeders = 25,
            connectedPeers = 30,
            usefulActivePeers = 12,
            stalledPeers = 18,
            downloadSpeedBytesPerSec = 2_100_000L,
            rollingDownloadSpeedBytesPerSec = 2_100_000L,
            previousRollingSpeedBytesPerSec = 3_000_000L,
            currentAllocatedPeers = 32,
            lastEvaluatedPeerLimit = 24,
            isLowMemoryDevice = false,
            recentConnectionErrors = 0
        )
        val plan = optimizer.computeAllocationPlan(settings, listOf(degradedSnapshot))
        val nextLimit = plan.perTorrentPeerLimits["d".repeat(40)]!!
        assertTrue(
            "Optimizer must back off from 32 when increasing peers degraded throughput (got $nextLimit)",
            nextLimit <= 28
        )
    }

    @Test
    fun peerOptimizer_avoidsWastingSocketsOnZeroSeederStagnantSwarm() {
        val optimizer = TorrentPeerOptimizer()
        val settings = TorrentSettings(peerMode = TorrentPeerMode.AUTO, globalPeerLimit = 60)

        val stagnant = TorrentSwarmSnapshot(
            infoHash = "e".repeat(40),
            availablePeers = 40,
            seeders = 0,
            connectedPeers = 10,
            usefulActivePeers = 0,
            stalledPeers = 10,
            downloadSpeedBytesPerSec = 0L,
            rollingDownloadSpeedBytesPerSec = 0L,
            currentAllocatedPeers = 18
        )
        val plan = optimizer.computeAllocationPlan(settings, listOf(stagnant))
        val limit = plan.perTorrentPeerLimits["e".repeat(40)]!!
        assertTrue("Stagnant zero-seeder swarm should stay <= 12 peers (got $limit)", limit <= 12)
    }

    @Test
    fun peerOptimizer_rollingAverageSpeedAndEtaSmoothInstantaneousJitter() {
        val optimizer = TorrentPeerOptimizer()
        // 15-second window with temporary dip and spike averages cleanly to 2_000_000 B/s
        val samples = listOf(
            1_800_000L, 1_900_000L, 2_000_000L, 2_100_000L, 2_200_000L,
            1_000_000L, 3_000_000L, 2_000_000L, 2_000_000L, 2_000_000L,
            1_900_000L, 2_100_000L, 2_000_000L, 2_000_000L, 2_000_000L
        )
        val avg = optimizer.computeRollingAverageSpeed(samples)
        assertEquals(2_000_000L, avg)

        // 100 MB remaining at 2 MB/s rolling average = 50 seconds
        assertEquals(50L, optimizer.computeRollingEtaSeconds(100_000_000L, avg))
        // Speed below 1 KB/s or 0 remaining yields null ETA
        assertEquals(null, optimizer.computeRollingEtaSeconds(100_000_000L, 512L))
        assertEquals(null, optimizer.computeRollingEtaSeconds(0L, avg))
    }

    @Test
    fun torrentLiveStats_separatesConnectedPeersFromDiscoveredListPeersAndTracksUsefulPeers() {
        val stats = com.turbo.download.torrent.model.TorrentLiveStats(
            infoHash = "f".repeat(40),
            downloadedBytes = 50_000_000L,
            uploadedBytes = 5_000_000L,
            totalWantedBytes = 200_000_000L,
            progress = 0.25f,
            downloadSpeedBytesPerSec = 3_200_000L,
            uploadSpeedBytesPerSec = 250_000L,
            rollingDownloadSpeedBytesPerSec = 2_950_000L,
            connectedPeers = 22,
            usefulActivePeers = 14,
            stalledPeers = 8,
            seeders = 17,
            leechers = 5,
            listPeers = 185,
            peerConnectionFailures = 3,
            avgUsefulPeerSpeedBytesPerSec = 228_571L,
            averagePeerRttMs = 68,
            timedOutRequests = 1,
            tcpPeers = 15,
            utpPeers = 7,
            diskBackpressurePeers = 0,
            activeMixedMode = com.turbo.download.torrent.model.TorrentMixedMode.PREFER_TCP,
            isFinished = false,
            isPaused = false,
            isChecking = false,
            hasMetadata = true
        )
        assertEquals(22, stats.connectedPeers)
        assertEquals(185, stats.listPeers)
        assertTrue("Connected peers must remain distinct from discovered peer list", stats.connectedPeers != stats.listPeers)
        assertEquals(14, stats.usefulActivePeers)
        assertEquals(8, stats.stalledPeers)
        assertEquals(228_571L, stats.avgUsefulPeerSpeedBytesPerSec)
        assertEquals(3, stats.peerConnectionFailures)
        assertEquals(68, stats.averagePeerRttMs)
    }

    @Test
    fun settingsDefaults_keepHttpAndBitTorrentCompletelySeparate() {
        val defaults = AppSettings()
        // HTTP settings untouched (1..32 threads)
        assertEquals(32, ConnectionLimits.SUPPORTED_MANUAL_COUNTS.max())
        assertEquals(1, ConnectionLimits.SUPPORTED_MANUAL_COUNTS.min())

        // BitTorrent defaults (AUTO, 50 global peers, 3 active torrents, Unlimited 0L speeds)
        val bt = defaults.torrentSettings
        assertEquals(TorrentPeerMode.AUTO, bt.peerMode)
        assertEquals(50, bt.globalPeerLimit)
        assertEquals(3, bt.maxActiveTorrents)
        assertEquals(0L, bt.downloadSpeedLimitBytesPerSec)
        assertEquals(0L, bt.uploadSpeedLimitBytesPerSec)
        assertEquals(20, TorrentPeerLimits.sanitizeGlobalPeerLimit(5))
        assertEquals(150, TorrentPeerLimits.sanitizeGlobalPeerLimit(500))
        assertEquals(1, TorrentPeerLimits.sanitizeMaxActiveTorrents(0))
        assertEquals(5, TorrentPeerLimits.sanitizeMaxActiveTorrents(99))
    }

    // --- 3. Confirmation Screen State & File Selection ---

    @Test
    fun torrentConfirmationState_calculatesSelectedSizeAndBlocksEmptySelection() {
        val bytes = TorrentMetadataParser.buildValidTorrentBytes(
            name = "LinuxBundle",
            files = listOf(
                listOf("iso", "os.iso") to 1_000_000L,
                listOf("iso", "checksum.txt") to 1_024L
            )
        )
        val parsed = TorrentMetadataParser.parseTorrentBytes(bytes)

        val stateAll = TorrentConfirmationUiState(
            metadata = parsed,
            selectedFileIndices = setOf(0, 1),
            destination = DownloadLocationConfig.default(),
            destinationHealth = StorageHealth(
                isAvailable = true,
                permissionStatus = StoragePermissionStatus.NOT_REQUIRED,
                availableBytes = 10_000_000_000L,
                statusLabel = "Available",
                detailMessage = "Ready"
            )
        )
        assertTrue(stateAll.canConfirm)
        assertEquals(1_001_024L, stateAll.selectedSizeBytes)
        assertEquals(2, stateAll.selectedFileCount)

        // Deselecting one file updates selected size accurately
        val stateOne = stateAll.copy(selectedFileIndices = setOf(1))
        assertTrue(stateOne.canConfirm)
        assertEquals(1_024L, stateOne.selectedSizeBytes)
        assertEquals(1, stateOne.selectedFileCount)

        // Selecting zero files prevents confirmation
        val stateNone = stateAll.copy(selectedFileIndices = emptySet())
        assertFalse(stateNone.canConfirm)
    }

    // --- 4. Repository Persistence & Serialization Round-Trip ---

    @Test
    fun torrentRepository_roundTripsFilesTrackersMetricsAndDuplicateInfoHash() = runBlocking {
        val dao = InMemoryTorrentDao()
        val repo = TorrentRepository(dao)

        val files = listOf(
            TorrentFileEntry(index = 0, relativePath = "album/track1.flac", sizeBytes = 35_000_000L, downloadedBytes = 12_000_000L, selected = true),
            TorrentFileEntry(index = 1, relativePath = "album/cover.jpg", sizeBytes = 500_000L, downloadedBytes = 0L, selected = false)
        )
        val hash = "abcdef0123456789abcdef0123456789abcdef01"
        val id = repo.insertTorrent(
            TorrentItem(
                infoHash = hash,
                name = "LosslessAlbum",
                sourceUri = "magnet:?xt=urn:btih:$hash",
                totalBytes = 35_500_000L,
                selectedBytes = 35_000_000L,
                status = TorrentStatus.QUEUED,
                files = files,
                selectedFileIndices = setOf(0),
                trackers = listOf("udp://tracker.opentrackr.org:1337/announce"),
                priority = DownloadPriority.HIGH,
                sequentialDownload = true,
                allocatedMaxPeers = 18,
                sourceApp = "Google Chrome"
            )
        )

        val fetched = repo.getTorrentByInfoHash(hash)
        assertNotNull(fetched)
        assertEquals(id, fetched!!.id)
        assertEquals("LosslessAlbum", fetched.name)
        assertEquals(2, fetched.files.size)
        assertTrue(fetched.files[0].selected)
        assertFalse(fetched.files[1].selected)
        assertEquals(12_000_000L, fetched.files[0].downloadedBytes)
        assertEquals(DownloadPriority.HIGH, fetched.priority)
        assertTrue(fetched.sequentialDownload)
        assertEquals("Google Chrome", fetched.sourceApp)

        // Progress & metrics update persists cleanly
        repo.updateProgressAndMetrics(
            id = id,
            downloadedBytes = 20_000_000L,
            uploadedBytes = 4_000_000L,
            selectedBytes = 35_000_000L,
            progress = 0.57f,
            downloadSpeed = 2_500_000L,
            uploadSpeed = 300_000L,
            connectedPeers = 14,
            seeders = 9,
            leechers = 5,
            etaSeconds = 6L,
            allocatedMaxPeers = 22,
            files = files,
            status = TorrentStatus.DOWNLOADING,
            errorMessage = null
        )

        val updated = repo.observeTorrentById(id).first()
        assertNotNull(updated)
        assertEquals(TorrentStatus.DOWNLOADING, updated!!.status)
        assertEquals(2_500_000L, updated.downloadSpeedBytesPerSec)
        assertEquals(14, updated.connectedPeers)
        assertEquals(9, updated.seeders)
        assertEquals(5, updated.leechers)
        assertEquals(22, updated.allocatedMaxPeers)

        // Delete cleans up record
        repo.deleteTorrent(id)
        assertEquals(0, repo.getAllTorrents().size)
    }

    // --- 5. Live Torrent Performance Diagnostics & Benchmark Session ---

    @Test
    fun benchmarkPresets_coverAutoAndManualTargetsAndDetectMismatchWithoutMutatingSettings() {
        assertEquals(
            listOf("AUTO", "10 Peers", "18 Peers", "32 Peers", "36 Peers"),
            BenchmarkConfigPreset.entries.map { it.label }
        )

        val autoSettings = TorrentSettings(peerMode = TorrentPeerMode.AUTO, manualMaxPeersPerTorrent = 18)
        assertTrue(BenchmarkConfigPreset.AUTO.matchesSettings(autoSettings))
        assertFalse(BenchmarkConfigPreset.PEERS_18.matchesSettings(autoSettings))
        assertEquals(BenchmarkConfigPreset.AUTO, BenchmarkConfigPreset.fromSettings(autoSettings))

        val manual32 = TorrentSettings(peerMode = TorrentPeerMode.MANUAL, manualMaxPeersPerTorrent = 32)
        assertTrue(BenchmarkConfigPreset.PEERS_32.matchesSettings(manual32))
        assertFalse(BenchmarkConfigPreset.AUTO.matchesSettings(manual32))
        assertEquals(BenchmarkConfigPreset.PEERS_32, BenchmarkConfigPreset.fromSettings(manual32))

        val uiMismatch = TorrentDiagnosticsUiState(
            activeTorrentSettings = autoSettings,
            selectedPreset = BenchmarkConfigPreset.PEERS_36
        )
        assertFalse(uiMismatch.selectedPresetMatchesEngine)
        // Selecting a different benchmark preset never alters activeTorrentSettings
        assertEquals(TorrentPeerMode.AUTO, uiMismatch.activeTorrentSettings.peerMode)
    }

    @Test
    fun benchmarkRecorder_neverFabricatesEmptyRunsAndAggregatesRealMeasurementsAccurately() {
        val recorder = TorrentBenchmarkRecorder()

        // Stopping with zero recorded samples returns null (no fabricated result)
        recorder.startRecording(
            preset = BenchmarkConfigPreset.AUTO,
            activeEngineConfigLabel = "AUTO (dynamic up to 36)",
            settingsMatchedPreset = true,
            torrentId = 7L,
            torrentName = "ubuntu.iso",
            infoHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            networkType = "Wi-Fi",
            startedAtMs = 10_000L
        )
        assertNull(recorder.stopAndFinalize(endedAtMs = 15_000L))

        // Real 3-sample recording aggregates all 18 telemetry dimensions cleanly
        recorder.startRecording(
            preset = BenchmarkConfigPreset.PEERS_18,
            activeEngineConfigLabel = "Manual 18 peers",
            settingsMatchedPreset = true,
            torrentId = 7L,
            torrentName = "ubuntu.iso",
            infoHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            networkType = "Wi-Fi",
            startedAtMs = 100_000L
        )
        recorder.recordSample(
            LiveTorrentDiagnosticSnapshot(
                timestampMs = 101_000L,
                torrentId = 7L,
                torrentName = "ubuntu.iso",
                infoHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                networkType = "Wi-Fi",
                measuredNetworkThroughputBytesPerSec = 1_600_000L,
                linkDownstreamCapacityKbps = 85_000,
                transportAlgorithm = TorrentMixedMode.PREFER_TCP,
                connectedPeers = 16,
                usefulActivePeers = 12,
                stalledPeers = 4,
                currentPeerAllocation = 18,
                rolling15sDownloadSpeedBytesPerSec = 1_400_000L,
                instantDownloadSpeedBytesPerSec = 1_500_000L,
                peakDownloadSpeedBytesPerSec = 1_800_000L,
                avgThroughputPerPeerBytesPerSec = 125_000L,
                uploadSpeedBytesPerSec = 100_000L,
                averagePeerRttMs = 42,
                requestTimeouts = 0,
                diskWriteThroughputBytesPerSec = 1_450_000L,
                pendingDiskQueueBytes = 131_072L,
                appMemoryMb = 92.0f,
                appCpuPercent = 14.5f,
                progressPercent = 12
            )
        )
        recorder.recordSample(
            LiveTorrentDiagnosticSnapshot(
                timestampMs = 102_000L,
                torrentId = 7L,
                torrentName = "ubuntu.iso",
                infoHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                networkType = "Wi-Fi",
                measuredNetworkThroughputBytesPerSec = 2_200_000L,
                linkDownstreamCapacityKbps = 85_000,
                transportAlgorithm = TorrentMixedMode.PREFER_TCP,
                connectedPeers = 18,
                usefulActivePeers = 14,
                stalledPeers = 4,
                currentPeerAllocation = 18,
                rolling15sDownloadSpeedBytesPerSec = 1_800_000L,
                instantDownloadSpeedBytesPerSec = 2_100_000L,
                peakDownloadSpeedBytesPerSec = 2_100_000L,
                avgThroughputPerPeerBytesPerSec = 150_000L,
                uploadSpeedBytesPerSec = 100_000L,
                averagePeerRttMs = 48,
                requestTimeouts = 2,
                diskWriteThroughputBytesPerSec = 2_050_000L,
                pendingDiskQueueBytes = 262_144L,
                appMemoryMb = 96.0f,
                appCpuPercent = 18.5f,
                progressPercent = 15
            )
        )

        val result = recorder.stopAndFinalize(endedAtMs = 102_500L)
        assertNotNull(result)
        assertEquals(2, result!!.sampleCount)
        assertEquals(1_800_000L, result.avgDownloadSpeedBytesPerSec)
        assertEquals(1_600_000L, result.avgRolling15sDownloadSpeedBytesPerSec)
        assertEquals(2_100_000L, result.peakDownloadSpeedBytesPerSec)
        assertEquals(1_900_000L, result.avgNetworkThroughputBytesPerSec)
        assertEquals(137_500L, result.avgThroughputPerPeerBytesPerSec)
        assertEquals(100_000L, result.avgUploadSpeedBytesPerSec)
        assertEquals(17.0f, result.avgConnectedPeers, 0.01f)
        assertEquals(13.0f, result.avgUsefulPeers, 0.01f)
        assertEquals(4.0f, result.avgStalledPeers, 0.01f)
        assertEquals(45, result.avgPeerRttMs)
        assertEquals(2, result.maxRequestTimeouts)
        assertEquals(1_750_000L, result.avgDiskWriteBytesPerSec)
        assertEquals(262_144L, result.maxPendingDiskQueueBytes)
        assertEquals(94.0f, result.avgAppMemoryMb, 0.01f)
        assertEquals(16.5f, result.avgAppCpuPercent, 0.01f)
        assertEquals(12, result.startProgressPercent)
        assertEquals(15, result.endProgressPercent)
        assertFalse(result.networkChangedDuringRun)
    }

    @Test
    fun benchmarkRankingAndCsvExporter_identifiesFastestStableConfigAndEscapesRfc4180() {
        val recorder = TorrentBenchmarkRecorder()

        fun recordRun(
            preset: BenchmarkConfigPreset,
            runStartMs: Long,
            rollingSpeed: Long,
            connected: Int,
            useful: Int,
            stalled: Int,
            timeouts: Int
        ) = run {
            recorder.startRecording(
                preset = preset,
                activeEngineConfigLabel = preset.label,
                settingsMatchedPreset = true,
                torrentId = 1L,
                torrentName = "Linux, \"LTS\" Edition.iso",
                infoHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                networkType = "Wi-Fi",
                startedAtMs = runStartMs
            )
            recorder.recordSample(
                LiveTorrentDiagnosticSnapshot(
                    timestampMs = runStartMs + 1000L,
                    torrentId = 1L,
                    torrentName = "Linux, \"LTS\" Edition.iso",
                    infoHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                    networkType = "Wi-Fi",
                    measuredNetworkThroughputBytesPerSec = rollingSpeed + 50_000L,
                    linkDownstreamCapacityKbps = 100_000,
                    transportAlgorithm = TorrentMixedMode.PEER_PROPORTIONAL,
                    connectedPeers = connected,
                    usefulActivePeers = useful,
                    stalledPeers = stalled,
                    currentPeerAllocation = preset.manualPeers ?: 24,
                    rolling15sDownloadSpeedBytesPerSec = rollingSpeed,
                    instantDownloadSpeedBytesPerSec = rollingSpeed,
                    peakDownloadSpeedBytesPerSec = rollingSpeed + 200_000L,
                    avgThroughputPerPeerBytesPerSec = if (useful > 0) rollingSpeed / useful else 0L,
                    uploadSpeedBytesPerSec = 50_000L,
                    averagePeerRttMs = 55,
                    requestTimeouts = timeouts,
                    diskWriteThroughputBytesPerSec = rollingSpeed,
                    pendingDiskQueueBytes = 65_536L,
                    appMemoryMb = 88.5f,
                    appCpuPercent = 12.0f,
                    progressPercent = 40
                )
            )
            recorder.stopAndFinalize(runStartMs + 30_000L)!!
        }

        val run10 = recordRun(BenchmarkConfigPreset.PEERS_10, 1000L, 1_100_000L, 10, 8, 2, 0)
        // Single run should not claim a fastest winner yet
        assertNull(TorrentBenchmarkRecorder.findFastestStableResult(listOf(run10)))

        val run18 = recordRun(BenchmarkConfigPreset.PEERS_18, 40_000L, 2_400_000L, 18, 15, 3, 0)
        val run36Unstable = recordRun(BenchmarkConfigPreset.PEERS_36, 80_000L, 2_450_000L, 36, 9, 27, 10)
        val allRuns = listOf(run10, run18, run36Unstable)

        val winner = TorrentBenchmarkRecorder.findFastestStableResult(allRuns)
        assertNotNull(winner)
        assertEquals(BenchmarkConfigPreset.PEERS_18, winner!!.preset)

        val csv = TorrentBenchmarkCsvExporter.toCsv(allRuns)
        val lines = csv.trimEnd().split("\r\n")
        assertEquals(4, lines.size) // header + 3 runs
        assertTrue(lines[0].contains("avg_15s_download_bytes_per_sec"))
        assertTrue(lines[0].contains("max_pending_disk_queue_bytes"))
        assertTrue(lines[0].contains("avg_app_cpu_percent"))
        // RFC-4180 escaping of comma and double quotes in torrent name
        assertTrue(lines[1].contains("\"Linux, \"\"LTS\"\" Edition.iso\""))
        assertTrue(lines[2].contains("18 Peers"))
        assertTrue(lines[2].contains("Peer Proportional"))
    }

    private class InMemoryTorrentDao : TorrentDao {
        private val items = MutableStateFlow<List<TorrentEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<TorrentEntity>> = items

        override fun observeById(id: Long): Flow<TorrentEntity?> =
            items.map { list -> list.firstOrNull { it.id == id } }

        override suspend fun getById(id: Long): TorrentEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun getByInfoHash(infoHash: String): TorrentEntity? =
            items.value.firstOrNull { it.infoHash.equals(infoHash, ignoreCase = true) }

        override suspend fun getAll(): List<TorrentEntity> = items.value

        override suspend fun getByStatuses(statuses: List<String>): List<TorrentEntity> =
            items.value.filter { it.status in statuses }
                .sortedWith(compareByDescending<TorrentEntity> { it.priority }.thenBy { it.queueOrder })

        override suspend fun insert(entity: TorrentEntity): Long {
            val assignedId = if (entity.id == 0L) nextId++ else entity.id
            val stored = entity.copy(id = assignedId)
            items.value = items.value.filterNot { it.id == assignedId } + stored
            return assignedId
        }

        override suspend fun updateStatus(id: Long, status: String, errorMessage: String?, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(status = status, errorMessage = errorMessage, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateProgressAndMetrics(
            id: Long,
            downloadedBytes: Long,
            uploadedBytes: Long,
            selectedBytes: Long,
            progress: Float,
            downloadSpeed: Long,
            uploadSpeed: Long,
            connectedPeers: Int,
            seeders: Int,
            leechers: Int,
            etaSeconds: Long?,
            allocatedMaxPeers: Int,
            filesSerialized: String,
            status: String,
            errorMessage: String?,
            updatedAt: Long
        ) {
            items.value = items.value.map {
                if (it.id == id) it.copy(
                    downloadedBytes = downloadedBytes,
                    uploadedBytes = uploadedBytes,
                    selectedBytes = selectedBytes,
                    progress = progress,
                    downloadSpeedBytesPerSec = downloadSpeed,
                    uploadSpeedBytesPerSec = uploadSpeed,
                    connectedPeers = connectedPeers,
                    seeders = seeders,
                    leechers = leechers,
                    etaSeconds = etaSeconds,
                    allocatedMaxPeers = allocatedMaxPeers,
                    filesSerialized = filesSerialized,
                    status = status,
                    errorMessage = errorMessage,
                    updatedAt = updatedAt
                ) else it
            }
        }

        override suspend fun updateMetadata(
            id: Long,
            name: String,
            totalBytes: Long,
            selectedBytes: Long,
            filesSerialized: String,
            selectedFilesCsv: String,
            trackersCsv: String,
            torrentFilePath: String?,
            updatedAt: Long
        ) {
            items.value = items.value.map {
                if (it.id == id) it.copy(
                    name = name,
                    totalBytes = totalBytes,
                    selectedBytes = selectedBytes,
                    filesSerialized = filesSerialized,
                    selectedFilesCsv = selectedFilesCsv,
                    trackersCsv = trackersCsv,
                    torrentFilePath = torrentFilePath,
                    updatedAt = updatedAt
                ) else it
            }
        }

        override suspend fun updateSelectedFiles(
            id: Long,
            selectedFilesCsv: String,
            selectedBytes: Long,
            filesSerialized: String,
            updatedAt: Long
        ) {
            items.value = items.value.map {
                if (it.id == id) it.copy(
                    selectedFilesCsv = selectedFilesCsv,
                    selectedBytes = selectedBytes,
                    filesSerialized = filesSerialized,
                    updatedAt = updatedAt
                ) else it
            }
        }

        override suspend fun updateResumeDataPath(id: Long, resumeDataPath: String?, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(resumeDataPath = resumeDataPath, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateDestination(id: Long, destinationUri: String?, destinationPath: String, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(destinationUri = destinationUri, destinationPath = destinationPath, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updatePriority(id: Long, priority: Int, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(priority = priority, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateQueueOrder(id: Long, queueOrder: Long, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(queueOrder = queueOrder, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateSequential(id: Long, sequential: Boolean, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(sequentialDownload = sequential, updatedAt = updatedAt) else it
            }
        }

        override suspend fun deleteById(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }
    }
}
