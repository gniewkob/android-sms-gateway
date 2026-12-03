# Baseline Audit — Phase 1

| | |
|---|---|
| Date | 2026-12-03 |
| Branch | `audit/phase-1-baseline` (docs only; no application change) |
| Baseline SHA | `d009031b0ef7cd34e7e058c1957c2019ea4db85c` — "[messages] serialize sends with a mutex to fix duplicate SMS on worker REPLACE", Aleksandr Soloshenko, 2026-11-09 |
| Environment | Ephemeral Linux cloud workspace (Ubuntu 24.04, 2 vCPU, 7 GB RAM). Not a developer workstation, not a device. |

Related documents: `SECURITY-REVIEW.md` (findings), `ARCHITECTURE.md`, `REQUIREMENTS-MATRIX.md`,
`IMPLEMENTATION-ROADMAP.md`, `../AGENTS.md`.

## 1. Repository verification

| Check | Result |
|---|---|
| Clone | `git clone --depth 1 https://github.com/gniewkob/android-sms-gateway` |
| `HEAD` | `d009031b0ef7cd34e7e058c1957c2019ea4db85c` ✔ matches the brief |
| `upstream/master` | `d009031b0ef7cd34e7e058c1957c2019ea4db85c` — fork `master` is identical to upstream at audit time |
| Ancestry | `git merge-base --is-ancestor d009031b upstream/master` → true |
| Working tree | Clean (`## master...origin/master`, no changes) |
| Fork metadata (GitHub API) | `fork: true`, parent `capcom6/android-sms-gateway`, default branch `master`, public |
| Licence | Apache-2.0 `LICENSE` present at root; unchanged |

Remotes:

```
origin    https://github.com/gniewkob/android-sms-gateway (fetch)
origin    https://github.com/gniewkob/android-sms-gateway (push)
upstream  https://github.com/capcom6/android-sms-gateway (fetch)
upstream  DISABLED (push)
```

The upstream push URL is intentionally set to `DISABLED` in the audit clone.
Clone is shallow (depth 1); history before the baseline was not needed for this phase.

## 2. Source tree inventory

476 tracked files. Main components:

| Area | Count / notes |
|---|---|
| Kotlin/Java main sources | `app/src/main/java/me/capcom/smsgateway/**` — 20 feature modules under `modules/`, plus `data/`, `domain/`, `receivers/`, `services/`, `ui/`, `providers/`, `helpers/`; 15 AOSP-derived Java files in `modules/mms/pdu/aosp/` |
| Room schemas | `app/schemas/.../AppDatabase/1.json` … `25.json` (current version 25) |
| JVM unit tests | 22 classes in `app/src/test` |
| Instrumented tests | 6 classes in `app/src/androidTest` (encryption providers, incoming messages, MMS storage) |
| CI | 8 workflows in `.github/workflows/` |
| Docs | `docs/MMS.md`, `docs/api/` (Swagger UI), README, CHANGELOG |

### Files inspected

**Read in full:** `AndroidManifest.xml`; `res/xml/*` (10 files incl. both network security
configs and `file_paths.xml`); `res/raw/ca` (certificate decoded); `build.gradle`,
`app/build.gradle`, `settings.gradle`, `gradle.properties`, `gradle-wrapper.properties`,
`.env.example`, `.gitignore` (relevant entries); `.github/workflows/pr-build.yml`,
`build-apk.yml` and the triggers of all other workflows;
`domain/ProcessingState.kt`; `modules/messages/MessagesService.kt`,
`MessageStateService.kt`, `MessageStateTransitions.kt`, `MessagesRepository.kt`,
`workers/SendMessagesWorker.kt`; `modules/localserver/WebService.kt`,
`LocalServerSettings.kt`, `auth/AuthScopes.kt`, `auth/JwtService.kt`,
`auth/ScopeAuthorization.kt`; `receivers/EventsReceiver.kt`, `receivers/BootReceiver.kt`;
`modules/receiver/MessagesReceiver.kt`; `modules/orchestrator/OrchestratorService.kt`;
`modules/settings/PreferencesStorage.kt`, `SettingsService.kt`;
`modules/logs/LogsUtils.kt`; `modules/health/HealthService.kt`;
`providers/PublicIPProvider.kt`.

