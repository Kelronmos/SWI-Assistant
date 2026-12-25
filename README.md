# SWI-Assistant

**Structured Workflow Intelligence (SWI) — Android Governance Platform**

SWI-Assistant is an Android application project exploring governed AI workflows, local reasoning, device interaction, file authorization, and verifiable execution.

Its central engineering principle is:

> **Proof Before Power.**

An available capability is not automatically an authorized capability. Data, evidence, admission, authorization, and action must remain distinct.

---

## Repository

- **GitHub:** https://github.com/Kelronmos/SWI-Assistant
- **Active development branch:** `feature/swi-bitcoin-crypto-local`
- **Android application source:** [`app/src/main`](app/src/main)
- **Build configuration:** [`app/build.gradle.kts`](app/build.gradle.kts)
- **CI workflow:** [Android Debug APK](.github/workflows/android-debug-apk.yml)

## Project structure

| Area | Description | Repository link |
|---|---|---|
| Android application | Main Android entry point | [MainActivity.kt](app/src/main/java/com/example/MainActivity.kt) |
| Governance | Governance engine | [SwiGovernanceEngine.kt](app/src/main/java/com/example/domain/SwiGovernanceEngine.kt) |
| Local reasoning | Local reasoning engine | [SwiLocalReasoningEngine.kt](app/src/main/java/com/example/domain/SwiLocalReasoningEngine.kt) |
| Data models | Application entities | [Entities.kt](app/src/main/java/com/example/data/local/Entities.kt) |
| Database | Room database | [SwiDatabase.kt](app/src/main/java/com/example/data/local/SwiDatabase.kt) |
| Data access | DAO | [SwiDao.kt](app/src/main/java/com/example/data/local/SwiDao.kt) |
| Repository layer | Data repository | [SwiRepository.kt](app/src/main/java/com/example/data/local/SwiRepository.kt) |
| Local AI | Inference engine | [LocalInferenceEngine.kt](app/src/main/java/com/example/localai/LocalInferenceEngine.kt) |
| Local AI | Model registry | [LocalModelRegistry.kt](app/src/main/java/com/example/localai/LocalModelRegistry.kt) |
| AI integration | Multi-model service | [MultiModelLlmService.kt](app/src/main/java/com/example/data/remote/MultiModelLlmService.kt) |
| File governance | Policy engine | [LocalFilePolicyEngine.kt](app/src/main/java/com/example/system/files/LocalFilePolicyEngine.kt) |
| File governance | Authorization manager | [LocalFileAuthorizationManager.kt](app/src/main/java/com/example/system/files/LocalFileAuthorizationManager.kt) |
| File governance | Grant manager | [LocalFileGrantManager.kt](app/src/main/java/com/example/system/files/LocalFileGrantManager.kt) |
| File governance | Audit logger | [LocalFileAuditLogger.kt](app/src/main/java/com/example/system/files/LocalFileAuditLogger.kt) |
| Workspace | Workspace controller | [SwiWorkspaceController.kt](app/src/main/java/com/example/ui/SwiWorkspaceController.kt) |

## Application interface

The Android interface is organized into screens including:

- [Dashboard](app/src/main/java/com/example/ui/screens/DashboardScreen.kt)
- [Governance](app/src/main/java/com/example/ui/screens/GovernanceScreen.kt)
- [Command](app/src/main/java/com/example/ui/screens/CommandScreen.kt)
- [Local models](app/src/main/java/com/example/ui/screens/LocalModelsScreen.kt)
- [Local workspace](app/src/main/java/com/example/ui/screens/LocalWorkspaceScreen.kt)
- [Recovery](app/src/main/java/com/example/ui/screens/RecoveryScreen.kt)
- [Settings](app/src/main/java/com/example/ui/screens/SettingsScreen.kt)
- [Vision](app/src/main/java/com/example/ui/screens/VisionScreen.kt)

## Web assets

The project also contains bundled web interface assets:

- [HTML entry point](app/src/main/assets/public_html/index.html)
- [Application JavaScript](app/src/main/assets/public_html/app.js)
- [Stylesheet](app/src/main/assets/public_html/styles.css)
- [Quantum crypto module](app/src/main/assets/public_html/swi-quantum-crypto.js)

## Governance and authority

Authority-related resources:

- [Authority documentation](docs/swi-authority/README.md)
- [Authority manifest](app/src/main/assets/swi/authority/authority.json)
- [Authority validator](tools/swi-authority/validate_authority.py)

The project uses the following distinctions as governance principles:

```text
DATA != EVIDENCE
EVIDENCE != ADMISSION
ADMISSION != AUTHORIZATION
AUTHORIZATION != ACTION

UNKNOWN != FALSE
MATCH != PERMIT != EXECUTE

TESTED != PROVEN
PROVEN != SEALED
SEALED != PRODUCTION_AUTHORIZED
TESTED != PROVEN
PROVEN != SEALED
SEALED != PRODUCTION_AUTHORIZED
```
>
These principles describe intended governance boundaries. Their presence in documentation does not, by itself, prove that every implementation enforces them.
>
## Tests
>
- [Local file governance tests](app/src/test/java/com/example/LocalFileGovernanceTest.kt)
- [Offline local AI tests](app/src/test/java/com/example/OfflineLocalAiTest.kt)
- [Unit tests](app/src/test/java/com/example/ExampleUnitTest.kt)
- [Robolectric tests](app/src/test/java/com/example/ExampleRobolectricTest.kt)
>
## Build and verification
>
```bash
./gradlew testDebugUnitTest
./gradlew lint
./gradlew assembleDebug
```
>
Expected debug APK location:
>
`app/build/outputs/apk/debug/app-debug.apk`
>
A task is PASS only after its actual output has been inspected.
>
## Continuous integration
>
- [Android Debug APK workflow](.github/workflows/android-debug-apk.yml)
- [GitHub Actions runs](https://github.com/Kelronmos/SWI-Assistant/actions)
>
## Recovery and continuity
>
- [Continuity documentation](tools/swi-continuity/README.md)
- [Diagnosis tool](tools/swi-continuity/diagnose.js)
- [Repair tool](tools/swi-continuity/repair.js)
- [Recovery script](tools/swi-recovery/swi-recover.sh)
- [Known-good recovery script](tools/swi-recovery/swi-recover.known-good.sh)
>
Review recovery scripts before executing them.
>
## Evidence
>
- [Build evidence](evidence/termux-build/)
- [Continuity evidence](evidence/continuity/)
- [Cleanup evidence](evidence/cleanup/)
>
Evidence must be interpreted according to its actual contents and timestamps.
>
## Security
>
- Never commit API keys, credentials or private signing keys.
- Review authorization and permission changes before merging.
- Preserve audit evidence and recovery backups.
- Biometric availability is not proof of hardware-backed attestation.
- CI success is not production authorization.
>
## Current verification status
>
| Area | Status |
|---|---|
| README documentation | Being established |
| Workflow YAML syntax | PASS |
| Workflow commit and push | PASS |
| Latest CI result | Pending verification |
| Unit tests | Not established |
| Lint | Not established |
| APK assembly | Not established |
| Production authorization | NO |
>
## Development principles
>
Work on feature branches. Review staged changes before committing. Do not include secrets, generated build outputs or unrelated working-tree changes.
>
**Proof Before Power.**
