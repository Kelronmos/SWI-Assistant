package com.example.swi.microkernel

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Minimal application-level trusted boundary.
 *
 * It validates request structure, time bounds, evidence-reference shape,
 * and single-use nonces. It does not authenticate humans, verify external
 * evidence, grant permissions, approve policy, or execute operations.
 */
class SwiMicrokernel(
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val consumedNonces = ConcurrentHashMap.newKeySet<String>()
    private val sequence = AtomicLong(0)
    private val events = mutableListOf<BoundaryEvent>()
    private val eventLock = Any()

    fun inspect(request: BoundaryRequest): BoundaryResult {
        val now = clock()

        if (request.requestId.isBlank() ||
            request.operation.isBlank() ||
            request.nonce.isBlank()
        ) {
            return reject("ERR_INVALID_ENVELOPE", "Required request fields are missing.")
        }

        if (request.issuedAtMs <= 0L || request.expiresAtMs <= request.issuedAtMs) {
            return reject("ERR_INVALID_TIME_RANGE", "Request time range is invalid.")
        }

        if (request.issuedAtMs > now) {
            return hold("HOLD_FUTURE_REQUEST", "Request issue time is in the future.")
        }

        if (now >= request.expiresAtMs) {
            return reject("ERR_REQUEST_EXPIRED", "Request has expired.")
        }

        if (request.evidence.isEmpty()) {
            return hold("HOLD_NO_EVIDENCE", "No evidence references supplied.")
        }

        val malformedEvidence = request.evidence.any {
            it.evidenceId.isBlank() ||
            it.issuer.isBlank() ||
            !it.digestSha256.matches(Regex("^[a-fA-F0-9]{64}$")) ||
            it.observedAtMs <= 0L
        }

        if (malformedEvidence) {
            return reject("ERR_MALFORMED_EVIDENCE_REFERENCE",
                "An evidence reference is structurally invalid.")
        }

        if (request.evidence.any { it.observedAtMs > now }) {
            return hold("HOLD_FUTURE_EVIDENCE",
                "Evidence timestamp is in the future.")
        }

        // A nonce is consumed only after structural and time validation.
        if (!consumedNonces.add(request.nonce)) {
            return reject("ERR_NONCE_REPLAY", "Nonce has already been consumed.")
        }

        appendEvent(request.requestId, "BOUNDARY_INSPECTED")
        return BoundaryResult(
            BoundaryStatus.ACCEPT,
            "BOUNDARY_ACCEPTED",
            "Envelope passed structural checks only; no authority was granted."
        )
    }

    fun eventSnapshot(): List<BoundaryEvent> =
        synchronized(eventLock) { events.toList() }

    private fun appendEvent(requestId: String, type: String) {
        synchronized(eventLock) {
            val previous = events.lastOrNull()?.eventHash ?: "GENESIS"
            val next = sequence.incrementAndGet()
            val timestamp = clock()
            val digest = sha256("$next|$requestId|$type|$timestamp|$previous")
            events += BoundaryEvent(next, requestId, type, timestamp, previous, digest)
        }
    }

    private fun reject(code: String, detail: String) =
        BoundaryResult(BoundaryStatus.REJECT, code, detail)

    private fun hold(code: String, detail: String) =
        BoundaryResult(BoundaryStatus.HOLD, code, detail)

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
