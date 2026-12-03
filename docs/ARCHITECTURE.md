# Architecture — current baseline and appliance target

Baseline: `d009031b0ef7cd34e7e058c1957c2019ea4db85c`. Paths are relative to
`app/src/main/java/me/capcom/smsgateway/` unless stated otherwise.

## 1. Current architecture (as built)

Single Android application module (`:app`), Kotlin, Koin DI, Room (schema v25),
WorkManager, Ktor server (Netty) and Ktor/OkHttp clients. Feature code lives in
`modules/<feature>/` with a Koin `Module.kt` each; `App.kt` wires them.

```
                ┌──────────────── Android app process ────────────────────────────┐
 LAN client ──► │ WebService (Ktor/Netty, HTTP :8080, Basic + JWT)                │
                │   routes/: messages, inbox, webhooks, device, settings, logs,   │
                │            auth, docs, /health (no auth)                        │
 Upstream  ◄──► │ GatewayService (cloud mode): FCM PushService, SSE service,      │
 cloud + FCM    │   Pull/Registration/SendState/Settings/Webhooks workers         │
                │                                                                 │
                │ MessagesService ──► SendMessagesWorker ──► SmsManager / MmsSender│──► radio
                │      │                                          ▲               │
                │      ▼                                          │ PendingIntent │
                │ MessageStateService (per-message lock, transition table)        │
                │      │                       receivers/EventsReceiver ◄─────────│◄── SENT/DELIVERED
                │      ▼                                                          │
                │ Room DB: message, messagerecipient, messagestate, tokens,       │
                │          incoming, webhook queue, logs, device keys             │
                │ EventBus ──► WebHooksService (queue + HMAC signing) ───────────►│──► operator webhooks
                │ ReceiverService ◄── MessagesReceiver / MmsReceiver / observers  │◄── inbound SMS/MMS
                │ Orchestrator (start/stop all), BootReceiver, Health, Logs       │
                └─────────────────────────────────────────────────────────────────┘
 Settings: default SharedPreferences (plaintext), prefix per module.
```

### 1.1 Outbound message lifecycle

1. `POST /messages` → `PostMessageRequest.validate()` → `MessagesService.enqueueMessage()`
   inserts `message` + `messagerecipient` rows (`Pending`) and schedules
   `SendMessagesWorker` (unique work, KEEP/REPLACE).
2. Worker loop `sendPendingMessages()` takes the next `Pending` message (LIFO or FIFO,
   priority first), applies rate limit, work hours and random delay.
3. Under `sendMutex`, re-checks the state, then per recipient: build `PendingIntent`s →
   **`SmsManager.send*()`** → **then** `transitionRecipient(Processed)`.
4. `EventsReceiver` gets `ACTION_SENT` / `ACTION_DELIVERED` → `Sent` / `Delivered` /
   `Failed` via `MessageStateService`, which emits `MessageStateChangedEvent` → webhooks.

States: `Pending → Processed → Sent → Delivered`, any → `Failed` (terminal),
`Pending → Cancelled` (Cancelled can still move to Sent/Delivered/Failed).

### 1.2 Process and lifecycle model

| Component | Type | Notes |
|---|---|---|
| `WebService` | Foreground service, type `connectedDevice` | Holds partial wakelock + high-perf Wi-Fi lock for its whole lifetime |
| `SSEForegroundService`, `PingForegroundService` | Foreground services, type `dataSync` | Cloud/ping modes only |
| `SendMessagesWorker` | WorkManager, expedited when immediate | Linear backoff; REPLACE on start/boot |
| `BootReceiver` | Manifest receiver | Restarts everything if `autostart` is set |
| Webhook, log, inbox workers | WorkManager | Periodic or event-driven |

### 1.3 External dependencies at runtime

| Dependency | When | Can be off? |
|---|---|---|
| Firebase Messaging / Installations | SDK linked always; auto-init default | Not in baseline (CLD-01/02) |
| Upstream cloud `api.sms-gate.app` | Cloud mode; **also** public-IP lookup at local-server start | Partly (CLD-03) |
| Operator webhooks | When configured | Yes |

## 2. Fit against the appliance goal

The baseline is a good base: clear module boundaries, a single state writer, an
idempotent submit API, signed webhooks and good unit-test coverage of the state machine.
The gaps are concentrated in four places: **delivery semantics under crashes**, **transport
and secret protection**, **cloud coupling at build and run time**, and **appliance-grade
observability**. None of them requires a rewrite.

## 3. Recommendation

**Keep a thin fork of the upstream app; add an `appliance` product flavor; fix
cross-cutting correctness issues upstream-first.**

