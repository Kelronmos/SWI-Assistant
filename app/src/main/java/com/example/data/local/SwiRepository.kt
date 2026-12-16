package com.example.data.local

import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest

class SwiRepository(private val dao: SwiDao) {
    val sessions: Flow<List<ConversationSessionEntity>> = dao.observeSessions()
    val memories: Flow<List<MemoryEntryEntity>> = dao.observeMemories()
    val audits: Flow<List<GovernanceAuditEntity>> = dao.observeAudits()
    val backups: Flow<List<BackupSnapshotEntity>> = dao.observeBackups()

    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>> =
        dao.observeMessages(sessionId)

    suspend fun ensureInitialSession(personaId: String, engineId: String): Long {
        val existing = dao.getAllSessionsOnce()
        if (existing.isNotEmpty()) return existing.first().id
        return dao.insertSession(
            ConversationSessionEntity(
                title = "Sovereign Command Channel",
                personaId = personaId,
                engineId = engineId
            )
        )
    }

    suspend fun createSession(title: String, personaId: String, engineId: String): Long =
        dao.insertSession(
            ConversationSessionEntity(
                title = title,
                personaId = personaId,
                engineId = engineId
            )
        )

    suspend fun updateSessionMeta(
        sessionId: Long,
        title: String,
        personaId: String,
        engineId: String
    ) {
        dao.updateSessionMeta(
            sessionId = sessionId,
            title = title,
            personaId = personaId,
            engineId = engineId,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun deleteSession(sessionId: Long) = dao.deleteSession(sessionId)

    suspend fun getSessionMessagesOnce(sessionId: Long): List<ChatMessageEntity> =
        dao.getMessagesForSessionOnce(sessionId)

    suspend fun insertMessage(message: ChatMessageEntity): Long = dao.insertMessage(message)

    suspend fun clearSessionMessages(sessionId: Long) = dao.clearSessionMessages(sessionId)

    suspend fun getRelevantMemories(personaId: String): List<MemoryEntryEntity> =
        dao.getRelevantMemories(personaId)

    suspend fun addMemory(personaScope: String, category: String, fact: String, importance: Int = 3): Long {
        val id = dao.insertMemory(
            MemoryEntryEntity(
                personaScope = personaScope,
                category = category,
                fact = fact,
                importance = importance.coerceIn(1, 5)
            )
        )
        logAudit(
            eventType = "MEMORY_STORE",
            actor = personaScope.uppercase(),
            summary = "Persisted local memory [$category]: ${fact.take(80)}",
            status = "PASS"
        )
        return id
    }

    suspend fun deleteMemory(id: Long) = dao.deleteMemory(id)

    suspend fun logAudit(
        eventType: String,
        actor: String,
        summary: String,
        status: String
    ) {
        val ts = System.currentTimeMillis()
        val digest = sha256("$ts|$eventType|$actor|$status|$summary")
        dao.insertAudit(
            GovernanceAuditEntity(
                eventType = eventType,
                actor = actor,
                summary = summary,
                sha256Hash = digest,
                status = status,
                timestamp = ts
            )
        )
    }

    suspend fun clearAudits() = dao.clearAudits()

    suspend fun recordBackup(snapshot: BackupSnapshotEntity): Long = dao.insertBackup(snapshot)

    suspend fun getAllSessionsOnce(): List<ConversationSessionEntity> = dao.getAllSessionsOnce()
    suspend fun getAllMessagesOnce(): List<ChatMessageEntity> = dao.getAllMessagesOnce()
    suspend fun getAllMemoriesOnce(): List<MemoryEntryEntity> = dao.getAllMemoriesOnce()
    suspend fun getAllAuditsOnce(): List<GovernanceAuditEntity> = dao.getAllAuditsOnce()

    // Conversation & Memory offline search helpers
    suspend fun searchMessagesOffline(query: String): List<ChatMessageEntity> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return dao.getAllMessagesOnce().filter { it.content.contains(q, ignoreCase = true) }
    }

    suspend fun searchMemoriesOffline(query: String): List<MemoryEntryEntity> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return dao.getAllMemoriesOnce().filter { it.fact.contains(q, ignoreCase = true) }
    }

    // Local File Grants
    val localFileGrants: Flow<List<LocalFileGrantEntity>> = dao.observeLocalFileGrants()
    val localFileAudits: Flow<List<LocalFileAuditEntity>> = dao.observeLocalFileAudits()
    val localAiModels: Flow<List<LocalAiModelEntity>> = dao.observeLocalAiModels()

    suspend fun getAllLocalFileGrantsOnce(): List<LocalFileGrantEntity> = dao.getAllLocalFileGrantsOnce()
    suspend fun getLocalFileGrant(uriString: String): LocalFileGrantEntity? = dao.getLocalFileGrant(uriString)
    suspend fun upsertLocalFileGrant(grant: LocalFileGrantEntity) = dao.upsertLocalFileGrant(grant)
    suspend fun updateLocalFileGrantStatus(uriString: String, status: String) =
        dao.updateLocalFileGrantStatus(uriString, status)
    suspend fun touchLocalFileGrantAccess(uriString: String, accessedAt: Long) =
        dao.touchLocalFileGrantAccess(uriString, accessedAt)
    suspend fun updateLocalFileGrantModification(uriString: String, modifiedAt: Long, sha256: String) =
        dao.updateLocalFileGrantModification(uriString, modifiedAt, sha256)

    // Immutable File Audit Logging (with SHA-256 chain & governance mirror)
    suspend fun insertLocalFileAudit(audit: LocalFileAuditEntity): Long {
        val prevHash = dao.getLocalFileAuditsOnce().firstOrNull()?.entryChainSha256 ?: "GENESIS_SWI_FILE_AUDIT"
        val chainHash = sha256(
            "$prevHash|${audit.requestId}|${audit.authorityId}|${audit.resourceIdentifier}|${audit.operation}|" +
                "${audit.scope}|${audit.timestamp}|${audit.authorizationState}|${audit.androidGrantState}|" +
                "${audit.integrityState}|${audit.executionResult}|${audit.errorCode}|${audit.newSha256}"
        )
        val rowId = dao.insertLocalFileAudit(audit.copy(entryChainSha256 = chainHash))
        logAudit(
            eventType = "FILE_${audit.operation}",
            actor = audit.authorityId.ifBlank { "SWI_KERNEL" },
            summary = "${audit.operation} ${audit.resourceIdentifier} -> ${audit.executionResult} [${audit.authorizationState}/${audit.integrityState}]",
            status = when (audit.executionResult) {
                "SUCCESS", "COMPLETED", "VERIFIED" -> "PASS"
                "REFUSED", "FAILED", "INTEGRITY_MISMATCH" -> "BLOCK"
                else -> "WARN"
            }
        )
        return rowId
    }

    suspend fun getLocalFileAuditsOnce(): List<LocalFileAuditEntity> = dao.getLocalFileAuditsOnce()

    // Local Offline AI Models
    suspend fun getLocalAiModelsOnce(): List<LocalAiModelEntity> = dao.getLocalAiModelsOnce()
    suspend fun getLocalAiModel(modelId: String): LocalAiModelEntity? = dao.getLocalAiModel(modelId)
    suspend fun upsertLocalAiModel(model: LocalAiModelEntity) = dao.upsertLocalAiModel(model)
    suspend fun deleteLocalAiModel(modelId: String) = dao.deleteLocalAiModel(modelId)

    companion object {
        fun sha256(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
