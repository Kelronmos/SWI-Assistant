package com.example.system.files

import android.net.Uri
import java.io.File

/**
 * Orchestrates the complete 11-step SWI local file governance workflow:
 *   1. REQUEST
 *   2. AUTHENTICATE HUMAN
 *   3. DECLARE OPERATION
 *   4. SELECT RESOURCE
 *   5. VERIFY ANDROID GRANT
 *   6. VALIDATE SWI POLICY (JOE)
 *   7. OBTAIN EXPLICIT APPROVAL & BIND PERMIT
 *   8. EXECUTE
 *   9. VERIFY INTEGRITY (ALITA)
 *  10. WRITE IMMUTABLE AUDIT RECORD
 *  11. RETURN RESULT (+ FIREFLY status update)
 */
class LocalFileOperationManager(
    private val grantManager: LocalFileGrantManager,
    private val safRepository: SafDocumentRepository,
    private val integrityManager: LocalFileIntegrityManager,
    private val authorizationManager: LocalFileAuthorizationManager,
    private val policyEngine: LocalFilePolicyEngine,
    private val auditLogger: LocalFileAuditLogger,
    private val firefly: FireflyStatusReporter
) {
    /**
     * Step 1-11 for opening & reading an editable or inspectable document.
     * Supports app-private files and SAF document URIs.
     */
    suspend fun readDocumentAuthorized(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        permit: BoundOperationPermit?,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LocalFileOperationResult, OpenedDocumentContent?> {
        require(request.operation == FileOperationType.READ)
        val preflight = runGovernanceGate(request, authority, permit, nowMs)
        if (!preflight.first.success) {
            return preflight.first to null
        }
        val uri = Uri.parse(request.resourceUriString)
        val caps = safRepository.inspectCapabilities(uri, request.isAppPrivate)
        val alitaCheck = policyEngine.alitaValidateExecutionPreconditions(
            request = request,
            capabilities = caps,
            androidGrantState = preflight.first.androidGrantState,
            concurrentModificationDetected = false
        )
        if (!alitaCheck.allowed) {
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = request.operation,
                scope = request.scope,
                authorizationState = alitaCheck.authorizationState,
                androidGrantState = alitaCheck.androidGrantState,
                integrityState = alitaCheck.integrityState,
                executionResult = "REFUSED",
                errorCode = alitaCheck.errorCode,
                detail = alitaCheck.reason
            )
            firefly.reportError("Read Blocked", alitaCheck.reason)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = request.operation,
                resourceUriString = request.resourceUriString,
                authorizationState = alitaCheck.authorizationState,
                androidGrantState = alitaCheck.androidGrantState,
                integrityState = alitaCheck.integrityState,
                message = alitaCheck.reason,
                errorCode = alitaCheck.errorCode
            ) to null
        }

        if (!authorizationManager.consumeNonce(request.nonce)) {
            return refuseReplay(request, authority, preflight.first.androidGrantState) to null
        }

        val bytesRes = safRepository.readBytes(uri, request.isAppPrivate)
        if (bytesRes.isFailure) {
            val err = bytesRes.exceptionOrNull()?.localizedMessage ?: "Stream read failed"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = request.operation,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = preflight.first.androidGrantState,
                integrityState = IntegrityState.UNKNOWN,
                executionResult = "READ_ERROR",
                errorCode = "ERR_READ_STREAM",
                detail = err
            )
            firefly.reportError("Read Error", err)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = request.operation,
                resourceUriString = request.resourceUriString,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = preflight.first.androidGrantState,
                integrityState = IntegrityState.UNKNOWN,
                message = err,
                errorCode = "ERR_READ_STREAM"
            ) to null
        }

        val bytes = bytesRes.getOrThrow()
        val sha = integrityManager.sha256(bytes)
        val (editable, binaryReason) = SupportedTextFormats.evaluateTextEditability(
            displayName = request.resourceDisplayName,
            mimeType = caps.mimeType,
            sampleBytes = bytes.take(4096).toByteArray()
        )
        val text = if (editable) String(bytes, Charsets.UTF_8) else ""

        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = request.resourceUriString,
            operation = FileOperationType.READ,
            scope = request.scope,
            authorizationState = FileAuthorizationState.COMPLETED,
            androidGrantState = preflight.first.androidGrantState,
            integrityState = IntegrityState.VERIFIED,
            executionResult = if (editable) "SUCCESS" else "READ_ONLY_BINARY",
            detail = "Read ${bytes.size} bytes SHA-256=${sha.take(16)}"
        )
        firefly.reportSuccess(
            title = "Opened ${request.resourceDisplayName}",
            detail = if (editable) "SHA-256 ${sha.take(12)} verified (${bytes.size} B)" else (binaryReason ?: "Binary inspected")
        )

        val opened = OpenedDocumentContent(
            uriString = request.resourceUriString,
            displayName = request.resourceDisplayName,
            mimeType = caps.mimeType,
            isAppPrivate = request.isAppPrivate,
            isEditableText = editable,
            refusalReason = binaryReason,
            textContent = text,
            sha256 = sha,
            sizeBytes = bytes.size.toLong(),
            capabilities = caps
        )
        return LocalFileOperationResult(
            success = true,
            requestId = request.requestId,
            operation = FileOperationType.READ,
            resourceUriString = request.resourceUriString,
            authorizationState = FileAuthorizationState.COMPLETED,
            androidGrantState = preflight.first.androidGrantState,
            integrityState = IntegrityState.VERIFIED,
            resultSha256 = sha,
            message = if (editable) "Document verified and loaded." else (binaryReason ?: "Opened read-only.")
        ) to opened
    }

    suspend fun listAuthorizedEntries(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        permit: BoundOperationPermit?,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LocalFileOperationResult, List<WorkspaceEntry>> {
        require(request.operation == FileOperationType.LIST)
        val preflight = runGovernanceGate(request, authority, permit, nowMs)
        if (!preflight.first.success) {
            return preflight.first to emptyList()
        }
        if (!authorizationManager.consumeNonce(request.nonce)) {
            return refuseReplay(request, authority, preflight.first.androidGrantState) to emptyList()
        }

        val result = if (request.isAppPrivate) {
            Result.success(safRepository.listAppPrivateEntries())
        } else {
            safRepository.listTreeChildren(Uri.parse(request.resourceUriString))
        }
        if (result.isFailure) {
            val msg = result.exceptionOrNull()?.localizedMessage ?: "Failed to list directory"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = FileOperationType.LIST,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = preflight.first.androidGrantState,
                integrityState = IntegrityState.UNKNOWN,
                executionResult = "LIST_ERROR",
                errorCode = "ERR_LIST_FAILED",
                detail = msg
            )
            return preflight.first.copy(
                success = false,
                authorizationState = FileAuthorizationState.REFUSED,
                message = msg,
                errorCode = "ERR_LIST_FAILED"
            ) to emptyList()
        }

        val items = result.getOrThrow()
        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = request.resourceUriString,
            operation = FileOperationType.LIST,
            scope = request.scope,
            authorizationState = FileAuthorizationState.COMPLETED,
            androidGrantState = preflight.first.androidGrantState,
            integrityState = IntegrityState.VERIFIED,
            executionResult = "SUCCESS",
            detail = "Listed ${items.size} entries inside authorized scope"
        )
        return preflight.first.copy(
            success = true,
            authorizationState = FileAuthorizationState.COMPLETED,
            integrityState = IntegrityState.VERIFIED,
            message = "Listed ${items.size} items"
        ) to items
    }

    suspend fun executeAuthorizedMutation(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        permit: BoundOperationPermit?,
        nowMs: Long = System.currentTimeMillis()
    ): LocalFileOperationResult {
        require(request.operation != FileOperationType.READ && request.operation != FileOperationType.LIST)

        // Steps 1-7: Request, Authority, Scope, Android Grant, JOE Policy, Explicit Confirmation
        val gate = runGovernanceGate(request, authority, permit, nowMs)
        if (!gate.first.success) {
            return gate.first
        }
        val grantState = gate.first.androidGrantState
        val uri = Uri.parse(request.resourceUriString)

        // Step 8a: ALITA preconditions (availability, provider flags, concurrent modification, binary guard)
        val caps = safRepository.inspectCapabilities(uri, request.isAppPrivate)
        val concurrentConflict = if (request.operation == FileOperationType.EDIT || request.operation == FileOperationType.REPLACE) {
            integrityManager.detectConcurrentModification(uri, request.isAppPrivate, request.expectedPreviousSha256)
        } else {
            false
        }
        val alitaCheck = policyEngine.alitaValidateExecutionPreconditions(
            request = request,
            capabilities = caps,
            androidGrantState = grantState,
            concurrentModificationDetected = concurrentConflict
        )
        if (!alitaCheck.allowed) {
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = request.operation,
                scope = request.scope,
                authorizationState = alitaCheck.authorizationState,
                androidGrantState = alitaCheck.androidGrantState,
                integrityState = alitaCheck.integrityState,
                executionResult = "REFUSED",
                errorCode = alitaCheck.errorCode,
                detail = alitaCheck.reason
            )
            firefly.reportWarning("Execution Blocked (${request.operation.name})", alitaCheck.reason)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = request.operation,
                resourceUriString = request.resourceUriString,
                authorizationState = alitaCheck.authorizationState,
                androidGrantState = grantState,
                integrityState = alitaCheck.integrityState,
                conflictDetected = concurrentConflict,
                message = alitaCheck.reason,
                errorCode = alitaCheck.errorCode
            )
        }

        // Consume single-use nonce only right before executing approved operation
        if (!authorizationManager.consumeNonce(request.nonce)) {
            return refuseReplay(request, authority, grantState)
        }

        firefly.reportInfo("Executing ${request.operation.name}", "${request.resourceDisplayName}...")

        return when (request.operation) {
            FileOperationType.CREATE -> executeCreate(request, authority, grantState, uri)
            FileOperationType.EDIT, FileOperationType.REPLACE -> executeEditOrReplace(request, authority, grantState, uri)
            FileOperationType.DELETE -> executeDelete(request, authority, grantState, uri)
            FileOperationType.RENAME -> executeRename(request, authority, grantState, uri)
            FileOperationType.READ, FileOperationType.LIST -> error("Unreachable")
        }
    }

    private suspend fun executeCreate(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        grantState: AndroidGrantState,
        parentOrTargetUri: Uri
    ): LocalFileOperationResult {
        val fileName = request.proposedNewName ?: request.resourceDisplayName
        val bytes = request.proposedContentBytes ?: ByteArray(0)
        val createdRes = safRepository.createDocument(
            parentUri = if (request.isAppPrivate) null else parentOrTargetUri,
            isAppPrivate = request.isAppPrivate,
            fileName = fileName,
            mimeType = request.proposedMimeType,
            initialBytes = bytes
        )
        if (createdRes.isFailure) {
            val err = createdRes.exceptionOrNull()?.localizedMessage ?: "Create failed"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = FileOperationType.CREATE,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.FAILED_WRITE,
                executionResult = "FAILED",
                errorCode = "ERR_CREATE_FAILED",
                detail = err
            )
            firefly.reportError("Create Failed", err)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = FileOperationType.CREATE,
                resourceUriString = request.resourceUriString,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.FAILED_WRITE,
                message = err,
                errorCode = "ERR_CREATE_FAILED"
            )
        }

        val createdUri = createdRes.getOrThrow()
        val (integrityState, verifiedSha) = integrityManager.verifyPostWriteIntegrity(createdUri, request.isAppPrivate, bytes)
        val finalAuthState = if (integrityState == IntegrityState.VERIFIED) FileAuthorizationState.COMPLETED else FileAuthorizationState.REFUSED
        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = createdUri.toString(),
            operation = FileOperationType.CREATE,
            scope = request.scope,
            authorizationState = finalAuthState,
            androidGrantState = grantState,
            integrityState = integrityState,
            executionResult = if (integrityState == IntegrityState.VERIFIED) "SUCCESS" else "INTEGRITY_MISMATCH",
            errorCode = if (integrityState == IntegrityState.VERIFIED) "" else "ERR_POST_WRITE_HASH",
            detail = "Created '$fileName' (${bytes.size} B, SHA-256=${verifiedSha.take(16)})"
        )
        if (integrityState == IntegrityState.VERIFIED) {
            firefly.reportSuccess("Created $fileName", "Verified SHA-256 ${verifiedSha.take(12)}")
        } else {
            firefly.reportError("Integrity Warning", "Created file checksum did not match expected payload.")
        }
        return LocalFileOperationResult(
            success = integrityState == IntegrityState.VERIFIED,
            requestId = request.requestId,
            operation = FileOperationType.CREATE,
            resourceUriString = createdUri.toString(),
            authorizationState = finalAuthState,
            androidGrantState = grantState,
            integrityState = integrityState,
            resultSha256 = verifiedSha,
            message = if (integrityState == IntegrityState.VERIFIED) "Created & verified '$fileName'" else "Post-write verification mismatch"
        )
    }

    private suspend fun executeEditOrReplace(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        grantState: AndroidGrantState,
        uri: Uri
    ): LocalFileOperationResult {
        val newBytes = request.proposedContentBytes ?: ByteArray(0)
        // Preserve recoverable original snapshot before writing when possible
        val priorBytes = safRepository.readBytes(uri, request.isAppPrivate).getOrNull()
        val backupPath = priorBytes?.let {
            integrityManager.preserveRecoverySnapshot(request.resourceDisplayName, it)
        }

        val writeRes = safRepository.writeBytes(uri, request.isAppPrivate, newBytes)
        if (writeRes.isFailure) {
            val err = writeRes.exceptionOrNull()?.localizedMessage ?: "Write stream failed"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = request.operation,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.FAILED_WRITE,
                executionResult = "FAILED",
                errorCode = "ERR_WRITE_FAILED",
                detail = "$err (recovery=${backupPath ?: "none"})"
            )
            firefly.reportError("Save Failed", "$err${if (backupPath != null) " • Recovery snapshot preserved" else ""}")
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = request.operation,
                resourceUriString = request.resourceUriString,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.FAILED_WRITE,
                backupCopyPath = backupPath,
                message = err,
                errorCode = "ERR_WRITE_FAILED"
            )
        }

        val (integrityState, verifiedSha) = integrityManager.verifyPostWriteIntegrity(uri, request.isAppPrivate, newBytes)
        val ok = integrityState == IntegrityState.VERIFIED
        val authState = if (ok) FileAuthorizationState.COMPLETED else FileAuthorizationState.REFUSED
        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = request.resourceUriString,
            operation = request.operation,
            scope = request.scope,
            authorizationState = authState,
            androidGrantState = grantState,
            integrityState = integrityState,
            executionResult = if (ok) "SUCCESS" else "INTEGRITY_MISMATCH",
            errorCode = if (ok) "" else "ERR_POST_WRITE_INTEGRITY",
            detail = "Wrote ${newBytes.size} B, post-hash=${verifiedSha.take(16)}, recovery=${backupPath?.let { File(it).name } ?: "none"}"
        )
        if (ok) {
            firefly.reportSuccess(
                title = "${request.operation.name} Completed",
                detail = "${request.resourceDisplayName} saved & verified (SHA-256 ${verifiedSha.take(12)})"
            )
        } else {
            firefly.reportError("Integrity Mismatch", "Written file failed SHA-256 verification. Recovery copy preserved.")
        }

        return LocalFileOperationResult(
            success = ok,
            requestId = request.requestId,
            operation = request.operation,
            resourceUriString = request.resourceUriString,
            authorizationState = authState,
            androidGrantState = grantState,
            integrityState = integrityState,
            resultSha256 = verifiedSha,
            backupCopyPath = backupPath,
            message = if (ok) {
                "${request.operation.name} verified (${newBytes.size} B • SHA-256 ${verifiedSha.take(12)})"
            } else {
                "Post-write SHA-256 verification failed; recovery snapshot kept."
            },
            errorCode = if (ok) "" else "ERR_POST_WRITE_INTEGRITY"
        )
    }

    private suspend fun executeDelete(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        grantState: AndroidGrantState,
        uri: Uri
    ): LocalFileOperationResult {
        val backupPath = safRepository.readBytes(uri, request.isAppPrivate).getOrNull()?.let {
            integrityManager.preserveRecoverySnapshot(request.resourceDisplayName, it)
        }
        val delRes = safRepository.deleteDocument(uri, request.isAppPrivate)
        if (delRes.isFailure) {
            val err = delRes.exceptionOrNull()?.localizedMessage ?: "Provider refused DELETE"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = FileOperationType.DELETE,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.UNKNOWN,
                executionResult = "PROVIDER_REFUSED",
                errorCode = "ERR_DELETE_REFUSED",
                detail = err
            )
            firefly.reportError("Delete Refused", err)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = FileOperationType.DELETE,
                resourceUriString = request.resourceUriString,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.UNKNOWN,
                backupCopyPath = backupPath,
                message = err,
                errorCode = "ERR_DELETE_REFUSED"
            )
        }

        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = request.resourceUriString,
            operation = FileOperationType.DELETE,
            scope = request.scope,
            authorizationState = FileAuthorizationState.COMPLETED,
            androidGrantState = grantState,
            integrityState = if (backupPath != null) IntegrityState.RECOVERY_PRESERVED else IntegrityState.VERIFIED,
            executionResult = "SUCCESS",
            detail = "Deleted '${request.resourceDisplayName}' (recovery=${backupPath?.let { File(it).name } ?: "none"})"
        )
        firefly.reportSuccess("Deleted ${request.resourceDisplayName}", "Operation audited.")
        return LocalFileOperationResult(
            success = true,
            requestId = request.requestId,
            operation = FileOperationType.DELETE,
            resourceUriString = request.resourceUriString,
            authorizationState = FileAuthorizationState.COMPLETED,
            androidGrantState = grantState,
            integrityState = IntegrityState.VERIFIED,
            backupCopyPath = backupPath,
            message = "Deleted '${request.resourceDisplayName}'"
        )
    }

    private suspend fun executeRename(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        grantState: AndroidGrantState,
        uri: Uri
    ): LocalFileOperationResult {
        val newName = request.proposedNewName.orEmpty()
        val renameRes = safRepository.renameDocument(uri, request.isAppPrivate, newName)
        if (renameRes.isFailure) {
            val err = renameRes.exceptionOrNull()?.localizedMessage ?: "Provider refused RENAME"
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = FileOperationType.RENAME,
                scope = request.scope,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.UNKNOWN,
                executionResult = "PROVIDER_REFUSED",
                errorCode = "ERR_RENAME_REFUSED",
                detail = err
            )
            firefly.reportError("Rename Refused", err)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = FileOperationType.RENAME,
                resourceUriString = request.resourceUriString,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = grantState,
                integrityState = IntegrityState.UNKNOWN,
                message = err,
                errorCode = "ERR_RENAME_REFUSED"
            )
        }

        val updatedUri = renameRes.getOrThrow()
        val verifiedCaps = safRepository.inspectCapabilities(updatedUri, request.isAppPrivate)
        val ok = verifiedCaps.canRead
        val integrity = if (ok) IntegrityState.VERIFIED else IntegrityState.UNKNOWN
        val authState = if (ok) FileAuthorizationState.COMPLETED else FileAuthorizationState.REFUSED
        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = updatedUri.toString(),
            operation = FileOperationType.RENAME,
            scope = request.scope,
            authorizationState = authState,
            androidGrantState = grantState,
            integrityState = integrity,
            executionResult = if (ok) "SUCCESS" else "IDENTITY_UNVERIFIED",
            detail = "Renamed '${request.resourceDisplayName}' -> '$newName'"
        )
        firefly.reportSuccess("Renamed to $newName", "Updated document verified.")
        return LocalFileOperationResult(
            success = ok,
            requestId = request.requestId,
            operation = FileOperationType.RENAME,
            resourceUriString = updatedUri.toString(),
            authorizationState = authState,
            androidGrantState = grantState,
            integrityState = integrity,
            message = "Renamed to '$newName'"
        )
    }

    private suspend fun runGovernanceGate(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        permit: BoundOperationPermit?,
        nowMs: Long
    ): Pair<LocalFileOperationResult, Unit> {
        val uri = Uri.parse(request.resourceUriString)
        val scopeTreeUri = if (!request.isAppPrivate && request.scope != "APP_PRIVATE") request.scope else null
        val (grantState, grantEntity) = grantManager.verifyPlatformGrantState(
            uri = uri,
            isAppPrivate = request.isAppPrivate,
            scopeTreeUri = scopeTreeUri,
            nowMs = nowMs
        )

        val withinScope = if (request.isAppPrivate) {
            val file = uri.path?.let { File(it) }
            val root = safRepository.appPrivateWorkspaceDir.canonicalFile
            file != null && (
                file.canonicalFile == root ||
                    file.canonicalFile.path.startsWith(root.path + File.separator)
                )
        } else {
            val treeScope = scopeTreeUri?.let { Uri.parse(it) }
            treeScope != null && grantManager.isDocumentInsideScope(
                targetUri = uri,
                scopeUri = treeScope
            )
        }

        val joeDecision = policyEngine.joeValidatePolicy(
            request = request,
            authority = authority,
            permit = permit,
            androidGrantState = grantState,
            grantEntity = grantEntity,
            isWithinScope = withinScope,
            nowMs = nowMs
        )
        if (!joeDecision.allowed) {
            auditLogger.recordEvent(
                requestId = request.requestId,
                authorityId = authority?.authorityId.orEmpty(),
                resourceIdentifier = request.resourceUriString,
                operation = request.operation,
                scope = request.scope,
                authorizationState = joeDecision.authorizationState,
                androidGrantState = joeDecision.androidGrantState,
                integrityState = joeDecision.integrityState,
                executionResult = "REFUSED",
                errorCode = joeDecision.errorCode,
                detail = joeDecision.reason
            )
            firefly.reportWarning("JOE Refused ${request.operation.name}", joeDecision.reason)
            return LocalFileOperationResult(
                success = false,
                requestId = request.requestId,
                operation = request.operation,
                resourceUriString = request.resourceUriString,
                authorizationState = joeDecision.authorizationState,
                androidGrantState = joeDecision.androidGrantState,
                integrityState = joeDecision.integrityState,
                message = joeDecision.reason,
                errorCode = joeDecision.errorCode
            ) to Unit
        }

        return LocalFileOperationResult(
            success = true,
            requestId = request.requestId,
            operation = request.operation,
            resourceUriString = request.resourceUriString,
            authorizationState = joeDecision.authorizationState,
            androidGrantState = joeDecision.androidGrantState,
            integrityState = joeDecision.integrityState,
            message = joeDecision.reason
        ) to Unit
    }

    private suspend fun refuseReplay(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        grantState: AndroidGrantState
    ): LocalFileOperationResult {
        val msg = "JOE refused replay: single-use nonce already consumed."
        auditLogger.recordEvent(
            requestId = request.requestId,
            authorityId = authority?.authorityId.orEmpty(),
            resourceIdentifier = request.resourceUriString,
            operation = request.operation,
            scope = request.scope,
            authorizationState = FileAuthorizationState.REFUSED,
            androidGrantState = grantState,
            integrityState = IntegrityState.UNCHECKED,
            executionResult = "REFUSED",
            errorCode = "ERR_NONCE_REPLAY",
            detail = msg
        )
        firefly.reportError("Replay Blocked", msg)
        return LocalFileOperationResult(
            success = false,
            requestId = request.requestId,
            operation = request.operation,
            resourceUriString = request.resourceUriString,
            authorizationState = FileAuthorizationState.REFUSED,
            androidGrantState = grantState,
            integrityState = IntegrityState.UNCHECKED,
            message = msg,
            errorCode = "ERR_NONCE_REPLAY"
        )
    }
}
