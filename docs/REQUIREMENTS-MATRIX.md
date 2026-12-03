# Requirements Matrix — SMS Gateway Appliance vs. baseline

Baseline: `d009031b0ef7cd34e7e058c1957c2019ea4db85c`.

> **Assumption.** No formal requirements document for the appliance exists in the
> repository or in the Phase 1 brief. The requirements below are **derived** from the
> stated objective ("dedicated self-hosted Android SMS gateway appliance while preserving
> upstream compatibility") and from the twelve audit areas in the brief. They must be
> confirmed or corrected by the product owner before Phase 2 scope is fixed.

Status legend: **Met** — present and adequate. **Partial** — present with gaps.
**Gap** — absent or contradicted. **Unverified** — needs runtime evidence.

## 1. Functional

| ID | Requirement (derived) | Status | Evidence | Gap → finding / roadmap |
|---|---|---|---|---|
| F-01 | Send SMS (text) via local REST API | Met | `routes/MessagesRoutes.kt`, `MessagesService.sendSMS` | — |
| F-02 | Send data SMS and MMS | Met | `MessageContent.Data/Mms`, `MmsSender` | — |
| F-03 | Multi-SIM selection | Met | `selectSimNumber`, `SimSelectionMode` | — |
| F-04 | Receive SMS/MMS and forward via webhook | Met | `ReceiverService`, `WebHooksService` | Hardening SEC-02 |
| F-05 | Message status query and status webhooks | Partial | `GET /messages/{id}`, `MessageStateChangedEvent` | No `Unknown`; multipart accuracy (DEL-02, DEL-03) |
| F-06 | Scheduling, priority, TTL, rate limits, work hours | Met | `SendParams`, `MessagesSettings` | — |
| F-07 | Idempotent submission | Met | Client `id` → 409 on duplicate (`MessagesRoutes.kt:194,212`) | Document as contract |
| F-08 | Cancel pending message | Met | `DELETE` route, `MessageStateService` strict reject | — |
| F-09 | Operate fully without upstream cloud | Gap | Build needs google-services; FCM auto-init; public-IP lookup via cloud | CLD-01/02/03 → R2 |
| F-10 | Upstream API compatibility preserved | Met (baseline) | Fork = upstream | Keep through flavors (ARCHITECTURE §3) |

## 2. Reliability

| ID | Requirement (derived) | Status | Evidence | Gap |
|---|---|---|---|---|
| R-01 | No duplicate send after crash, restart or reboot (at-most-once default) | **Gap** | Dispatch before persist (`MessagesService.kt:619-626`, `:479/488`) | DEL-01 → R1 |
| R-02 | Explicit `Unknown` outcome when the result cannot be determined | **Gap** | `ProcessingState.kt:3-10` | DEL-02 → R1 |
| R-03 | No duplicate send from concurrent workers in one process | Met | `sendMutex` + re-check, `MessagesServiceSendRaceTest` | — |
| R-04 | Automatic recovery after reboot | Partial / Unverified | `BootReceiver` → Orchestrator, gated by `autostart` | LIF-02 → R2; emulator test |
| R-05 | Survive Doze / battery optimisation | Unverified | Battery-optimisation prompt, wakelocks, expedited work | Emulator + device soak test (R4) |
| R-06 | Correct per-part status for long SMS | Gap | Shared `PendingIntent` for all parts | DEL-03 → R1 |
| R-07 | Bounded storage growth | Gap | No default retention | PRIV-02 → R2 |
| R-08 | Platform currency without FGS breakage | Partial | targetSdk 33 | LIF-01 → R3 |

## 3. Security

| ID | Requirement (derived) | Status | Evidence | Gap |
|---|---|---|---|---|
| S-01 | Encrypted local API transport | **Gap** | HTTP only, `WebService.kt:73-78` | SEC-03 → R2 |
| S-02 | Least-privilege API credentials (scoped tokens) | Partial | JWT scopes good; Basic = superuser | SEC-04 → R2 |
| S-03 | Brute-force protection and auth audit | Gap | None | SEC-04 → R2 |
| S-04 | Secrets protected at rest | Partial | Device E2E keys in Keystore; other secrets plaintext | SEC-05 → R2 |
| S-05 | No secrets or messages in backups | **Gap** | `allowBackup="true"` | SEC-06 → R1 |
| S-06 | No component spoofable by other apps | Gap | `EventsReceiver` exported, `MessagesReceiver` no permission | SEC-01/02 → R1 |
| S-07 | Outbound TLS trusts only intended anchors | Gap | User CAs + upstream root for all domains | SEC-07 → R2 |
| S-08 | No known-vulnerable network-facing dependencies | Gap | Netty 4.1.86, jackson 2.13.4 | SEC-09 → R2 |
| S-09 | Signed webhooks over HTTPS | Met | HMAC + timestamp, HTTPS enforced | — |
| S-10 | Minimal unauthenticated surface | Partial | `/health` detailed and public; error messages leaked | SEC-08 → R2 |

## 4. Privacy and data

| ID | Requirement (derived) | Status | Evidence | Gap |
|---|---|---|---|---|
| P-01 | Phone numbers and bodies not in logs | Gap | DEBUG persisted with `id|phone`, PDUs | PRIV-01 → R2 |
| P-02 | Configurable retention with safe defaults | Partial | Settings exist, default = keep forever | PRIV-02 → R2 |
| P-03 | No data sent to third parties when cloud mode is off | Gap / Unverified | FCM auto-init, public-IP lookup | CLD-02/03 → R2 |

## 5. Operations and observability

| ID | Requirement (derived) | Status | Evidence | Gap |
|---|---|---|---|---|
| O-01 | Health endpoint suitable for monitoring | Partial | Failed count, connectivity, battery | OBS-01 → R3 |
| O-02 | Metrics export | Gap | None | R3 |
| O-03 | Device telemetry: SIM, signal, storage, temperature, queue age | Gap | None | OBS-01 → R3 |
| O-04 | Remote configuration via API | Met | `/settings` GET/PATCH (secrets not exported) | Restrict secret writes to `settings:write` + audit |
| O-05 | Reproducible, fork-owned CI | Gap | Workflows need upstream secrets; 0 runs on fork | CLD-04 → R0 |
| O-06 | Reproducible build without production config | Partial | Works with placeholder `google-services.json` | CLD-01 → R2 |

## 6. Coverage summary

| Category | Met | Partial | Gap | Unverified |
|---|---|---|---|---|
| Functional (10) | 8 | 1 | 1 | 0 |
| Reliability (8) | 1 | 2 | 4 | 1 |
| Security (10) | 1 | 3 | 6 | 0 |
| Privacy (3) | 0 | 1 | 2 | (P-03 also unverified) |
| Operations (6) | 1 | 2 | 3 | 0 |

Reading: the functional core is ready; the appliance-specific quality attributes
(reliability under failure, security, cloud independence, observability) are not.