**Read in part (targeted sections):** `data/dao/MessagesDao.kt` (pending, processed, state
updates), `data/AppDatabase.kt`, `App.kt`, `modules/localserver/LocalServerService.kt`,
`routes/AuthRoutes.kt`, `routes/MessagesRoutes.kt`, `domain/messages/PostMessageRequest.kt`,
`modules/logs/LogsService.kt`, `modules/mms/MmsSender.kt` (cleanup, file paths),
`modules/gateway/GatewayService.kt` (start/stop, public IP), `GatewaySettings.kt`,
`modules/webhooks/WebHooksService.kt` (URL validation), `WebhooksSettings.kt`,
`plugins/PayloadSingingPlugin.kt`, `modules/encryption/EncryptionSettings.kt`,
`providers/BasePassphraseEncryptionProvider.kt`, `RSAEncryptionProvider.kt`,
`modules/device/keys/KeyStore.kt`, `modules/health/monitors/BatteryMonitor.kt`,
`services/PushService.kt`, `modules/receiver/MmsReceiver.kt`, `modules/incoming/IncomingMessagesService.kt`,
the `export()`/`import()` of every `*Settings.kt`, and the test classes
`MessagesServiceSendRaceTest.kt`, `MessagesServiceTest.kt`.

**Searched (grep across the whole tree):** `printStackTrace`, `Log.d/i/e/w`, wakelocks,
`exported`, Firebase usage, outbound URLs, retention getters, `TODO`, hard-coded country.

**Not reviewed in depth:** UI fragments and adapters, MMS PDU parser/composer internals,
SSE client, inbox upload, webhook queue worker internals, encryption provider test vectors.
These are lower risk for the Phase 1 questions and should be covered when the related
roadmap items start.

## 3. Toolchain

| Item | Found | Action |
|---|---|---|
| JDK | OpenJDK 21.0.13 preinstalled | Gradle 8.0 does not support running on JDK 21 → installed **OpenJDK 17.0.21** (`openjdk-17-jdk-headless`, container only) |
| Android SDK | Not present | Installed into a throwaway directory outside the repo: cmdline-tools 11076708, `platforms;android-33`, `build-tools;33.0.1`, `platform-tools` 37.0.3 |
| Gradle | Wrapper 8.0 (`gradle-8.0-bin.zip`) | Used the wrapper with an isolated `GRADLE_USER_HOME` |
| AGP / Kotlin / KSP | 8.1.2 / 1.7.22 / 1.7.22-1.0.8 | — |
| `google-services.json` | Missing (git-ignored; CI injects it from a secret) | Created a **placeholder** (`project_id: audit-placeholder-not-real`, fake key), git-ignored, never committed, deleted after the audit |
| `local.properties` | Missing | Created with `sdk.dir`, git-ignored, deleted after the audit |

Missing prerequisite confirmed by a build: without `google-services.json`,
`:app:processDebugGoogleServices` fails with
`File google-services.json is missing. The Google Services Plugin cannot function without it.`

## 4. Results by track

The tracks are reported separately on purpose. A pass on one track says nothing about another.

### 4.1 Local unit tests — PASS

Command: `./gradlew --no-daemon testDebugUnitTest` (JDK 17). `BUILD SUCCESSFUL in 3m 3s`.

| Test class | Tests | Failures |
|---|---|---|
| `ExampleUnitTest` | 1 | 0 |
| `data.ConvertersTest` | 7 | 0 |
| `data.entities.MessageWithRecipientsTest` | 3 | 0 |
| `helpers.PhoneHelperTest` | 1 | 0 |
| `modules.device.keys.FingerprintTest` | 6 | 0 |
| `modules.gateway.CancelEntryPointsParityTest` | 8 | 0 |
| `modules.gateway.GatewayWireStateTest` | 6 | 0 |
| `modules.gateway.workers.PullTriggerGateTest` | 9 | 0 |
| `modules.localserver.domain.DeviceTest` | 3 | 0 |
| `modules.localserver.domain.messages.MessageCreatedAtTest` | 4 | 0 |
| `modules.localserver.domain.messages.MessageSortTest` | 2 | 0 |
| `modules.localserver.domain.messages.PostMessageRequestTest` | 5 | 0 |
| `modules.messages.MessageStateServiceTest` | 9 | 0 |
| `modules.messages.MessageStateTransitionsTest` | 12 | 0 |
| `modules.messages.MessagesServiceSendRaceTest` | 2 | 0 |
| `modules.messages.MessagesServiceTest` | 3 | 0 |
| `modules.messages.PerMessageLockTest` | 10 | 0 |
| `modules.receiver.BoundedStreamReaderTest` | 6 | 0 |
| `modules.receiver.ReceiverSettingsTest` | 19 | 0 |
| `modules.receiver.parsers.MMSParserTest` | 20 | 0 |
| `modules.webhooks.db.WebhookQueueRepositoryTest` | 8 | 0 |
| `modules.webhooks.vm.WebhookQueueViewModelTest` | 8 | 0 |
| **Total** | **152** | **0** (0 errors, 0 skipped) |

