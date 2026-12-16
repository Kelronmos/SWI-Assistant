package com.example.system.files

import com.example.data.local.LocalFileGrantEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * FIREFLY Status Reporter — UI and user-facing status presenter ONLY.
 * Strictly CANNOT authorize, approve, or execute any file operation.
 */
class FireflyStatusReporter {
    private val _events = MutableStateFlow<List<FireflyStatusEvent>>(emptyList())
    val events: StateFlow<List<FireflyStatusEvent>> = _events.asStateFlow()

    private val _latestBanner = MutableStateFlow<FireflyStatusEvent?>(null)
    val latestBanner: StateFlow<FireflyStatusEvent?> = _latestBanner.asStateFlow()

    fun reportInfo(title: String, detail: String) = emit("INFO", title, detail)
    fun reportSuccess(title: String, detail: String) = emit("SUCCESS", title, detail)
    fun reportWarning(title: String, detail: String) = emit("WARNING", title, detail)
    fun reportError(title: String, detail: String) = emit("ERROR", title, detail)

    private fun emit(severity: String, title: String, detail: String) {
        val event = FireflyStatusEvent(severity = severity, title = title, detail = detail)
        _latestBanner.value = event
        _events.update { current -> (listOf(event) + current).take(50) }
    }
}

/**
 * Combines JOE (Human Authority, Scope, Purpose, Expiry, Revocation, Policy) and
 * ALITA (Execution Conditions, Provider Capabilities, Document Availability, Integrity)
 * while enforcing all SWI safety invariants:
 *   DATA != EVIDENCE
 *   MATCH != PERMIT
 *   PERMIT != EXECUTE
 *   AVAILABLE != IDENTIFIED
 *   IDENTIFIED != VERIFIED
 *   VERIFIED != AUTHORIZED
 *   AUTHORIZED != COMPLETED
 *   UNKNOWN != FALSE
 */
