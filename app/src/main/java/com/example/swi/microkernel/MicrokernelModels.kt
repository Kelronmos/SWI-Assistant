package com.example.swi.microkernel

enum class BoundaryStatus { ACCEPT, HOLD, REJECT }

data class EvidenceReference(
    val evidenceId: String,
    val issuer: String,
    val digestSha256: String,
    val observedAtMs: Long
)

data class BoundaryRequest(
    val requestId: String,
    val operation: String,
    val nonce: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val evidence: List<EvidenceReference>
)

data class BoundaryResult(
    val status: BoundaryStatus,
    val code: String,
    val detail: String
)

data class BoundaryEvent(
    val sequence: Long,
    val requestId: String,
    val eventType: String,
    val timestampMs: Long,
    val previousHash: String,
    val eventHash: String
)
