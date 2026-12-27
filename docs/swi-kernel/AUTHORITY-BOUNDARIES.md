# SWI Authority Boundaries

## Non-equivalences

DATA != EVIDENCE != ADMISSION != AUTHORIZATION != ACTION

UNKNOWN != FALSE

MATCH != PERMIT != EXECUTE

TESTED != PROVEN

PROVEN != SEALED

SEALED != PRODUCTION_AUTHORIZED

CI_GREEN != SWI_AUTHORIZED

## Rules

1. The Microkernel cannot grant authority.
2. The Kernel cannot execute application actions.
3. JOE remains the human verification and approval boundary.
4. ALITA validates execution preconditions and post-action integrity.
5. Firefly reports; it does not authorize.
6. CEK reconciles evidence; it does not create proof.
7. Commonsense stores lessons; it does not grant permission.
8. Every operation must have bounded scope, expiry, and single-use identity.
9. Unknown or incomplete evidence must not become permission.
10. Failed cycles remain recorded; recovery begins as a new cycle.
11. No automatic resumption after interruption.
12. Production authority requires a separate, explicit review and seal process.
