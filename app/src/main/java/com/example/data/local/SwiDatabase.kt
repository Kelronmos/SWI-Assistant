package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationSessionEntity::class,
        ChatMessageEntity::class,
        MemoryEntryEntity::class,
        GovernanceAuditEntity::class,
        BackupSnapshotEntity::class,
        LocalFileGrantEntity::class,
        LocalFileAuditEntity::class,
        LocalAiModelEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class SwiDatabase : RoomDatabase() {
    abstract fun swiDao(): SwiDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_file_grants` (
                        `uriString` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `grantType` TEXT NOT NULL,
                        `grantFlags` INTEGER NOT NULL,
                        `grantedTimestamp` INTEGER NOT NULL,
                        `authorityId` TEXT NOT NULL,
                        `approvedScope` TEXT NOT NULL,
                        `approvedOperationsCsv` TEXT NOT NULL,
                        `authorizationExpiryMs` INTEGER NOT NULL,
                        `revocationStatus` TEXT NOT NULL,
                        `lastAccessedAtMs` INTEGER NOT NULL,
                        `lastModifiedAtMs` INTEGER NOT NULL,
                        `lastKnownSha256` TEXT NOT NULL,
                        PRIMARY KEY(`uriString`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_file_audits` (
                        `eventId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `requestId` TEXT NOT NULL,
                        `authorityId` TEXT NOT NULL,
                        `resourceIdentifier` TEXT NOT NULL,
                        `operation` TEXT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `authorizationState` TEXT NOT NULL,
                        `androidGrantState` TEXT NOT NULL,
                        `integrityState` TEXT NOT NULL,
                        `executionResult` TEXT NOT NULL,
                        `errorCode` TEXT NOT NULL,
                        `previousSha256` TEXT NOT NULL,
                        `newSha256` TEXT NOT NULL,
                        `providerResponse` TEXT NOT NULL,
                        `entryChainSha256` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_ai_models` (
                        `modelId` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `modelFamily` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `sha256Hash` TEXT NOT NULL,
                        `quantization` TEXT NOT NULL,
                        `architecture` TEXT NOT NULL,
                        `contextLength` INTEGER NOT NULL,
                        `ggufVersion` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        `availabilityStatus` TEXT NOT NULL,
                        `loadingStatus` TEXT NOT NULL,
                        `importedAtMs` INTEGER NOT NULL,
                        `lastUsedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`modelId`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: SwiDatabase? = null

        fun getInstance(context: Context): SwiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SwiDatabase::class.java,
                    "swi_governance_core.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
