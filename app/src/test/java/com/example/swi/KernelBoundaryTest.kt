package com.example.swi

import com.example.swi.kernel.*
import com.example.swi.microkernel.*
import org.junit.Assert.*
import org.junit.Test

class KernelBoundaryTest {
    private val now = 1_800_000_000_000L
    private fun ref(id: String) = EvidenceReference(
        evidenceId = id,
        issuer = "TEST_FIXTURE",
        digestSha256 = "a".repeat(64),
        observedAtMs = now - 100
    )

    private fun request(
        state: EvidenceState = EvidenceState.PASS,
        nonce: String = "nonce-1"
    ) = KernelRequest(
        requestId = "req-1",
        operation = "TEST_OPERATION",
        nonce = nonce,
        issuedAtMs = now - 500,
        expiresAtMs = now + 5_000,
        gates = EvidenceKind.entries.map {
            GateEvidence(it, state, ref(it.name))
        }
    )

    @Test fun allGatesPassRecordsAdmissionWithoutExecution() {
        val kernel = SwiKernel(SwiMicrokernel { now }) { now }
        val result = kernel.evaluate(request())
        assertEquals(
            KernelDecisionStatus.ADMISSION_RECORDED_NO_EXECUTION,
            result.status
        )
    }

    @Test fun unknownEvidenceHolds() {
        val kernel = SwiKernel(SwiMicrokernel { now }) { now }
        assertEquals(
            KernelDecisionStatus.HOLD,
            kernel.evaluate(request(EvidenceState.UNKNOWN)).status
        )
    }

    @Test fun failedEvidenceRefuses() {
        val kernel = SwiKernel(SwiMicrokernel { now }) { now }
        assertEquals(
            KernelDecisionStatus.REFUSED,
            kernel.evaluate(request(EvidenceState.FAIL)).status
        )
    }

    @Test fun replayedNonceIsRejected() {
        val boundary = SwiMicrokernel { now }
        val req = BoundaryRequest(
            "r", "READ", "same-nonce", now - 1, now + 1000,
            listOf(ref("e1"))
        )
        assertEquals(BoundaryStatus.ACCEPT, boundary.inspect(req).status)
        assertEquals(BoundaryStatus.REJECT, boundary.inspect(req).status)
    }

    @Test fun boundaryAcceptanceDoesNotMeanAuthorization() {
        val result = SwiMicrokernel { now }.inspect(
            BoundaryRequest(
                "r", "READ", "n", now - 1, now + 1000,
                listOf(ref("e1"))
            )
        )
        assertEquals("BOUNDARY_ACCEPTED", result.code)
        assertTrue(result.detail.contains("no authority"))
    }
}