Coverage gaps relevant to the findings: no test simulates process death between the
radio call and the state write (DEL-01); no test for multipart callback aggregation
(DEL-03); no test for the local server authentication paths, manifest export flags or
backup configuration. `MessagesServiceSendRaceTest` covers the in-process REPLACE race only.

Instrumented tests (`app/src/androidTest`) were **not run**: they need an emulator, which
this environment does not provide.

### 4.2 CI — NOT EXECUTED

- No CI run was triggered or observed. The GitHub API reports `total_count: 0` workflow
  runs for the fork, so CI has never run on it (Actions is most likely disabled, which is
  the GitHub default for forks; not verifiable through the available API proxy).
- The upstream workflows cannot pass on the fork as they stand: `build-apk.yml` requires
  `GOOGLE_SERVICES_JSON` and signing secrets; `pr-build.yml` uploads to upstream S3;
  `pr-labels.yml` uses `pull_request_target`. See CLD-04 and roadmap R0-2.

### 4.3 APK build — PASS (debug, non-production configuration)

Command: `./gradlew --no-daemon assembleDebug` with the placeholder `google-services.json`.
`BUILD SUCCESSFUL in 1m 28s`.

| Property | Value |
|---|---|
| Artifact | `app/build/outputs/apk/debug/app-debug.apk` (not committed, deleted after the audit) |
| Size | 15,951,701 bytes |
| SHA-256 | `86addd219c442a867bff32720f0a6419d79a0ec157f0a98e57acb3b2e59c7e43` |
| Package / version | `me.capcom.smsgateway`, versionCode 1, versionName 1.0.0 |
| SDK | minSdk 21, targetSdk 33, compileSdk 33 |
| Signature | Android Debug certificate (`CN=Android Debug`), SHA-256 `5a31568e…0af6` |
| Firebase | Placeholder project. This does **not** establish that the APK makes no Firebase or Google network calls; no runtime network evidence was collected |

Release, `insecure` and bundle builds were **not attempted**: they require the release
signing key, which must not be used in this phase.

### 4.4 Physical-device runtime — NOT EXECUTED (by constraint)

No installation on any device, no SMS sent, per the Phase 1 constraints and AGENTS.md §3.
All runtime-dependent statements in SECURITY-REVIEW are marked "runtime-unverified".

### 4.5 Emulator runtime — NOT EXECUTED

No emulator available in this environment. Planned in roadmap R0-5 and R4-1.

### 4.6 Production readiness — NOT READY

Four BLOCKER findings (DEL-01, DEL-02, SEC-06, SEC-03 for non-loopback exposure),
derived requirements not yet confirmed, no runtime evidence on any track.

## 5. Dependency assessment

Resolved `debugRuntimeClasspath` (`./gradlew :app:dependencies`) gives 197 unique
coordinates, checked with the OSV `querybatch` API on 2026-12-03. Thirteen coordinates
have published advisories; the network-facing and pre-authentication ones are Netty
4.1.86.Final (through Ktor 2.2.4) and jackson 2.13.4.x (through java-jwt 3.19.3).
Full table and currency notes: SECURITY-REVIEW SEC-09.

Note: `app/build.gradle` does not declare `java-jwt`; it arrives transitively through
`ktor-server-auth-jwt` 2.2.4 as 3.19.3.

## 6. Findings index

| Class | Findings |
|---|---|
| BLOCKER | DEL-01, DEL-02, SEC-06, SEC-03 (non-loopback exposure) |
| IMPORTANT | SEC-01, SEC-02, SEC-04, SEC-05, SEC-07, SEC-08, SEC-09, DEL-03, CLD-01, CLD-02, CLD-03, PRIV-01, PRIV-02, LIF-01, LIF-02, OBS-01 |
| OPTIONAL | DEL-04, DEL-05, SEC-10, SEC-11, SEC-12, PRIV-03, CLD-04 |

All seven preliminary findings from the brief were confirmed (SECURITY-REVIEW,
"Preliminary findings — verification result").

## 7. Architecture recommendation (summary)

Thin fork with an `appliance` product flavor; generic correctness fixes upstream first;
introduce `Dispatching`/`Unknown` for at-most-once delivery; TLS-protected local API with
a Keystore-backed key; Firebase and cloud calls only in the `upstream` flavor.
Details: `ARCHITECTURE.md`.

## 8. Clean-up performed

Removed after the audit: placeholder `google-services.json`, `local.properties`,
`app/build/`, `build/`, `.gradle/`, the isolated Gradle home, the Android SDK and scratch
directories in the workspace. No Docker resources and no git worktrees were created.
