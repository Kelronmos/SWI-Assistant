package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversation_sessions")
data class ConversationSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val personaId: String,
    val engineId: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val role: String, // "user" | "assistant" | "system"
    val personaId: String,
    val engineId: String,
    val modelLabel: String,
    val content: String,
    val imagePath: String? = null,
    val latencyMs: Long = 0L,
    val tokenEstimate: Int = 0,
    val governanceStatus: String = "VERIFIED", // "VERIFIED" | "REDACTED" | "BLOCKED"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_entries")
data class MemoryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personaScope: String, // "shared" | "joe" | "alita"
    val category: String,     // "PREFERENCE" | "SYSTEM" | "GOVERNANCE" | "CONTEXT"
    val fact: String,
    val importance: Int = 3,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "governance_audits")
data class GovernanceAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventType: String, // "LLM_DISPATCH" | "PII_REDACTION" | "BOUNDARY_CHECK" | "ACTION_INTENT" | "BACKUP" | "RECOVERY_CHECK"
    val actor: String,     // "JOE" | "ALITA" | "SWI_KERNEL" | "USER"
    val summary: String,
    val sha256Hash: String,
    val status: String,    // "PASS" | "WARN" | "BLOCK"
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "backup_snapshots")
data class BackupSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val target: String, // "APP_ARCHIVE" | "LOCAL_SAF" | "GITHUB_GIST"
    val itemCount: Int,
    val sizeBytes: Long,
    val checksumSha256: String,
    val location: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_file_grants")
data class LocalFileGrantEntity(
    @PrimaryKey val uriString: String,
    val displayName: String,
    val grantType: String, // "TREE" | "DOCUMENT"
    val grantFlags: Int,
    val grantedTimestamp: Long,
    val authorityId: String,
    val approvedScope: String,
    val approvedOperationsCsv: String,
    val authorizationExpiryMs: Long,
    val revocationStatus: String = "ACTIVE", // "ACTIVE" | "REVOKED" | "EXPIRED" | "MISSING_PLATFORM_GRANT"
    val lastAccessedAtMs: Long = 0L,
    val lastModifiedAtMs: Long = 0L,
    val lastKnownSha256: String = ""
)

@Entity(tableName = "local_file_audits")
data class LocalFileAuditEntity(
    @PrimaryKey(autoGenerate = true) val eventId: Long = 0,
    val requestId: String,
    val authorityId: String,
    val resourceIdentifier: String,
    val operation: String,
    val scope: String,
    val timestamp: Long = System.currentTimeMillis(),
    val authorizationState: String,
    val androidGrantState: String,
    val integrityState: String,
    val executionResult: String,
    val errorCode: String = "NONE",
    val previousSha256: String = "",
    val newSha256: String = "",
    val providerResponse: String = "",
    val entryChainSha256: String = ""
)

@Entity(tableName = "local_ai_models")
data class LocalAiModelEntity(
    @PrimaryKey val modelId: String,
    val modelName: String,
    val modelFamily: String,
    val fileName: String,
    val localFilePath: String,
    val sizeBytes: Long,
    val sha256Hash: String,
    val quantization: String,
    val architecture: String,
    val contextLength: Int,
    val ggufVersion: Int,
    val verificationStatus: String, // "VERIFIED" | "CORRUPTED" | "UNSUPPORTED_FORMAT" | "PENDING"
    val availabilityStatus: String, // "OFFLINE_READY" | "MISSING_FILE" | "INSUFFICIENT_RAM"
    val loadingStatus: String = "UNLOADED", // "UNLOADED" | "LOADING" | "LOADED" | "ERROR"
    val importedAtMs: Long = System.currentTimeMillis(),
    val lastUsedAtMs: Long = 0L
)
