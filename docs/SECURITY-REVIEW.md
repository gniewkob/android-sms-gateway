# Security and Reliability Review — Phase 1 baseline

| | |
|---|---|
| Baseline | `d009031b0ef7cd34e7e058c1957c2019ea4db85c` (fork `master` = `upstream/master`, 2026-12-03) |
| Method | Static code review, manifest review, local JVM unit tests, unchanged debug build, OSV dependency scan |
| Not done | Runtime on emulator or device, network capture, penetration test, fuzzing |
| Line numbers | Refer to the baseline SHA. Paths are relative to `app/src/main/` unless they start with `app/` or `.github/` |

## Classification

- **BLOCKER** — must be fixed before the appliance carries real traffic.
- **IMPORTANT** — fix before production or before the related feature is enabled; acceptable short-term only with a documented compensating control.
- **OPTIONAL** — hardening or hygiene; schedule when convenient.

**Evidence level** on each finding:
- **Static-confirmed:** the code path is unambiguous when read.
- **Build-confirmed:** reproduced in a local build or test run.
- **Runtime-unverified:** the behaviour depends on the device or OS and needs an emulator or device test.

## Summary

| ID | Area | Finding | Class | Evidence |
|---|---|---|---|---|
| DEL-01 | Crash consistency | SMS/MMS handed to the radio before the state leaves `Pending`; a crash in between causes a resend | BLOCKER | Static-confirmed |
| DEL-02 | State machine | No `Unknown` state; `Processed` has no timeout or reconciliation | BLOCKER | Static-confirmed |
| SEC-06 | Backup | `allowBackup="true"` with no exclusion rules; secrets and message data are eligible for cloud backup and device transfer | BLOCKER | Static-confirmed |
| SEC-03 | Transport | Local API serves plain HTTP on all interfaces; Basic credentials and JWTs travel in cleartext | BLOCKER¹ | Static-confirmed |
| SEC-01 | Exported components | `receivers.EventsReceiver` exported without permission; any installed app can forge sent/delivered results | IMPORTANT | Static-confirmed |
| SEC-02 | Exported components | `MessagesReceiver` exported without `BROADCAST_SMS`; dynamic registration uses `RECEIVER_EXPORTED` | IMPORTANT | Static-confirmed; platform mitigation runtime-unverified |
| SEC-04 | Authentication | Basic credentials are a superuser, default user `sms`, 8-char password, non-constant-time compare, no rate limit | IMPORTANT | Static-confirmed |
| SEC-05 | Secret storage | Local password, JWT secret, E2E passphrase, webhook signing key and cloud token stored in plaintext SharedPreferences | IMPORTANT | Static-confirmed |
| SEC-07 | Outbound TLS | Release network config trusts user-installed CAs and the upstream private root CA for all domains | IMPORTANT | Static-confirmed |
| SEC-08 | Information disclosure | 500 responses echo exception messages; `/health` is unauthenticated and exposes device state | IMPORTANT | Static-confirmed |
| SEC-09 | Dependencies | Netty 4.1.86, jackson 2.13.4.x, guava 30.0, okio 3.0.0 and ktor-client 2.2.4 carry published advisories | IMPORTANT | Build-confirmed (resolved tree) + OSV |
| DEL-03 | Multipart | One sent/delivered intent shared by all parts; the first callback decides the recipient state | IMPORTANT | Static-confirmed |
| CLD-01 | Cloud independence | Google Services plugin is a hard build prerequisite; Firebase Messaging always linked | IMPORTANT | Build-confirmed |
| CLD-02 | Cloud independence | FCM auto-init not disabled; Firebase contact likely at app start even with cloud mode off | IMPORTANT | Static + vendor behaviour; runtime-unverified |
| CLD-03 | Cloud independence | Starting the local server calls the upstream cloud API to learn the public IP | IMPORTANT | Static-confirmed |
| PRIV-01 | Logging | DEBUG entries persisted unconditionally, including `messageId|phone` and delivery PDUs; exposed through `/logs` | IMPORTANT | Static-confirmed |
| PRIV-02 | Retention | Messages, inbox and logs are never purged unless the operator sets a lifetime | IMPORTANT | Static-confirmed |
| LIF-01 | Platform currency | targetSdk 33; a bump to 34/35 changes foreground-service rules for all three services | IMPORTANT | Static-confirmed |
| LIF-02 | Boot recovery | Boot restart depends on `autostart`; background FGS start failures logged only; reboot replays DEL-01 | IMPORTANT | Static-confirmed |
| OBS-01 | Health | Health covers failed count, connectivity and battery only | IMPORTANT | Static-confirmed |
| DEL-04 | State machine | `Delivered → Failed` and `Cancelled → Sent/Delivered/Failed` are allowed (documented upstream decision) | OPTIONAL | Static-confirmed |
| DEL-05 | Normalisation | Phone normalisation falls back to country `RU` when the network ISO is empty | OPTIONAL | Static-confirmed |
| SEC-10 | Crypto | Passphrase E2E uses AES-CBC without MAC and PBKDF2-HMAC-SHA1 | OPTIONAL² | Static-confirmed |
| SEC-11 | Build | `minifyEnabled false` in release; `insecure`/`debugInsecure` variants allow cleartext everywhere | OPTIONAL | Static-confirmed |
| SEC-12 | Tokens | JWT access/refresh TTL up to 365 days | OPTIONAL | Static-confirmed |
| PRIV-03 | Logcat | `Log.d` prints push payloads and MMS sender | OPTIONAL | Static-confirmed |
| CLD-04 | CI | Fork CI depends on upstream secrets and S3; no workflow run has ever executed on the fork | OPTIONAL | Confirmed via GitHub API |

