package com.example.system.files

import com.example.data.local.LocalFileAuditEntity
import com.example.data.local.LocalFileGrantEntity
import com.example.data.local.SwiRepository
import kotlinx.coroutines.flow.Flow

class LocalFilePermissionRepository(
    private val swiRepository: SwiRepository
) {
    val allGrants: Flow<List<LocalFileGrantEntity>> = swiRepository.localFileGrants
    val allFileAudits: Flow<List<LocalFileAuditEntity>> = swiRepository.localFileAudits

    suspend fun getAllGrantsOnce(): List<LocalFileGrantEntity> =
        swiRepository.getAllLocalFileGrantsOnce()

    suspend fun getGrant(uriString: String): LocalFileGrantEntity? =
        swiRepository.getLocalFileGrant(uriString)

    suspend fun saveGrant(grant: LocalFileGrantEntity) {
        swiRepository.upsertLocalFileGrant(grant)
    }

    suspend fun revokeGrant(uriString: String) {
        swiRepository.updateLocalFileGrantStatus(uriString, "REVOKED")
    }

    suspend fun updateGrantStatus(uriString: String, status: String) {
        swiRepository.updateLocalFileGrantStatus(uriString, status)
    }

    suspend fun recordModification(uriString: String, modifiedAt: Long, sha256: String) {
        swiRepository.updateLocalFileGrantModification(uriString, modifiedAt, sha256)
    }

    suspend fun appendImmutableAudit(audit: LocalFileAuditEntity): Long =
        swiRepository.insertLocalFileAudit(audit)

    suspend fun getAuditsOnce(): List<LocalFileAuditEntity> =
        swiRepository.getLocalFileAuditsOnce()
}
