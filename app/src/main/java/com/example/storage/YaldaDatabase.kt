package com.example.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SourceEntity::class,
        ConfigurationEntity::class,
        ServerEntity::class,
        ServerHealthEntity::class,
        ConnectionHistoryEntity::class,
        AppSettingsEntity::class,
        DiagnosticReportEntity::class,
        ExcludedServerEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class YaldaDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun configurationDao(): ConfigurationDao
    abstract fun serverDao(): ServerDao
    abstract fun serverHealthDao(): ServerHealthDao
    abstract fun connectionHistoryDao(): ConnectionHistoryDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun diagnosticReportDao(): DiagnosticReportDao

    companion object {
        private const val DB_NAME = "yalda_vpn_v2.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN socksPort INTEGER NOT NULL DEFAULT 1080")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN httpPort INTEGER NOT NULL DEFAULT 8080")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS excluded_servers (" +
                        "fingerprint TEXT NOT NULL PRIMARY KEY, " +
                        "removedAt INTEGER NOT NULL, " +
                        "displayName TEXT NOT NULL, " +
                        "host TEXT NOT NULL)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN networkProfile TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN tlsClientFingerprint TEXT NOT NULL DEFAULT 'AUTO'")
            }
        }

        @Volatile
        private var instance: YaldaDatabase? = null

        fun getInstance(context: Context): YaldaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    YaldaDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING) // Crash-safe atomic transactions
                    .build()
                    .also { instance = it }
            }
        }
    }
}