¹ BLOCKER for any exposure beyond loopback or a dedicated, isolated network segment. If the appliance binds only to `127.0.0.1` behind a TLS-terminating reverse proxy on the same host, this becomes IMPORTANT.
² Constrained by wire compatibility with upstream clients; change only with an ADR.

---

## Preliminary findings — verification result

| # | Preliminary statement | Result | Finding |
|---|---|---|---|
| 1 | MessagesService invokes the SMS transport before persisting `Processed` | **Confirmed**, also for MMS | DEL-01 |
| 2 | `ProcessingState` has no explicit `Unknown` | **Confirmed** | DEL-02 |
| 3 | Local WebService does not configure TLS | **Confirmed** | SEC-03 |
| 4 | Manifest enables application backup | **Confirmed**, and there are no exclusion rules | SEC-06 |
| 5 | `EventsReceiver` is exported | **Confirmed** for `receivers.EventsReceiver`; no sender permission | SEC-01 |
| 6 | Google Services configuration is a build prerequisite | **Confirmed by build**: `:app:processDebugGoogleServices FAILED — File google-services.json is missing` | CLD-01 |
| 7 | Core dependencies need a currency and vulnerability check | **Confirmed**: 13 of 197 resolved coordinates have OSV advisories | SEC-09 |

---

## Detailed findings

### DEL-01 — Dispatch before persist (BLOCKER)

**Where**
- `java/me/capcom/smsgateway/modules/messages/MessagesService.kt:619-626`: `sendFn(...)` hands the SMS to `SmsManager` (`:624`); only then does `machine.transitionRecipient(id, phone, Processed)` run (`:626`).
- MMS: `mmsSender.send(...)` at `:479`, transition to `Processed` at `:488`.
- Recovery path: `MessagesService.start()` (`:101-103`) enqueues `SendMessagesWorker` with `REPLACE`; `MessagesRepository.getPending()` returns every recipient still `Pending` (`MessagesRepository.kt` `toRequest()`, filter on `ProcessingState.Pending`).

**Failure scenario.** The process is killed (OOM, ANR kill, crash in a later recipient, forced stop, power loss) after `SmsManager` accepted the PDU and before the Room write committed. On the next start the recipient is still `Pending`, the worker picks it up and the SMS is sent again. Boot (`BootReceiver` → `OrchestratorService.start`) takes the same path. Disabling `autostart` does not prevent this: WorkManager persists the unique `SendMessagesWorker` job and reschedules it after process death or reboot, and `SendMessagesWorker.doWork()` calls `sendPendingMessages()` without checking `autostart`. There is no operator-side containment in the baseline (see `IMPLEMENTATION-ROADMAP.md`, R1).

