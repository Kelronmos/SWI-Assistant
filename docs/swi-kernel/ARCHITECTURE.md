# SWI Kernel Architecture

Version: 0.1.0
Status: Experimental foundation — review required

## 1. Architecture purpose

SWI establishes an application-level governance structure that separates
evidence, admission, authorization and execution.

The application kernel is not an operating-system kernel. The microkernel
is not an operating-system microkernel.

## 2. Components

### Microkernel
Performs structural request checks, time-bound checks, evidence-reference
shape checks, in-process nonce replay checks and in-memory event recording.

It does not independently authenticate evidence or authorize execution.

### KERNEL
Evaluates required governance gates and returns a decision:
ADMISSION_RECORDED_NO_EXECUTION, HOLD or REFUSED.

It has no executor API.

### JOE
Human verification, approval, rejection and escalation.

### ALITA
Execution preconditions and integrity safeguards. ALITA does not create
human authority.

### Firefly
Alerts and warnings only. It cannot authorize an operation.

### CEK
Evidence reconciliation only. It cannot create proof.

### Commonsense
Lessons, context and memory only. It cannot authorize an operation.

## 3. Core invariants

DATA != EVIDENCE != ADMISSION != AUTHORIZATION != ACTION

UNKNOWN != FALSE

MATCH != PERMIT != EXECUTE

TESTED != PROVEN

PROVEN != SEALED

SEALED != PRODUCTION_AUTHORIZED

CI_GREEN != SWI_AUTHORIZED

## 4. Platform separation

Android and Windows may share platform-neutral governance models and
admission rules.

Platform-specific permissions, identity checks, file access, persistence
and security controls remain platform-specific.

Neither platform inherits permissions from the other.

## 5. Non-goals

This version does not establish production authority, autonomous execution,
automatic resumption or verified external evidence.
