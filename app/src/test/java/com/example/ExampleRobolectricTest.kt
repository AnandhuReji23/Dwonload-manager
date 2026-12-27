package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.turbo.download.data.database.TurboDatabase
import com.turbo.download.data.database.entities.DownloadEntity
import com.turbo.download.data.database.entities.SegmentEntity
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.SegmentStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Turbo Download Manager`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Turbo Download Manager", appName)
    }

    @Test
    fun `room database persists download and segments with cascade delete`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TurboDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val downloadId = db.downloadDao().insertDownload(
                DownloadEntity(
                    url = "https://example.com/archive.zip",
                    filename = "archive.zip",
                    totalBytes = 10_000L,
                    status = DownloadStatus.DOWNLOADING,
                    connectionMode = ConnectionMode.DYNAMIC,
                    actualConnectionCount = 4
                )
            )
            db.segmentDao().insertAll(
                listOf(
                    SegmentEntity(downloadId = downloadId, segmentIndex = 0, startByte = 0L, endByte = 4999L, downloadedBytes = 2500L, status = SegmentStatus.DOWNLOADING),
                    SegmentEntity(downloadId = downloadId, segmentIndex = 1, startByte = 5000L, endByte = 9999L, downloadedBytes = 5000L, status = SegmentStatus.COMPLETED)
                )
            )

            val persisted = db.downloadDao().getDownloadById(downloadId)
            val segments = db.segmentDao().getSegmentsForDownload(downloadId)
            assertNotNull(persisted)
            assertEquals(2, segments.size)
            assertEquals(2500L, segments[0].downloadedBytes)

            db.downloadDao().deleteDownloadById(downloadId)
            assertEquals(0, db.segmentDao().getSegmentsForDownload(downloadId).size)
        } finally {
            db.close()
        }
    }
}
