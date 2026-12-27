# SWI Android and Windows Platform Roadmap

Version: 0.1.0
Status: Planned work — not implemented by this document

## Objective

Deliver both an Android application and a native Windows desktop application
while preserving a consistent SWI governance model.

## Shared governance layer

Potential shared components:

- Evidence and gate models.
- Admission decision semantics.
- Deterministic validation rules.
- Governance state-transition contracts.
- Platform-neutral audit event models.

A shared library must not silently acquire platform privileges.

## Android application

Platform-specific responsibilities include:

- Android permissions.
- BiometricPrompt integration.
- Storage Access Framework.
- Android lifecycle handling.
- Android local persistence.
- Android user interface.

## Windows desktop application

Platform-specific responsibilities include:

- Native desktop user interface.
- Windows file and permission integration.
- Windows authentication integration where appropriate.
- Local persistence and audit protection.
- Installer, updater and diagnostic tooling.
- Explicit user interaction and approval.

## Development sequence

1. Review and stabilize the governance contracts.
2. Expand unit tests.
3. Establish platform-neutral module boundaries.
4. Implement the Windows desktop interface in a separate module.
5. Integrate Windows platform permissions independently.
6. Preserve and verify Android platform integration.
7. Test cross-platform consistency.
8. Conduct independent security review before any production proposal.

## Restrictions

This roadmap does not authorize execution, deployment, unattended
background operations or automatic resumption.
