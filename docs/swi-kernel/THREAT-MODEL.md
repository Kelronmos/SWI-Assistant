# SWI Threat Model and Known Limitations

Version: 0.1.0
Status: Initial assessment — not a security certification

## Assets to protect

- Human authority and approval records.
- Governance decisions.
- Evidence references and their provenance.
- Nonce and replay state.
- Audit and event records.
- Platform permission state.
- Operation scope and integrity data.

## Trust boundaries

- Application kernel to microkernel.
- Application to Android operating-system services.
- Application to Windows operating-system services.
- Application to local storage.
- Application to external evidence issuers.
- Human approval interface to governance evaluation.

## Known limitations in v0.1.0

1. Evidence references are structurally checked, not independently authenticated.
2. Issuer identity, signatures, provenance and underlying evidence are not
   independently verified.
3. Nonce storage is in memory and does not survive process termination.
4. The event chain is in memory and does not survive process termination.
5. The event hash does not authenticate the event store against an attacker
   capable of changing application memory.
6. The event hash covers a limited set of event fields, not the complete
   request and evidence payload.
7. Clock rollback and trusted time are not independently protected.
8. Persistence and cross-process replay protection are not implemented by
   this microkernel.
9. The current microkernel is not connected to Android file operations,
   device controls, network calls or background execution.
10. No automatic resumption is implemented.

## Threats requiring future assessment

- Forged or misattributed evidence.
- Replay across process restarts.
- Local database or event-log modification.
- Clock manipulation.
- Concurrent request races.
- Compromised application process.
- Permission revocation between admission and any later operation.
- Time-of-check/time-of-use changes to resources.
- Malicious or malformed external input.
- Unauthorized modification of approval scope.

## Required principle

A successful structural check is not proof of authenticity, integrity,
authorization or production safety.

This document is an initial engineering threat model, not proof that all
threats have been mitigated.
