package com.example.system.files

import com.example.data.local.LocalFileAuditEntity

/**
 * Writes tamper-evident, immutable 12-field audit records for every local file access
 * request, denial, biometric failure, conflict, integrity check, execution, and revocation.
 */
class LocalFileAuditLogger(
    private val permissionRepository: LocalFilePermissionRepository
) {
    suspend fun recordEvent(
        requestId: String,
        authorityId: String,
        resourceIdentifier: String,
        operation: FileOperationType,
        scope: String,
        authorizationState: FileAuthorizationState,
        androidGrantState: AndroidGrantState,
        integrityState: IntegrityState,
        executionResult: String,
        errorCode: String = "",
        detail: String = "",
        previousSha256: String = "",
        newSha256: String = "",
        timestamp: Long = System.currentTimeMillis()
    ): Long {
        val entry = LocalFileAuditEntity(
            requestId = requestId,
            authorityId = authorityId.ifBlank { "UNAUTHENTICATED" },
            resourceIdentifier = resourceIdentifier,
            operation = operation.name,
            scope = scope,
            timestamp = timestamp,
            authorizationState = authorizationState.name,
            androidGrantState = androidGrantState.name,
            integrityState = integrityState.name,
            executionResult = executionResult,
            errorCode = errorCode.ifBlank { "NONE" },
            previousSha256 = previousSha256,
            newSha256 = newSha256,
            providerResponse = detail
        )
        return permissionRepository.appendImmutableAudit(entry)
    }
}
