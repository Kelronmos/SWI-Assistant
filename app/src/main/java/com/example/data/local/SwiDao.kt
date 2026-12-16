package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SwiDao {
    // Sessions
    @Query("SELECT * FROM conversation_sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<ConversationSessionEntity>>

    @Query("SELECT * FROM conversation_sessions ORDER BY updatedAt DESC")
    suspend fun getAllSessionsOnce(): List<ConversationSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ConversationSessionEntity): Long

    @Query("UPDATE conversation_sessions SET updatedAt = :updatedAt, engineId = :engineId, personaId = :personaId, title = :title WHERE id = :sessionId")
    suspend fun updateSessionMeta(sessionId: Long, title: String, personaId: String, engineId: String, updatedAt: Long)

    @Query("DELETE FROM conversation_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    // Messages
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun getMessagesForSessionOnce(sessionId: Long): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages ORDER BY createdAt DESC LIMIT 500")
    suspend fun getAllMessagesOnce(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSessionMessages(sessionId: Long)

    // Long-term memory
    @Query("SELECT * FROM memory_entries ORDER BY importance DESC, createdAt DESC")
    fun observeMemories(): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memory_entries WHERE personaScope = 'shared' OR personaScope = :personaId ORDER BY importance DESC, createdAt DESC LIMIT 20")
    suspend fun getRelevantMemories(personaId: String): List<MemoryEntryEntity>

    @Query("SELECT * FROM memory_entries ORDER BY createdAt DESC")
    suspend fun getAllMemoriesOnce(): List<MemoryEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: MemoryEntryEntity): Long

    @Query("DELETE FROM memory_entries WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    // Governance audit trail
    @Query("SELECT * FROM governance_audits ORDER BY timestamp DESC LIMIT 200")
    fun observeAudits(): Flow<List<GovernanceAuditEntity>>

    @Query("SELECT * FROM governance_audits ORDER BY timestamp DESC LIMIT 200")
    suspend fun getAllAuditsOnce(): List<GovernanceAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAudit(audit: GovernanceAuditEntity): Long

    @Query("DELETE FROM governance_audits")
    suspend fun clearAudits()

    // Backups
    @Query("SELECT * FROM backup_snapshots ORDER BY createdAt DESC LIMIT 50")
    fun observeBackups(): Flow<List<BackupSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(backup: BackupSnapshotEntity): Long

    // Local File Grants
    @Query("SELECT * FROM local_file_grants ORDER BY grantedTimestamp DESC")
    fun observeLocalFileGrants(): Flow<List<LocalFileGrantEntity>>

    @Query("SELECT * FROM local_file_grants ORDER BY grantedTimestamp DESC")
    suspend fun getAllLocalFileGrantsOnce(): List<LocalFileGrantEntity>

    @Query("SELECT * FROM local_file_grants WHERE uriString = :uriString LIMIT 1")
    suspend fun getLocalFileGrant(uriString: String): LocalFileGrantEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalFileGrant(grant: LocalFileGrantEntity)

    @Query("UPDATE local_file_grants SET revocationStatus = :status WHERE uriString = :uriString")
    suspend fun updateLocalFileGrantStatus(uriString: String, status: String)

    @Query("UPDATE local_file_grants SET lastAccessedAtMs = :accessedAt WHERE uriString = :uriString")
    suspend fun touchLocalFileGrantAccess(uriString: String, accessedAt: Long)

    @Query("UPDATE local_file_grants SET lastAccessedAtMs = :modifiedAt, lastModifiedAtMs = :modifiedAt, lastKnownSha256 = :sha256 WHERE uriString = :uriString")
    suspend fun updateLocalFileGrantModification(uriString: String, modifiedAt: Long, sha256: String)

    // Immutable Local File Audits (insert & read only)
    @Query("SELECT * FROM local_file_audits ORDER BY timestamp DESC, eventId DESC LIMIT 300")
    fun observeLocalFileAudits(): Flow<List<LocalFileAuditEntity>>

    @Query("SELECT * FROM local_file_audits ORDER BY timestamp DESC, eventId DESC LIMIT 300")
    suspend fun getLocalFileAuditsOnce(): List<LocalFileAuditEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLocalFileAudit(audit: LocalFileAuditEntity): Long

    // Local Offline AI Models
    @Query("SELECT * FROM local_ai_models ORDER BY importedAtMs DESC")
    fun observeLocalAiModels(): Flow<List<LocalAiModelEntity>>

    @Query("SELECT * FROM local_ai_models ORDER BY importedAtMs DESC")
    suspend fun getLocalAiModelsOnce(): List<LocalAiModelEntity>

    @Query("SELECT * FROM local_ai_models WHERE modelId = :modelId LIMIT 1")
    suspend fun getLocalAiModel(modelId: String): LocalAiModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalAiModel(model: LocalAiModelEntity)

    @Query("DELETE FROM local_ai_models WHERE modelId = :modelId")
    suspend fun deleteLocalAiModel(modelId: String)
}
