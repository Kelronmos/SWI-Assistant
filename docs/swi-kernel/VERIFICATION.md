# SWI Verification Requirements

Version: 0.1.0

## Current unit-test command

From the Android project root:

    ./gradlew testDebugUnitTest

On Windows PowerShell, use the available Gradle wrapper invocation for
the repository. Inspect the actual exit code and test reports.

## Existing test coverage

The v0.1.0 foundation includes tests for:

- All gates passing records admission without execution.
- UNKNOWN evidence produces HOLD.
- FAIL evidence produces REFUSED.
- Replayed nonce is rejected within the same process.
- Boundary acceptance does not mean authorization.

## Additional required tests

- Blank request ID, operation and nonce.
- Invalid request time range.
- Expired request.
- Future-issued request.
- Duplicate gates.
- Missing required gates.
- Missing evidence references.
- Malformed evidence references.
- Future evidence timestamps.
- Concurrent nonce replay.
- Event-chain ordering and consistency.
- Process restart and persistence behaviour when persistence is introduced.
- Clock rollback behaviour.
- Deterministic evidence serialization.

## Verification discipline

Record the exact commit, command, environment, exit code and test report.

Do not report PASS when a command was not run or its output was not inspected.

A source file, passing unit test, successful build or green CI result alone
does not establish production safety or authorization.

TESTED != PROVEN
CI_GREEN != SWI_AUTHORIZED
