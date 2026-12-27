# SWI Kernel and Microkernel — v0.1.0

Status: EXPERIMENTAL FOUNDATION — REVIEW REQUIRED

## Purpose

This package establishes an application-level governance kernel and a
minimal microkernel boundary for SWI-Assistant.

It does not replace the Android/Linux operating-system kernel.

## Separation

- Microkernel: structural envelope checks, time bounds, evidence-reference
  shape checks, single-use nonce protection, and an in-memory event hash chain.
- Kernel: required-gate evaluation, fail-closed admission, and decision records.
- JOE: human verification and policy admission.
- ALITA: execution preconditions and integrity verification.
- Firefly: alerts only.
- CEK: evidence reconciliation only.
- Commonsense: lessons and context only.

## Admission semantics

- FAIL -> REFUSED
- UNKNOWN -> HOLD
- Missing required gate -> HOLD
- Malformed request -> REFUSED
- All supplied gates PASS with references -> ADMISSION_RECORDED_NO_EXECUTION

Admission is not authorization to execute.

## Important limitations

The v0.1.0 microkernel validates the shape of evidence references. It does
not independently verify their issuers, signatures, provenance, or underlying
evidence. The in-memory nonce store and event chain do not survive process
death and are not tamper-proof storage.

The current implementation is not connected to Android file operations,
device controls, network calls, or background execution.

No auto-resumption is implemented.

## Verification

Run:

    ./gradlew testDebugUnitTest

Inspect the actual test output. A source file or passing unit test alone does
not establish production safety or authorization.

## Authority status

PROVEN=NOT_ESTABLISHED
SEALED=NO
PRODUCTION_AUTHORIZED=NO
LIVE_SIM_OPERATION=NOT_AUTHORIZED