class LocalFilePolicyEngine(
    private val authorizationManager: LocalFileAuthorizationManager
) {
    /**
     * JOE: Validates HumanAuthority, request binding, nonce uniqueness, scope, purpose,
     * expiry, revocation, and platform grant alignment.
     * Note: A missing, unverified, or unknown field NEVER collapses into PASS.
     */
    fun joeValidatePolicy(
        request: FileOperationRequest,
        authority: HumanAuthorityRecord?,
        permit: BoundOperationPermit?,
        androidGrantState: AndroidGrantState,
        grantEntity: LocalFileGrantEntity?,
        isWithinScope: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): GovernanceDecision {
        // 1. Human Authority presence & biometric success (HARDWARE_UNAVAILABLE/CANCELLED/LOCKOUT/ERROR -> REFUSED)
        if (authority == null) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Missing HumanAuthority authentication.",
                errorCode = "ERR_NO_HUMAN_AUTHORITY"
            )
        }
        val authPassed = authority.status == BiometricAuthStatus.SUCCESS ||
            authority.status == BiometricAuthStatus.FALLBACK_USED
        if (!authPassed || authority.authorityId.isBlank()) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Biometric verification failed (${authority.status.name}).",
                errorCode = "ERR_BIOMETRIC_${authority.status.name}"
            )
        }

        // 2. Purpose & explicit human confirmation (PERMIT != EXECUTE; MATCH != PERMIT)
        if (request.purpose.isBlank()) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Operation purpose is undeclared.",
                errorCode = "ERR_PURPOSE_MISSING"
            )
        }
        if (!request.explicitHumanConfirmed) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Explicit human operation confirmation required (MATCH != PERMIT).",
                errorCode = "ERR_EXPLICIT_CONFIRM_REQUIRED"
            )
        }

        // 3. Permit binding & single-use nonce validation
        if (permit == null ||
            permit.requestId != request.requestId ||
            permit.authorityId != authority.authorityId ||
            permit.operation != request.operation ||
            permit.resourceUriString != request.resourceUriString ||
            permit.scope != request.scope ||
            permit.nonce != request.nonce
        ) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Permit mismatch — authentication for one operation cannot authorize another.",
                errorCode = "ERR_PERMIT_BINDING_MISMATCH"
            )
        }

        if (authorizationManager.isNonceConsumed(request.nonce)) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Authorization nonce already consumed.",
                errorCode = "ERR_NONCE_REPLAY"
            )
        }

        // 4. Request & Grant expiry checks
        if (nowMs >= request.expiryMs || nowMs >= permit.expiresAtMs) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.EXPIRED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Authorization request expired.",
                errorCode = "ERR_AUTHORIZATION_EXPIRED"
            )
        }
        if (grantEntity != null && grantEntity.revocationStatus == "REVOKED") {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REVOKED,
                androidGrantState = AndroidGrantState.REVOKED,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Persisted grant has been revoked.",
                errorCode = "ERR_GRANT_REVOKED"
            )
        }
        if (grantEntity != null && grantEntity.authorizationExpiryMs > 0L && nowMs >= grantEntity.authorizationExpiryMs) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.EXPIRED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Grant window expired.",
                errorCode = "ERR_GRANT_EXPIRED"
            )
        }

        // 5. Scope & Platform grant verification
        if (!isWithinScope) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Target resource is outside the approved folder/document scope.",
                errorCode = "ERR_OUTSIDE_SCOPE"
            )
        }

        when (androidGrantState) {
            AndroidGrantState.MISSING -> return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: No persisted Android SAF permission found.",
                errorCode = "ERR_PLATFORM_GRANT_MISSING"
            )
            AndroidGrantState.REVOKED -> return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REVOKED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNCHECKED,
                reason = "JOE refused ${request.operation.name}: Android SAF permission was revoked.",
                errorCode = "ERR_PLATFORM_GRANT_REVOKED"
            )
            AndroidGrantState.UNKNOWN -> return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.UNKNOWN,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.UNKNOWN,
                reason = "JOE blocked ${request.operation.name}: Android grant state UNKNOWN (UNKNOWN != FALSE).",
                errorCode = "ERR_PLATFORM_GRANT_UNKNOWN"
            )
            AndroidGrantState.GRANTED_READ_ONLY -> {
                if (request.operation != FileOperationType.READ && request.operation != FileOperationType.LIST) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "JOE refused ${request.operation.name}: Only READ permission was granted by Android.",
                        errorCode = "ERR_READ_ONLY_GRANT"
                    )
                }
            }
            AndroidGrantState.GRANTED_RW,
            AndroidGrantState.GRANTED_APP_PRIVATE -> Unit
        }

        // 6. SWI Grant approved-operations matrix (persisted Android permission does NOT grant blanket SWI ops)
        if (grantEntity != null && !request.isAppPrivate) {
            val allowedOps = LocalFileGrantManager.decodeOperations(grantEntity.approvedOperationsCsv)
            if (allowedOps.isEmpty() || request.operation !in allowedOps) {
                return GovernanceDecision(
                    allowed = false,
                    authorizationState = FileAuthorizationState.REFUSED,
                    androidGrantState = androidGrantState,
                    integrityState = IntegrityState.UNCHECKED,
                    reason = "JOE refused ${request.operation.name}: Operation not included in SWI approved scope (${grantEntity.approvedOperationsCsv}).",
                    errorCode = "ERR_SWI_OP_NOT_APPROVED"
                )
            }
        }

        return GovernanceDecision(
            allowed = true,
            authorizationState = FileAuthorizationState.SWI_AUTHORIZED,
            androidGrantState = androidGrantState,
            integrityState = IntegrityState.UNCHECKED,
            reason = "JOE authorized ${request.operation.name} under verified authority ${authority.authorityId}"
        )
    }

    /**
     * ALITA: Validates execution preconditions (document availability, provider capabilities,
     * concurrent modification conflicts, binary format safety).
     */
    fun alitaValidateExecutionPreconditions(
        request: FileOperationRequest,
        capabilities: SafCapabilityFlags,
        androidGrantState: AndroidGrantState,
        concurrentModificationDetected: Boolean
    ): GovernanceDecision {
        if (concurrentModificationDetected) {
            return GovernanceDecision(
                allowed = false,
                authorizationState = FileAuthorizationState.REFUSED,
                androidGrantState = androidGrantState,
                integrityState = IntegrityState.MODIFIED_EXTERNALLY,
                reason = "ALITA detected external file modification since opening. Reload or resolve conflict before saving.",
                errorCode = "ERR_CONCURRENT_MODIFICATION"
            )
        }

        when (request.operation) {
            FileOperationType.READ -> {
                if (!capabilities.canRead) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNKNOWN,
                        reason = "ALITA blocked READ: Document is unavailable or unreadable.",
                        errorCode = "ERR_DOCUMENT_UNREADABLE"
                    )
                }
            }
            FileOperationType.EDIT -> {
                if (!capabilities.supportsWrite && !capabilities.canWrite) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked EDIT: Provider does not support write access.",
                        errorCode = "ERR_PROVIDER_WRITE_UNSUPPORTED"
                    )
                }
                val bytes = request.proposedContentBytes ?: ByteArray(0)
                val (editable, reason) = SupportedTextFormats.evaluateTextEditability(
                    request.resourceDisplayName,
                    capabilities.mimeType,
                    bytes.take(2048).toByteArray()
                )
                if (!editable) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = reason ?: "Unsupported format for text editing.",
                        errorCode = "ERR_UNSUPPORTED_BINARY_FORMAT"
                    )
                }
            }
            FileOperationType.REPLACE -> {
                if (!capabilities.supportsWrite && !capabilities.canWrite) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked REPLACE: Provider does not support writable replacement.",
                        errorCode = "ERR_PROVIDER_REPLACE_UNSUPPORTED"
                    )
                }
            }
            FileOperationType.DELETE -> {
                if (!capabilities.supportsDelete) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked DELETE: Provider refused FLAG_SUPPORTS_DELETE.",
                        errorCode = "ERR_PROVIDER_DELETE_UNSUPPORTED"
                    )
                }
            }
            FileOperationType.RENAME -> {
                if (!capabilities.supportsRename) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked RENAME: Provider refused FLAG_SUPPORTS_RENAME.",
                        errorCode = "ERR_PROVIDER_RENAME_UNSUPPORTED"
                    )
                }
                if (request.proposedNewName.isNullOrBlank()) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked RENAME: Target filename missing.",
                        errorCode = "ERR_RENAME_EMPTY"
                    )
                }
            }
            FileOperationType.CREATE -> {
                if (!request.isAppPrivate && !capabilities.supportsCreate && !capabilities.isDirectory) {
                    return GovernanceDecision(
                        allowed = false,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = androidGrantState,
                        integrityState = IntegrityState.UNCHECKED,
                        reason = "ALITA blocked CREATE: Selected folder does not report directory create support.",
                        errorCode = "ERR_PROVIDER_CREATE_UNSUPPORTED"
                    )
                }
            }
            FileOperationType.LIST -> Unit
        }

        return GovernanceDecision(
            allowed = true,
            authorizationState = FileAuthorizationState.VERIFIED,
            androidGrantState = androidGrantState,
            integrityState = IntegrityState.VERIFIED,
            reason = "ALITA verified execution preconditions for ${request.operation.name}"
        )
    }
}
