# SWI Authority Status

Version: 0.1.0

PROVEN=NOT_ESTABLISHED
SEALED=NO
PRODUCTION_AUTHORIZED=NO
LIVE_SIM_OPERATION=NOT_AUTHORIZED

## Interpretation

The current v0.1.0 implementation is an experimental application-level
governance foundation.

The microkernel performs structural validation and in-memory event recording.
The kernel evaluates supplied gate states and returns admission, hold or
refusal decisions.

Evidence authenticity, durable replay protection, tamper-resistant audit
storage and production authorization have not been established.

No automatic resumption is implemented.

## Change control

Authority status must not be upgraded by:
- A source-code commit.
- A successful unit test.
- A successful build.
- A green CI workflow.
- A documentation update.
- A platform installation.

Any proposed authority change requires the separate explicit review and
seal process.
