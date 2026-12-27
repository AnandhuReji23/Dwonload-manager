package com.turbo.download.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.turbo.download.data.database.dao.DownloadDao
import com.turbo.download.data.database.dao.SegmentDao
import com.turbo.download.data.database.dao.TorrentDao
import com.turbo.download.data.database.entities.DownloadEntity
import com.turbo.download.data.database.entities.SegmentEntity
import com.turbo.download.data.database.entities.TorrentEntity
import com.turbo.download.domain.model.ConnectionMode
import com.turbo.download.domain.model.DownloadStatus
import com.turbo.download.domain.model.SegmentStatus

class DatabaseConverters {
    @TypeConverter
    fun fromDownloadStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)

    @TypeConverter
    fun fromSegmentStatus(status: SegmentStatus): String = status.name

    @TypeConverter
    fun toSegmentStatus(value: String): SegmentStatus =
        runCatching { SegmentStatus.valueOf(value) }.getOrDefault(SegmentStatus.PENDING)

    @TypeConverter
    fun fromConnectionMode(mode: ConnectionMode): String = mode.name

    @TypeConverter
    fun toConnectionMode(value: String): ConnectionMode =
        runCatching { ConnectionMode.valueOf(value) }.getOrDefault(ConnectionMode.DYNAMIC)
}

@Database(
    entities = [DownloadEntity::class, SegmentEntity::class, TorrentEntity::class],
    version = 5,
    exportSchema = false
)
@TypeConverters(DatabaseConverters::class)
abstract class TurboDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun segmentDao(): SegmentDao
    abstract fun torrentDao(): TorrentDao

    companion object {
        const val DATABASE_NAME = "turbo_download_manager.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN elapsedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN expectedSha256 TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN verifiedSha256 TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN customDestinationTreeUri TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN priority INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE downloads ADD COLUMN queueOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE downloads SET queueOrder = createdAt WHERE queueOrder = 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN sourcePlatform TEXT NOT NULL DEFAULT 'Direct'")
                db.execSQL("ALTER TABLE downloads ADD COLUMN mediaType TEXT NOT NULL DEFAULT 'FILE'")
                db.execSQL("ALTER TABLE downloads ADD COLUMN selectedQuality TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN resolution TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN videoCodec TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN audioFormat TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN audioBitrateKbps INTEGER")
                db.execSQL("ALTER TABLE downloads ADD COLUMN sampleRateHz INTEGER")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `torrents` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `infoHash` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sourceUri` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `torrentFilePath` TEXT,
                        `destinationUri` TEXT,
                        `destinationPath` TEXT NOT NULL,
                        `customDestinationTreeUri` TEXT,
                        `totalBytes` INTEGER NOT NULL,
                        `selectedBytes` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `uploadedBytes` INTEGER NOT NULL,
                        `progress` REAL NOT NULL,
                        `downloadSpeedBytesPerSec` INTEGER NOT NULL,
                        `uploadSpeedBytesPerSec` INTEGER NOT NULL,
                        `connectedPeers` INTEGER NOT NULL,
                        `seeders` INTEGER NOT NULL,
                        `leechers` INTEGER NOT NULL,
                        `etaSeconds` INTEGER,
                        `status` TEXT NOT NULL,
                        `filesSerialized` TEXT NOT NULL,
                        `selectedFilesCsv` TEXT NOT NULL,
                        `trackersCsv` TEXT NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `queueOrder` INTEGER NOT NULL,
                        `sequentialDownload` INTEGER NOT NULL,
                        `allocatedMaxPeers` INTEGER NOT NULL,
                        `resumeDataPath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `errorMessage` TEXT,
                        `sourceApp` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_torrents_infoHash` ON `torrents` (`infoHash`)")
            }
        }

        fun create(context: Context): TurboDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TurboDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
