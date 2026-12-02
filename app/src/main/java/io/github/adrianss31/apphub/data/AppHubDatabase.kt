package io.github.adrianss31.apphub.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracked_apps")
data class TrackedAppEntity(
    @PrimaryKey val repoFullName: String,
    val displayName: String,
    val packageName: String,
    val isPrivate: Boolean = false,
    val apkAssetPattern: String = "*.apk",
    val latestTag: String? = null,
    val latestVersionName: String? = null,
    val latestAssetName: String? = null,
    val latestAssetUrl: String? = null,
    val latestBrowserDownloadUrl: String? = null,
    val latestAssetSize: Long = 0L,
    val latestReleaseNotes: String? = null,
    val latestPublishedAt: String? = null,
    val lastCheckedAt: Long = 0L,
    val lastCheckError: String? = null,
    val lastBackupAt: Long = 0L,
    val lastBackupBytes: Long = 0L,
    val sortOrder: Int = 100,
)

@Entity(tableName = "backup_records")
data class BackupRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val createdAt: Long,
    val fileName: String,
    val documentUri: String,
    val totalBytes: Long,
    val appCount: Int,
    val appPackagesCsv: String,
    val isAuto: Boolean = false,
)

@Dao
interface TrackedAppDao {
    @Query("SELECT * FROM tracked_apps ORDER BY sortOrder ASC, displayName ASC")
    fun observeAll(): Flow<List<TrackedAppEntity>>

    @Query("SELECT * FROM tracked_apps ORDER BY sortOrder ASC, displayName ASC")
    suspend fun getAll(): List<TrackedAppEntity>

    @Query("SELECT * FROM tracked_apps WHERE repoFullName = :repoFullName")
    suspend fun getByRepo(repoFullName: String): TrackedAppEntity?

    @Query("SELECT * FROM tracked_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): TrackedAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TrackedAppEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entities: List<TrackedAppEntity>)

    @Query("DELETE FROM tracked_apps WHERE repoFullName = :repoFullName")
    suspend fun deleteByRepo(repoFullName: String)

    @Query("UPDATE tracked_apps SET lastBackupAt = :timestamp, lastBackupBytes = :bytes WHERE packageName = :packageName")
    suspend fun updateBackupStats(packageName: String, timestamp: Long, bytes: Long)
}

@Dao
interface BackupRecordDao {
    @Query("SELECT * FROM backup_records ORDER BY createdAt DESC LIMIT 50")
    fun observeAll(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backup_records ORDER BY createdAt DESC")
    suspend fun getAll(): List<BackupRecordEntity>

    @Insert
    suspend fun insert(record: BackupRecordEntity): Long

    @Query("DELETE FROM backup_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM backup_records WHERE documentUri = :documentUri")
    suspend fun deleteByDocumentUri(documentUri: String)
}

@Database(
    entities = [TrackedAppEntity::class, BackupRecordEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppHubDatabase : RoomDatabase() {
    abstract fun trackedAppDao(): TrackedAppDao
    abstract fun backupRecordDao(): BackupRecordDao

    companion object {
        @Volatile
        private var instance: AppHubDatabase? = null

        fun get(context: Context): AppHubDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppHubDatabase::class.java,
                    "apphub.db",
                ).build().also { instance = it }
            }
        }
    }
}

object DefaultCatalog {
    fun seedApps(): List<TrackedAppEntity> = listOf(
        TrackedAppEntity(
            repoFullName = "Adrianss31/low-freq-hunter-android",
            displayName = "Low-Freq Hunter",
            packageName = "io.github.adrianss31.lowfreqhunter",
            isPrivate = false,
            sortOrder = 1,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/mithril",
            displayName = "Mithril",
            packageName = "it.mithril.app",
            isPrivate = false,
            sortOrder = 2,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/microsoft-rewards-android",
            displayName = "Rewards Auto",
            packageName = "io.github.adrianss31.rewardsauto",
            isPrivate = true,
            sortOrder = 3,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/sottovoce",
            displayName = "Sottovoce",
            packageName = "it.sottovoce.app",
            isPrivate = false,
            sortOrder = 4,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/spese",
            displayName = "Spese",
            packageName = "it.avanzi.spese",
            isPrivate = false,
            sortOrder = 5,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/SwitchPulse",
            displayName = "SwitchPulse",
            packageName = "com.switchpulse.app",
            isPrivate = false,
            sortOrder = 6,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/park-spot",
            displayName = "Parkspot",
            packageName = "io.github.adrianss31.parkspot",
            isPrivate = true,
            sortOrder = 7,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/AppHub",
            displayName = "AppHub",
            packageName = "io.github.adrianss31.apphub",
            isPrivate = false,
            sortOrder = 8,
        ),
        TrackedAppEntity(
            repoFullName = "Adrianss31/foglia",
            displayName = "Foglia",
            packageName = "io.github.adrianss31.foglia",
            isPrivate = false,
            sortOrder = 9,
        ),
    )
}
