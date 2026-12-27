package com.example.swi.kernel

import com.example.swi.microkernel.EvidenceReference

enum class EvidenceState { PASS, UNKNOWN, FAIL }

enum class EvidenceKind {
    HUMAN_AUTHORITY,
    EXPLICIT_HUMAN_APPROVAL,
    JOE_POLICY_ADMISSION,
    PLATFORM_PERMISSION,
    ALITA_INTEGRITY
}

data class GateEvidence(
    val kind: EvidenceKind,
    val state: EvidenceState,
    val reference: EvidenceReference? = null
)

data class KernelRequest(
    val requestId: String,
    val operation: String,
    val nonce: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val gates: List<GateEvidence>
)

enum class KernelDecisionStatus {
    ADMISSION_RECORDED_NO_EXECUTION,
    HOLD,
    REFUSED
}

data class KernelDecision(
    val requestId: String,
    val status: KernelDecisionStatus,
    val reasonCode: String,
    val explanation: String,
    val decidedAtMs: Long
)

enum class KernelLifecycle {
    CREATED,
    INSPECTED,
    ADMITTED,
    HELD,
    REFUSED,
    CLOSED
}
