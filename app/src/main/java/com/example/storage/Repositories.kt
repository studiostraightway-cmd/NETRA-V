package com.example.storage

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingsRepository(private val dao: AppSettingsDao) {
    val settings: Flow<AppSettingsEntity> = dao.observeSettings().map { it ?: AppSettingsEntity() }

    suspend fun get(): AppSettingsEntity = dao.getSettings() ?: AppSettingsEntity()

    suspend fun update(transform: (AppSettingsEntity) -> AppSettingsEntity): AppSettingsEntity {
        val next = transform(get()).copy(id = 1)
        dao.upsert(next)
        return next
    }

    suspend fun save(entity: AppSettingsEntity) {
        dao.upsert(entity.copy(id = 1))
    }
}

class HistoryRepository(private val dao: ConnectionHistoryDao) {
    val history: Flow<List<ConnectionHistoryEntity>> = dao.observeAll()

    suspend fun getAll(): List<ConnectionHistoryEntity> = dao.getAll()

    suspend fun insert(entry: ConnectionHistoryEntity): Long = dao.insert(entry)

    suspend fun update(entry: ConnectionHistoryEntity) = dao.update(entry)

    suspend fun clearAll() = dao.clearAll()
}

class DiagnosticsRepository(private val dao: DiagnosticReportDao) {
    val reports: Flow<List<DiagnosticReportEntity>> = dao.observeAll()

    suspend fun getAll(): List<DiagnosticReportEntity> = dao.getAll()

    suspend fun insert(report: DiagnosticReportEntity): Long = dao.insert(report)

    suspend fun deleteById(id: Long) = dao.deleteById(id)
}
