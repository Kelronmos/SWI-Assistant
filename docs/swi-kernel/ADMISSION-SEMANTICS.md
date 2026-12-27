# SWI Admission Semantics

Version: 0.1.0

## Decision outcomes

| Condition | Required outcome |
|---|---|
| Malformed request | REFUSED |
| Duplicate required gate | REFUSED |
| Any supplied required gate is FAIL | REFUSED |
| Missing required gate | HOLD |
| Any required gate is UNKNOWN | HOLD |
| Missing evidence reference | HOLD |
| Structurally malformed evidence reference | REFUSED |
| Boundary returns REJECT | REFUSED |
| Boundary returns HOLD | HOLD |
| All required gates PASS and structural boundary accepts | ADMISSION_RECORDED_NO_EXECUTION |

## Required gates

- HUMAN_AUTHORITY
- EXPLICIT_HUMAN_APPROVAL
- JOE_POLICY_ADMISSION
- PLATFORM_PERMISSION
- ALITA_INTEGRITY

## Admission meaning

ADMISSION_RECORDED_NO_EXECUTION means only that the supplied gates passed
the implemented admission checks and the microkernel accepted the request
structure.

It does not mean:
- The evidence issuer has been authenticated.
- Evidence signatures or provenance have been verified.
- A human has been independently authenticated.
- An operating-system permission has been granted.
- An operation has been authorized for execution.
- An operation has been executed.

## Evaluation precedence

The intended deterministic evaluation order is:

1. Validate request structure.
2. Reject duplicate gates.
3. Reject supplied FAIL evidence.
4. Hold incomplete required gates.
5. Hold UNKNOWN evidence.
6. Hold missing references.
7. Reject malformed references.
8. Inspect the microkernel boundary.
9. Record admission without execution only after boundary acceptance.

Implementation must be tested against this policy. Documentation does not
prove that every rule is already implemented.
