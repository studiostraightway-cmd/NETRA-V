package com.example.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources ORDER BY createdAt DESC")
    suspend fun getAll(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE sources SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE sources SET url = :newUrl WHERE id = :id AND url = :oldUrl")
    suspend fun updateUrl(id: Long, oldUrl: String, newUrl: String)
}

@Dao
interface ConfigurationDao {
    @Query("SELECT * FROM configurations WHERE sourceId = :sourceId ORDER BY version DESC")
    fun observeBySource(sourceId: Long): Flow<List<ConfigurationEntity>>

    @Query("SELECT * FROM configurations WHERE sourceId = :sourceId ORDER BY version DESC")
    suspend fun getBySource(sourceId: Long): List<ConfigurationEntity>

    @Query("SELECT MAX(version) FROM configurations WHERE sourceId = :sourceId")
    suspend fun getMaxVersion(sourceId: Long): Int?

    @Query("UPDATE configurations SET isActive = 0 WHERE sourceId = :sourceId")
    suspend fun deactivateAllForSource(sourceId: Long)

    @Query("UPDATE configurations SET isActive = 1 WHERE id = :configId")
    suspend fun activate(configId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(config: ConfigurationEntity): Long

    @Update
    suspend fun update(config: ConfigurationEntity)

    @Query("SELECT * FROM configurations WHERE sourceId = :sourceId ORDER BY version DESC LIMIT 1")
    suspend fun getLatest(sourceId: Long): ConfigurationEntity?

    @Query("SELECT * FROM configurations ORDER BY createdAt DESC")
    suspend fun getAll(): List<ConfigurationEntity>
}

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY compositeScore DESC, CASE WHEN latencyMs IS NULL THEN 99999 ELSE latencyMs END ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers")
    suspend fun getAll(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE sourceId = :sourceId")
    suspend fun getBySource(sourceId: Long): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ServerEntity?

    @Query("SELECT * FROM servers WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(server: ServerEntity): Long

    @Update
    suspend fun update(server: ServerEntity)

    @Query("UPDATE servers SET isLastSuccessful = 0")
    suspend fun clearLastSuccessful()

    @Query("UPDATE servers SET isLastSuccessful = 1 WHERE id = :id")
    suspend fun markLastSuccessful(id: Long)

    @Query("DELETE FROM servers WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: Long)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM servers WHERE sourceId = :sourceId AND id NOT IN (:keepIds)")
    suspend fun deleteExceptIds(sourceId: Long, keepIds: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExcluded(entry: ExcludedServerEntity)

    @Query("SELECT fingerprint FROM excluded_servers")
    suspend fun getExcludedFingerprints(): List<String>

    @Query("SELECT * FROM excluded_servers WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getExcluded(fingerprint: String): ExcludedServerEntity?
}

@Dao
interface ServerHealthDao {
    @Query("SELECT * FROM server_health WHERE serverId = :serverId ORDER BY testedAt DESC LIMIT :limit")
    fun observeForServer(serverId: Long, limit: Int = 30): Flow<List<ServerHealthEntity>>

    @Query("SELECT * FROM server_health WHERE serverId = :serverId ORDER BY testedAt DESC LIMIT :limit")
    suspend fun getRecentForServer(serverId: Long, limit: Int = 20): List<ServerHealthEntity>

    @Query("SELECT * FROM server_health ORDER BY testedAt DESC LIMIT :limit")
    fun observeRecentAll(limit: Int = 100): Flow<List<ServerHealthEntity>>

    @Insert
    suspend fun insert(entry: ServerHealthEntity): Long

    @Query("DELETE FROM server_health WHERE testedAt < :olderThan")
    suspend fun pruneOlderThan(olderThan: Long)
}

@Dao
interface ConnectionHistoryDao {
    @Query("SELECT * FROM connection_history ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ConnectionHistoryEntity>>

    @Query("SELECT * FROM connection_history ORDER BY startedAt DESC")
    suspend fun getAll(): List<ConnectionHistoryEntity>

    @Insert
    suspend fun insert(entry: ConnectionHistoryEntity): Long

    @Update
    suspend fun update(entry: ConnectionHistoryEntity)

    @Query("DELETE FROM connection_history")
    suspend fun clearAll()
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: AppSettingsEntity)
}

@Dao
interface DiagnosticReportDao {
    @Query("SELECT * FROM diagnostic_reports ORDER BY createdAt DESC LIMIT 50")
    fun observeAll(): Flow<List<DiagnosticReportEntity>>

    @Query("SELECT * FROM diagnostic_reports ORDER BY createdAt DESC LIMIT 50")
    suspend fun getAll(): List<DiagnosticReportEntity>

    @Insert
    suspend fun insert(report: DiagnosticReportEntity): Long

    @Query("DELETE FROM diagnostic_reports WHERE id = :id")
    suspend fun deleteById(id: Long)
}
