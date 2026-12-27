# SWI Production Authority and Seal Process

Version: 0.1.0
Status: NOT SEALED

## Fundamental rule

Production authority requires a separate, explicit review and seal process.

Neither admission, a passing test, a successful build, a CI result, nor a
developer commit grants production authority.

## Required separation

1. Evidence collection: collect source, test, configuration and operational
   evidence.
2. Evidence verification: independently check integrity, provenance,
   authenticity and completeness.
3. Governance review: review the threat model, policy, authority boundaries,
   failure behaviour and platform controls.
4. Human decision: an explicitly identified authorized reviewer records
   approval, rejection or required remediation.
5. Seal decision: a separate, explicit sealing decision records the reviewed
   version, evidence references, reviewer, time and scope.
6. Production authorization: a distinct decision establishes whether a
   particular production operation is permitted and within what scope.

No stage automatically grants the next stage.

## Mandatory non-equivalences

TESTED != PROVEN

PROVEN != SEALED

SEALED != PRODUCTION_AUTHORIZED

CI_GREEN != SWI_AUTHORIZED

## Failure and interruption

Failed reviews remain recorded as failed.

Incomplete or unknown evidence remains HOLD.

An interrupted process does not automatically resume.

Recovery requires a new, explicit review cycle.

## Current status

PROVEN=NOT_ESTABLISHED
SEALED=NO
PRODUCTION_AUTHORIZED=NO
LIVE_SIM_OPERATION=NOT_AUTHORIZED

This document defines a proposed governance process. It does not itself
perform a review, establish proof, create a seal or grant authority.
