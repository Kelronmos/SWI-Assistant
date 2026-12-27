package com.example.swi.kernel

import com.example.swi.microkernel.BoundaryRequest
import com.example.swi.microkernel.BoundaryStatus
import com.example.swi.microkernel.SwiMicrokernel

/**
 * SWI application governance kernel.
 *
 * The kernel evaluates admission evidence and records a decision.
 * It deliberately has no executor, shell, device-control, or auto-resume API.
 */
class SwiKernel(
    private val microkernel: SwiMicrokernel,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun evaluate(request: KernelRequest): KernelDecision {
        val now = clock()

        if (request.gates.map { it.kind }.toSet().size != request.gates.size) {
            return decision(request, KernelDecisionStatus.REFUSED,
                "ERR_DUPLICATE_GATE", "Duplicate governance gate supplied.")
        }

        val required = EvidenceKind.entries.toSet()
        val supplied = request.gates.map { it.kind }.toSet()

        if (supplied != required) {
            return decision(request, KernelDecisionStatus.HOLD,
                "HOLD_INCOMPLETE_GATES",
                "Required governance evidence is incomplete.")
        }

        val failed = request.gates.filter { it.state == EvidenceState.FAIL }
        if (failed.isNotEmpty()) {
            return decision(request, KernelDecisionStatus.REFUSED,
                "ERR_GATE_FAILED",
                "One or more required governance gates failed.")
        }

        val unknown = request.gates.filter { it.state == EvidenceState.UNKNOWN }
        if (unknown.isNotEmpty()) {
            return decision(request, KernelDecisionStatus.HOLD,
                "HOLD_UNKNOWN_EVIDENCE",
                "Unknown evidence cannot be treated as false or as permission.")
        }

        val missingReferences = request.gates.any { it.reference == null }
        if (missingReferences) {
            return decision(request, KernelDecisionStatus.HOLD,
                "HOLD_MISSING_REFERENCE",
                "Passing gate lacks an evidence reference.")
        }

        val boundary = microkernel.inspect(
            BoundaryRequest(
                requestId = request.requestId,
                operation = request.operation,
                nonce = request.nonce,
                issuedAtMs = request.issuedAtMs,
                expiresAtMs = request.expiresAtMs,
                evidence = request.gates.mapNotNull { it.reference }
            )
        )

        if (boundary.status != BoundaryStatus.ACCEPT) {
            val status = if (boundary.status == BoundaryStatus.REJECT)
                KernelDecisionStatus.REFUSED else KernelDecisionStatus.HOLD
            return decision(request, status, boundary.code, boundary.detail)
        }

        // Admission is a recorded decision, not permission to execute.
        return decision(
            request,
            KernelDecisionStatus.ADMISSION_RECORDED_NO_EXECUTION,
            "ADMISSION_RECORDED_NO_EXECUTION",
            "Required gates passed structural admission. No action was executed."
        )
    }

    private fun decision(
        request: KernelRequest,
        status: KernelDecisionStatus,
        code: String,
        explanation: String
    ) = KernelDecision(
        requestId = request.requestId,
        status = status,
        reasonCode = code,
        explanation = explanation,
        decidedAtMs = clock()
    )
}