**What is already handled.** `sendMutex` and the state re-check in `sendMessage()` (`:397-410`, upstream fix #476) stop two workers in the *same* process from sending the same message. Recipients already marked `Processed` are filtered out on resend. `MessagesServiceSendRaceTest` covers the in-process race only; no test covers process death.

**Impact.** Business: duplicate SMS to end customers, double carrier cost, possible duplicate one-time codes or alerts. Technical: at-least-once behaviour where callers assume at-most-once. Organisational: incident with no audit trail of which copy was sent.

**Direction.** Persist a dispatch marker (`Dispatching` + attempt id + timestamp) in a committed transaction before the `SmsManager` call; on start, move `Dispatching` recipients to `Unknown` (DEL-02) and do not resend them automatically. Add a fault-injection unit test that throws between dispatch and persist.

### DEL-02 — No `Unknown` state, no `Processed` reconciliation (BLOCKER)

**Where**
- `java/me/capcom/smsgateway/domain/ProcessingState.kt:3-10`: `Pending, Cancelled, Processed, Sent, Delivered, Failed`.
- `modules/messages/MessageStateTransitions.kt:26-50`: transition table, no `Unknown`.
- `data/dao/MessagesDao.kt`: no query selects stale `Processed` rows; nothing times them out.

**Failure scenario.** `SENT` callbacks are delivered by `PendingIntent` to a manifest receiver, so they survive process death. They do not survive a reboot or a radio-stack restart. Recipients left in `Processed` stay there forever, and clients cannot tell "sent but not confirmed" from "never sent".

**Direction.** Add `Unknown` (and the internal `Dispatching` marker) to `ProcessingState`, the transition table and the API docs. Add a reconciliation worker: `Dispatching` at start → `Unknown`; `Processed` older than a configurable window → `Unknown`. Keep the wire value additive so upstream clients that ignore unknown enum values keep working; verify the upstream client SDKs tolerate a new value before release.

### SEC-06 — Backup enabled without exclusions (BLOCKER)

**Where.** `AndroidManifest.xml:26` `android:allowBackup="true"`. No `android:fullBackupContent` and no `android:dataExtractionRules`.

**Failure scenario.** With Google backup enabled on the device, Auto Backup uploads the default SharedPreferences (local API password, JWT secret, E2E passphrase, webhook signing key, cloud private token; see SEC-05) and the Room database (message bodies, recipients, inbox, logs) to the Google account. Device-to-device transfer (Android 12+) copies the same data to a new phone. `adb backup` is possible on debuggable builds and below API 31.

**Impact.** Secret disclosure, personal data leaving the appliance and breaking the cloud-independence goal, JWT forgery if the secret is restored elsewhere.

**Direction.** Appliance flavor: `allowBackup="false"`, plus `dataExtractionRules` that exclude everything for API 31+. If upstream wants backup, propose explicit exclusion rules upstream.

### SEC-03 — Local API without TLS (BLOCKER¹)

**Where.** `modules/localserver/WebService.kt:73-78`: `embeddedServer(Netty, port = port, ...)` with no `host` and no SSL connector, so it binds `0.0.0.0` over HTTP. Basic auth at `:79-92`, JWT at `:93-104`.

**Failure scenario.** Anyone on the same network segment (shared Wi-Fi, compromised IoT device, ARP spoofing) reads the Basic credentials or bearer tokens and gets full control, including sending SMS and minting long-lived tokens (SEC-04, SEC-12).

**Direction.** Options in `docs/ARCHITECTURE.md` §5: (a) TLS in Ktor with a key kept in the Android Keystore and a self-signed cert pinned by clients; (b) bind to loopback only and terminate TLS elsewhere; (c) mutual TLS for machine clients. Also make the bind address configurable.

### SEC-01 — Exported `receivers.EventsReceiver` (IMPORTANT)

**Where.** `AndroidManifest.xml:77-86`: `exported="true"`, no `android:permission`; actions `me.capcom.smsgateway.ACTION_SENT`, `ACTION_DELIVERED`, `ACTION_MMS_SENT` are not protected broadcasts. Handler: `receivers/EventsReceiver.kt:24-41` → `MessagesService.processStateIntent` (`MessagesService.kt:186-281`).

**Failure scenario.** Any app on the device sends an explicit ordered broadcast with data `"<messageId>|<phone>"` and a chosen result code. The gateway records `Sent`, `Delivered` or `Failed`, emits the state-change event and fires webhooks. `ACTION_MMS_SENT` with a message id also deletes the pending MMS PDU (`MmsSender.cleanup`). Message ids are guessable only if the attacker also sees them (logs, webhooks); `Failed` is terminal, so a forged failure cannot be repaired.

**Why the export is unnecessary.** The `PendingIntent`s built at `MessagesService.kt:593-617` name the component explicitly and run with the app's identity, so delivery does not need `exported="true"`. The runtime registration already uses `RECEIVER_NOT_EXPORTED` (`receivers/EventsReceiver.kt:66-67`).

**Direction.** Set `exported="false"`; keep the intent filter only if needed. Add an instrumented test proving that sent callbacks still arrive (emulator only).

### SEC-02 — `MessagesReceiver` without sender permission (IMPORTANT)

**Where.** `AndroidManifest.xml:44-55` (`exported="true"`, no `android:permission`); `modules/receiver/MessagesReceiver.kt:99,110` register with `RECEIVER_EXPORTED` and no broadcast permission.

**Assessment.** `SMS_RECEIVED` and `DATA_SMS_RECEIVED` are protected broadcasts on stock Android, so a normal app cannot send them. Custom ROMs and OEM builds are not guaranteed to behave the same, and the defence is implicit. A forged inbound SMS would reach webhooks and the inbox API.

**Direction.** Add `android:permission="android.permission.BROADCAST_SMS"` to the manifest receiver and pass the same permission to `registerReceiver`. Verify on the emulator that real deliveries still arrive.

### SEC-04 — Basic-auth superuser and weak defaults (IMPORTANT)

**Where**
- `modules/localserver/auth/ScopeAuthorization.kt:16`: any Basic principal passes every non-exact scope check, including `/auth` token minting.
- `modules/localserver/LocalServerSettings.kt:23` default username `sms`; `:26-29` default password is an 8-character NanoID (about 48 bits).
- `modules/localserver/WebService.kt:84-85` plain `==` comparison.
- No rate limiting, lockout or audit log of failed attempts anywhere in `localserver`.

**Direction.** Generate a longer default secret (≥ 128 bits), compare in constant time, add per-IP backoff, log failed attempts, and offer a "JWT-only" mode where Basic can mint tokens but not call business routes.

### SEC-05 — Plaintext secrets in SharedPreferences (IMPORTANT)

**Where.** `modules/settings/Module.kt:23` uses `PreferenceManager.getDefaultSharedPreferences`; `PreferencesStorage.kt:14-29` writes values as plain strings. Affected keys: `localserver.PASSWORD`, `localserver.JWT_SECRET`, `encryption.passphrase`, `webhooks.signing_key`, `gateway.private_token`.

**Assessment.** App-private storage protects against other apps on a non-rooted device. The risk comes from SEC-06 (backup), rooted devices and forensic extraction. The device E2E key is already Keystore-backed (`modules/device/keys/KeyStore.kt`), which is the pattern to follow.

**Direction.** Wrap these secrets with a Keystore-held AES-GCM key (or Jetpack Security), with a migration that re-encrypts existing values.

### SEC-07 — Broad trust anchors in release (IMPORTANT)

**Where.** `res/xml/network_security_config.xml`: `base-config` trusts `user`, `system` and `@raw/ca`. `res/raw/ca` is `CN=SMS Gate Cloud Root CA prod` (upstream private root, valid to 2035-01-27).

**Failure scenario.** A user-installed CA (MDM, malware with user consent) or anyone holding the upstream private root can intercept outbound HTTPS from the app, including **webhooks to the operator's own systems**, not only the upstream cloud.

**Direction.** Appliance flavor: trust `system` only by default; scope `@raw/ca` to the upstream cloud domain in a `domain-config`, or remove it when cloud mode is out of scope; allow operator-provided CAs per webhook domain.

### SEC-08 — Error and health disclosure (IMPORTANT)

**Where.** `WebService.kt:114-126` returns `cause.description` for every exception, including 500s; `WebService.kt:136-146` serves `/health` without authentication (battery level, charging, connectivity, failed-message count).

**Direction.** Return a generic 500 body with a correlation id; split `/health` into an unauthenticated liveness probe (status only) and an authenticated detailed endpoint.

### SEC-09 — Vulnerable and outdated dependencies (IMPORTANT)

Scan: resolved `debugRuntimeClasspath` (197 coordinates) through the OSV `querybatch` API on 2026-12-03. The advisory counts below are matches by version; reachability has not been analysed for every CVE.

| Component (resolved) | Reaches app via | Advisories | Exposure |
|---|---|---|---|
| `io.netty:netty-codec-http:4.1.86.Final` | ktor-server-netty 2.2.4 | 19 (request smuggling, CRLF injection, decoder DoS) | **Pre-auth, network-facing** (local API) |
| `io.netty:netty-codec-http2:4.1.86.Final` | ktor-server-netty | 9 (Rapid Reset, CONTINUATION flood) | Network-facing if h2/h2c is negotiated (verify) |
| `io.netty:netty-handler:4.1.86.Final` | ktor-server-netty | 6 (SNI allocation, trust-manager hostname check) | Relevant once TLS is added (SEC-03) |
| `io.netty:netty-codec`, `-common`, `-transport-native-*` 4.1.86 | ktor-server-netty | 3 / 2 / 1 / 1 | Mostly DoS; native transports not used on Android |
| `com.fasterxml.jackson.core:jackson-core:2.13.4`, `jackson-databind:2.13.4.2` | `com.auth0:java-jwt:3.19.3` | 3 / 11 (deep-nesting DoS, polymorphic bypasses) | **Pre-auth**: JWT header and payload are parsed before the signature is verified |
| `com.google.guava:guava:30.0-jre` | transitive | 3 | Low; deserialization paths not used by app code (verify) |
| `com.squareup.okio:okio:3.0.0` | okhttp 4.10.0 | 1 (CVE-2023-3635) | Client side, GZIP of untrusted responses |
| `io.ktor:ktor-client-core-jvm:2.2.4` | direct | 1 (CVE-2024-49580) | Client side |

**Currency (not vulnerabilities but upgrade blockers):** Gradle 8.0, AGP 8.1.2, Kotlin 1.7.22, KSP 1.7.22-1.0.8, compileSdk/targetSdk 33, Ktor 2.2.4, Room 2.4.3, WorkManager 2.7.1, coroutines 1.6.1, Firebase BoM 31.1.1, appcompat 1.4.2, material 1.6.1. `preference-ktx` is declared twice (1.2.0 and 1.2.1, `app/build.gradle`).

**Direction.** Upgrade order in `docs/IMPLEMENTATION-ROADMAP.md` (toolchain first, then Ktor 2.3.x LTS line → Netty 4.1.1xx, java-jwt 4.x → jackson 2.17+), each step behind green unit tests. Add Gradle dependency locking and an OSV or Dependabot check in CI.

### DEL-03 — Multipart status aggregation (IMPORTANT)

**Where.** `MessagesService.kt:536-545`: `ArrayList(List(parts.size) { sentIntent })` and the same for delivery. All parts share one `PendingIntent`, and `partsCount` (`:534`) is stored but not used to aggregate results.

**Failure scenario.** The first part's `RESULT_OK` sets `Sent` while later parts may still fail (then `Sent → Failed`), and the first part's delivery report sets `Delivered` while other parts are undelivered.

**Direction.** Per-part request codes or a part index extra; store per-part results; derive the recipient state when all parts have reported (or time out to `Unknown`).

### CLD-01 — Google Services build prerequisite (IMPORTANT)

**Where.** `build.gradle:5` (`com.google.gms:google-services:4.3.14`), `app/build.gradle:5` (plugin applied to all variants), `app/build.gradle` Firebase BoM 31.1.1 + `firebase-messaging-ktx`; `services/PushService.kt`.

**Evidence.** Build without the file: `> Task :app:processDebugGoogleServices FAILED — File google-services.json is missing.` The baseline debug APK built only with a git-ignored placeholder (see `docs/BASELINE-AUDIT.md`).

**Direction.** Add a `selfhosted`/`appliance` product flavor that does not apply the plugin, excludes Firebase, and replaces `PushService` with a no-op. Keep the upstream flavor unchanged for merge compatibility.

### CLD-02 — FCM auto-init (IMPORTANT, runtime-unverified)

**Where.** No `firebase_messaging_auto_init_enabled` or `firebase_analytics_collection_enabled` meta-data in `AndroidManifest.xml`; the Firebase init provider is merged from the SDK.

**Assessment.** With auto-init enabled (the SDK default), Firebase Messaging creates an installation and registration token at app start, which contacts Google endpoints, independent of whether the gateway's cloud mode is on. `GatewayService.start()` only gates the app's own registration (`modules/gateway/GatewayService.kt:51-61`).

**Direction.** Confirm with a network capture on an emulator. Then disable auto-init in the manifest and enable it only when cloud mode is turned on — or remove Firebase in the appliance flavor (CLD-01).

### CLD-03 — Public-IP lookup through upstream cloud (IMPORTANT)

**Where.** `modules/localserver/LocalServerService.kt:42` `PublicIPProvider().getIP()` → `providers/PublicIPProvider.kt:11` → `GatewayService.getPublicIP()` (`modules/gateway/GatewayService.kt:371-378`) → `GET` device on `settings.serverUrl`, default `https://api.sms-gate.app/mobile/v1` (`modules/gateway/GatewaySettings.kt:59`).

**Failure scenario.** A local-only appliance makes an outbound call to the upstream cloud on every local-server start, disclosing its public IP and existence, and failing noisily when offline.

**Direction.** Skip the lookup when cloud mode is off; make it opt-in.

### PRIV-01 — Persistent DEBUG logs with personal data (IMPORTANT)

**Where.** `modules/logs/LogsService.kt:34-52` inserts every priority with no level filter. `MessagesService.kt:187-196` logs `intent.dataString` (`"<messageId>|<phone>"`) and the raw delivery PDU in hex for every status intent. `modules/logs/LogsUtils.kt:7-13` dumps all intent extras on errors. Logs are served by `/logs` (`routes/LogsRoutes.kt`, scope `logs:read`).

**Direction.** Configurable minimum persisted level (default INFO in the appliance), redaction helper for phone numbers (keep the last 3 digits), never persist PDUs or bodies.

### PRIV-02 — No default retention (IMPORTANT)

**Where.** `LogsService.kt:55`, `MessagesService.kt:284`, `modules/incoming/IncomingMessagesService.kt:156,165`: each truncation returns early when the lifetime setting is unset, and the getters return `null` for unset or ≤ 0 values.

**Direction.** Appliance defaults (for example logs 14 days, outgoing messages 30 days, inbox 30 days), all configurable, documented as data-retention policy.

### LIF-01 — targetSdk 33 and foreground-service rules (IMPORTANT)

**Where.** `app/build.gradle` `compileSdk 33`, `targetSdk 33`; `AndroidManifest.xml:33-42,104-111` foreground services with types `dataSync` (SSE, Ping, WorkManager) and `connectedDevice` (`WebService`).

**Assessment.** Targeting API 34 requires `FOREGROUND_SERVICE_DATA_SYNC` / `FOREGROUND_SERVICE_CONNECTED_DEVICE` permissions; `connectedDevice` also has runtime prerequisites that a LAN HTTP server does not naturally meet. Targeting API 35 limits `dataSync` foreground services to about 6 hours per day and forbids starting them from `BOOT_COMPLETED`. Staying on 33 avoids these but keeps older platform behaviour and blocks Play distribution. The appliance is sideloaded, so this is a planning item, not an emergency.

**Direction.** Decide the FGS model (for example `specialUse` with justification for the HTTP server, `systemExempted` only if provisioned as device owner) in an ADR before the SDK bump.

### LIF-02 — Boot and background start (IMPORTANT)

**Where.** `receivers/BootReceiver.kt:12-16` → `OrchestratorService.start(context, autostart = true)`; `modules/orchestrator/OrchestratorService.kt:32` returns early unless `settings.autostart`; `:43-52` and `:54-62` swallow foreground-service and receiver start failures with a WARN log. `BootReceiver.kt:26` also reacts to `ACTION_SHUTDOWN` by starting services.

**Direction.** Appliance flavor forces autostart on, reports start failures through health (OBS-01), drops the `ACTION_SHUTDOWN` start, and relies on DEL-01/DEL-02 so a reboot never resends.

### OBS-01 — Limited health signals (IMPORTANT)

**Where.** `modules/health/HealthService.kt:15-31` aggregates `messages:failed` (last hour), connection checks and battery level/charging.

**Missing for an appliance.** SIM presence and registration, signal strength, queue depth and age of the oldest `Pending`, count of `Processed`/`Unknown` older than N minutes, last successful send, storage free, battery temperature, uptime and last boot, foreground-service and worker state, app version and upstream base SHA. Prometheus-style metrics would let existing monitoring scrape the appliance.

### Optional findings (summary)

- **DEL-04** `MessageStateTransitions.kt:34-48`: `Delivered → Failed` and `Cancelled → Sent/Delivered/Failed` are intentional upstream semantics (comment `:8-17`). Document them in the appliance API contract.
- **DEL-05** `MessagesService.kt:706`: fallback country `RU`. Make it a setting.
- **SEC-10** `modules/encryption/providers/BasePassphraseEncryptionProvider.kt:65,74,94`: AES-CBC without MAC and PBKDF2-HMAC-SHA1. Bound by upstream client compatibility; review the Hardened provider and document the threat model.
- **SEC-11** `app/build.gradle`: `minifyEnabled false`; `insecure`/`debugInsecure` use `network_security_config_insecure.xml` (cleartext for all hosts). Never ship them as appliance artifacts.
- **SEC-12** `LocalServerSettings.kt:63`: `MAX_JWT_TTL_SECONDS` = 365 days; refresh TTL up to the same. Lower the ceiling in the appliance flavor.
- **PRIV-03** `services/PushService.kt:30,49`, `modules/receiver/MmsReceiver.kt:90`: logcat output with payloads and sender.
- **CLD-04** `.github/workflows/pr-build.yml`, `build-apk.yml`: require `GOOGLE_SERVICES_JSON`, signing secrets and upstream S3; `pr-labels.yml` uses `pull_request_target`. GitHub API reports 0 workflow runs on the fork.
- `WebService.kt:228-230`: `onBind` is `TODO()`; harmless while the service is not exported.

## Positive controls observed

- Single state writer with per-message lock and transition table (`MessageStateService`, `PerMessageLock`), well unit-tested.
- In-process duplicate-send race (#476) fixed with `sendMutex` and state re-check, with a regression test.
- Client-supplied message id gives API idempotency: duplicate id → HTTP 409 (`routes/MessagesRoutes.kt:194,212`).
- JWT: issuer check, revocation lookup on every request, refresh-token rotation with replay detection, scope allowlist, refresh scope not requestable by clients.
- Webhooks: HTTPS required except `http://127.0.0.1` (`modules/webhooks/WebHooksService.kt:82-89`), HMAC-SHA256 signature with timestamp header.
- Device E2E keys kept in the Android Keystore.
- FileProvider and the internal foreground services are not exported.