| Option | Description | Assessment |
|---|---|---|
| A. Thin fork + `appliance` flavor (**recommended**) | Upstream code stays the trunk. Appliance differences live in `src/appliance/` (manifest overlay, no-op push service, defaults), Gradle flavor config and a small number of seams in shared code. Correctness fixes (DEL-01/02/03, SEC-01/02) go upstream as PRs. | Lowest merge cost, keeps upstream clients and API, reversible. Needs discipline about where changes land. |
| B. Hard fork | Remove cloud, refactor freely. | Fast at first, then every upstream fix becomes a manual port. Not justified by the findings. |
| C. New app reusing modules | Extract messaging core into a library, build a new appliance shell. | Cleanest long-term separation but large up-front cost and a second codebase to maintain. Reconsider only if Option A's seams become unmanageable. |

### 3.1 Flavor layout (Option A)

```
productFlavors (dimension "distribution")
  upstream   – current behaviour, google-services plugin, Firebase, cloud mode
  appliance  – no google-services plugin, no Firebase dependency, cloud mode compiled out
               or disabled, allowBackup=false + dataExtractionRules, receivers locked down,
               system-only trust anchors, appliance defaults (retention, log level, autostart)
```

The google-services plugin must be applied only to the `upstream` flavor (plugin
configuration per variant, or a conditional apply). Firebase types used in shared code
(`services/PushService.kt`, `GatewayService`) need an interface seam
(`PushTransport`) with a Firebase implementation in `src/upstream/` and a no-op in
`src/appliance/`.

## 4. Target delivery semantics

```
Pending ──► Dispatching ──► Processed ──► Sent ──► Delivered
   │            │               │           │
   │            └── (restart) ──┴── (timeout/reboot) ──► Unknown ──(explicit retry policy)──► Pending
   └──► Cancelled                any ──► Failed (terminal)
```

1. **Dispatching** (internal, persisted): written and committed in the same transaction
   that records the attempt (`attempt_id`, `started_at`, SIM slot, parts count) **before**
   `SmsManager` is called.
2. **Processed**: written after `SmsManager` returns without throwing.
3. **Unknown** (new, exposed on the API and in webhooks): set by a reconciliation step at
   startup for `Dispatching` rows and by a periodic worker for `Processed` rows older than
   a configurable window (default proposal: 10 minutes). Never resent automatically.
4. **Retry from Unknown** only when the message was submitted with an explicit opt-in
   (`retryOnUnknown: true`) or by an operator/API action. Default: at-most-once.
5. **Multipart**: per-part callbacks; recipient becomes `Sent` when all parts report OK,
   `Failed` when any part fails, `Unknown` on timeout.
6. API compatibility: `Unknown` is additive. Before release, check that the upstream client
   libraries tolerate an unknown enum value; if not, gate it behind a request flag or API
   version header.

## 5. Local API transport options

| Option | Pros | Cons | Fit |
|---|---|---|---|
| T1. TLS in Ktor (`sslConnector`) with a key generated in Android Keystore, self-signed cert, fingerprint shown in UI and on `/device` for pinning | No extra hardware; end-to-end | Keystore-to-Netty key bridging needs care; clients must pin | **Preferred default** |
| T2. Bind to `127.0.0.1` + TLS-terminating reverse proxy elsewhere (USB/ADB reverse, VPN sidecar) | Simple app change | Extra moving parts; proxy on Android is non-trivial | For lab or tethered setups |
| T3. mTLS for machine clients on top of T1 | Strong client identity, removes Basic | Certificate lifecycle to run | Phase 3+ for production fleets |
| T4. WireGuard/VPN-only network, HTTP inside | No app change | Security depends on network discipline | Compensating control only |

In every option: configurable bind address, Basic auth restricted to token minting,
constant-time compare, failed-login backoff.

## 6. Observability target

- `/health/live` (no auth): `{status}` only.
- `/health` (auth, scope `devices:list` or new `health:read`): current checks plus SIM and
  registration state, signal, queue depth, oldest-pending age, stale `Processed`/`Unknown`
  count, last successful send, storage, battery temperature, uptime/last boot,
  foreground-service and worker state, app version and upstream base SHA.
- `/metrics` (auth, optional): Prometheus text format of the same values.
- Log policy: minimum persisted level configurable (appliance default INFO), phone
  numbers redacted, no bodies or PDUs, default retention set.

## 7. Seams and upstream-merge hot spots

| File | Why it changes | Mitigation |
|---|---|---|
| `modules/messages/MessagesService.kt` | DEL-01/03 | Upstream PR; keep the fork diff minimal |
| `domain/ProcessingState.kt`, `MessageStateTransitions.kt`, DAO + migration | DEL-02 | Upstream PR; agree schema version numbering |
| `AndroidManifest.xml` | SEC-01/02/06, FGS types | `src/appliance/AndroidManifest.xml` overlay with `tools:replace` / `tools:node` |
| `app/build.gradle`, `build.gradle` | Flavors, conditional google-services, dependency upgrades | One fork-owned block; dependency upgrades upstream-first |
| `modules/localserver/WebService.kt` | TLS, bind address, error bodies | Extract server configuration into a provider class |
| `res/xml/network_security_config.xml` | SEC-07 | Flavor-specific resource |
