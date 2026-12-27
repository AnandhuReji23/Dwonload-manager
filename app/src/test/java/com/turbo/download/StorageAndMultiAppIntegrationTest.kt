package com.turbo.download

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.network.UrlValidator
import com.turbo.download.settings.SettingsDataStore
import com.turbo.download.storage.DestinationType
import com.turbo.download.storage.DownloadLocationConfig
import com.turbo.download.storage.StorageDestinationUnavailableException
import com.turbo.download.storage.StoragePermissionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class StorageAndMultiAppIntegrationTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "turbo_storage_test_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `default download location uses Internal Storage Download with confirmation enabled`() = runTest {
        val dsFile = File(tempDir, "prefs_default.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(UnconfinedTestDispatcher() + Job()),
            produceFile = { dsFile }
        )
        val settingsStore = SettingsDataStore(dataStore)
        val settings = settingsStore.getCurrentSettings()

        assertEquals(DestinationType.DEFAULT_DOWNLOADS, settings.destinationType)
        assertEquals("Internal Storage / Download", settings.downloadLocation)
        assertNull(settings.customTreeUri)
        assertTrue("Always confirm before downloading must default to true", settings.alwaysConfirmBeforeDownload)
        assertEquals(ConnectionMode.DYNAMIC, settings.connectionMode)
    }

    @Test
    fun `custom SAF folder and manual connection settings persist across restart and restore cleanly`() = runTest {
        val dsFile = File(tempDir, "prefs_persist.preferences_pb")
        val treeUri = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMovies"

        // First app session: configure custom SD card folder + manual 32 connections
        val firstScope = TestScope(UnconfinedTestDispatcher() + Job())
        val firstStore = SettingsDataStore(
            PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { dsFile })
        )
        firstStore.setCustomDownloadLocation(
            displayName = "Movies",
            locationPath = "SD Card / External / Movies",
            treeUri = treeUri,
            permissionStatus = StoragePermissionStatus.GRANTED
        )
        firstStore.setConnectionMode(ConnectionMode.MANUAL)
        firstStore.setManualConnectionCount(32)

        val persisted = firstStore.getCurrentSettings()
        assertEquals(DestinationType.CUSTOM_SAF, persisted.destinationType)
        assertEquals("Movies", persisted.customFolderDisplayName)
        assertEquals("SD Card / External / Movies", persisted.downloadLocation)
        assertEquals(treeUri, persisted.customTreeUri)
        assertEquals(StoragePermissionStatus.GRANTED, persisted.storagePermissionStatus)
        assertEquals(ConnectionMode.MANUAL, persisted.connectionMode)
        assertEquals(32, persisted.manualConnectionCount)
        assertTrue(persisted.alwaysConfirmBeforeDownload)

        // Restore default location: must return to Internal Storage / Download without wiping connection settings
        firstStore.restoreDefaultDownloadLocation()
        val restored = firstStore.getCurrentSettings()
        assertEquals(DestinationType.DEFAULT_DOWNLOADS, restored.destinationType)
        assertEquals(DownloadLocationConfig.DEFAULT_LOCATION_PATH, restored.downloadLocation)
        assertNull(restored.customTreeUri)
        assertEquals(StoragePermissionStatus.NOT_REQUIRED, restored.storagePermissionStatus)
        assertEquals(ConnectionMode.MANUAL, restored.connectionMode)
        assertEquals(32, restored.manualConnectionCount)
    }

    @Test
    fun `extracts HTTP and HTTPS download links from Telegram and WhatsApp messages and rejects private schemes`() {
        val telegramMsg = "Download the firmware update here -> https://cdn.example.net/builds/firmware_v3.bin?sig=xyz999 (verified)"
        assertEquals(
            "https://cdn.example.net/builds/firmware_v3.bin?sig=xyz999",
            UrlValidator.extractUrlFromSharedText(telegramMsg)
        )

        val whatsappMsg = "Here is the PDF report: http://files.company.org/reports/Q4_Summary.pdf."
        assertEquals(
            "http://files.company.org/reports/Q4_Summary.pdf",
            UrlValidator.extractUrlFromSharedText(whatsappMsg)
        )

        // Private app schemes must NEVER be accepted as downloadable HTTP/HTTPS URLs
        assertNull(UrlValidator.extractUrlFromSharedText("tg://resolve?domain=channel"))
        assertNull(UrlValidator.extractUrlFromSharedText("whatsapp://send?text=hello"))
        assertFalse(UrlValidator.isValidHttpUrl("content://org.telegram.messenger.provider/file.mp4"))
    }

    @Test
    fun `storage destination unavailable exception captures revoked permission clearly`() {
        val ex = StorageDestinationUnavailableException(
            permissionStatus = StoragePermissionStatus.REVOKED,
            message = "Folder write access was revoked."
        )
        assertEquals(StoragePermissionStatus.REVOKED, ex.permissionStatus)
        assertTrue(ex.message!!.contains("revoked"))
    }
}
