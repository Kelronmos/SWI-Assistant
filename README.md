SWI-Assistant

Structured Workflow Intelligence — Android Governance Platform

Engineering principle: Proof Before Power.

SWI-Assistant is an Android-based development project focused on governed AI workflows, local reasoning, device interaction, file authorization, security controls and verifiable execution.

The project explores how AI capabilities and device operations can remain subject to explicit human authority, permission boundaries, evidence requirements and accountable execution.

---

Repository

- Repository: https://github.com/Kelronmos/SWI-Assistant
- Owner: "Kelronmos" (https://github.com/Kelronmos)
- Active development branch: "feature/swi-bitcoin-crypto-local"
- Primary branch: "main"
- Platform: Android
- Development environment: Termux / Android / Gradle
- Application package: "com.aistudio.swigovernance.kxmrpz"

Current branch

The active feature branch contains ongoing development work involving:

- Biometric authentication integration.
- Human-authority and authorization controls.
- Local file governance.
- Database and persistence updates.
- Offline AI and local reasoning.
- Web-based application assets.
- CI workflow improvements.
- Repository documentation and evidence.

Changes are developed on feature branches rather than committed directly to "main".

---

Core architecture

Component| Responsibility
KERNEL| Workflow transitions and execution coordination
JOE| Human authority, escalation, approval and intervention
ALITA| Protection and security preconditions
FIREFLY| Alerts, routing and evidence visualization
CEK| Reconciliation and proof visibility
COMMONSENSE| Lessons, context and retained knowledge
SENTINEL| Monitoring and governance verification

These components represent distinct responsibilities. A component's availability does not grant it authority to perform another component's protected actions.

---

Key repository areas

Android application

"app/src/main/"

Contains application source, domain logic, data persistence, local AI, system integrations and user interfaces.

Governance and reasoning

- "app/src/main/java/com/example/domain/SwiGovernanceEngine.kt"
- "app/src/main/java/com/example/domain/SwiLocalReasoningEngine.kt"

Local database

- "app/src/main/java/com/example/data/local/Entities.kt"
- "app/src/main/java/com/example/data/local/SwiDao.kt"
- "app/src/main/java/com/example/data/local/SwiDatabase.kt"
- "app/src/main/java/com/example/data/local/SwiRepository.kt"

File authorization

- "app/src/main/java/com/example/system/files/LocalFileAuthorizationManager.kt"
- "app/src/main/java/com/example/system/files/LocalFilePolicyEngine.kt"
- "app/src/main/java/com/example/system/files/LocalFileGrantManager.kt"
- "app/src/main/java/com/example/system/files/LocalFileAuditLogger.kt"

Local AI

- "app/src/main/java/com/example/localai/"
- "app/src/main/java/com/example/domain/SwiLocalReasoningEngine.kt"

User interface

- "app/src/main/java/com/example/ui/"

Web assets

- "app/src/main/assets/public_html/"
- "app/src/main/assets/swi/"

Documentation and evidence

- "docs/"
- "evidence/"
- "backups/"
- "tools/"

Continuous integration

- ".github/workflows/android-debug-apk.yml"

---

Governance principles

SWI maintains explicit distinctions between:

DATA != EVIDENCE
EVIDENCE != ADMISSION
ADMISSION != AUTHORIZATION
AUTHORIZATION != ACTION

UNKNOWN != FALSE
MATCH != PERMIT != EXECUTE

TESTED != PROVEN
PROVEN != SEALED
SEALED != PRODUCTION_AUTHORIZED

The system must not interpret missing information as permission.

A successful technical operation does not independently establish that the operation was authorized.

Authority requirements

1. Human authority remains explicit.
2. Protected operations require valid authorization.
3. Permissions must be scoped to the intended resource and operation.
4. Evidence must be retained for audit and reconciliation.
5. Authorization must not be inferred from capability availability.
6. Failure and uncertainty must not silently become approval.

---

Build and development

Requirements depend on the selected build environment:

- Android SDK.
- Compatible Java Development Kit.
- Gradle wrapper.
- Android Gradle Plugin dependencies.

Run verification

./gradlew testDebugUnitTest
./gradlew lint
./gradlew assembleDebug

Expected debug APK:

app/build/outputs/apk/debug/app-debug.apk

A build task is considered successful only after its actual output and exit status have been inspected.

Continuous integration

The Android GitHub Actions workflow is available here:

https://github.com/Kelronmos/SWI-Assistant/actions

Workflow source:

".github/workflows/android-debug-apk.yml"

CI success does not automatically establish production authorization.

---

Development workflow

1. Work on a dedicated feature branch.
2. Inspect existing changes before editing.
3. Preserve backups and evidence.
4. Stage only files belonging to the intended change.
5. Review staged changes and whitespace.
6. Run relevant tests and build checks.
7. Commit verified checkpoints.
8. Push to the active feature branch.
9. Verify that local and remote commits match.
10. Merge only after appropriate review and authorization.

Example:

git status --short
git branch --show-current
git diff --check
git diff --cached --check

---

Current verification status

Area| Status
Repository README| PASS
README relative links| PASS — 47 checked
Workflow YAML syntax| PASS
Workflow commit and push| PASS
README commit and push| PASS
Latest CI result| Pending verification
Unit tests| Not established
Lint| Not established
APK assembly| Not established
Biometric integration| Under development
Production authorization| NO

Status labels must reflect inspected evidence, not assumptions.

---

Security and responsible development

- Never commit credentials, API keys or private signing keys.
- Do not treat biometric availability as proof of hardware-backed attestation.
- Review permission and authorization changes before merging.
- Preserve recovery backups and audit evidence.
- Avoid destructive cleanup of unverified files.
- Do not treat a successful CI workflow as production approval.

---

Contribution

Contributions should preserve the project's authority boundaries, evidence requirements and separation of responsibilities.

Before submitting changes:

- Explain the intended behavior.
- Identify affected components.
- Include relevant tests.
- Document known limitations.
- Provide evidence for claimed verification results.

---

Project principle

Proof Before Power.

SWI-Assistant is being developed around the idea that intelligence, access and technical capability must remain distinguishable from authority.

The objective is not simply to make systems capable of performing actions. It is to establish how those actions are admitted, authorized, executed, verified and accounted for.

Availability is not authorization.
A match is not permission.
A successful test is not production approval.
