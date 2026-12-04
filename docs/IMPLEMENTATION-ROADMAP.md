# Implementation Roadmap — SMS Gateway Appliance

> **Current status:** this document retains the original baseline and planning scope. See [Project status and evidence register](PROJECT-STATUS.md) for updated work packages, evidence and transport decision gates.

Baseline: `d009031b0ef7cd34e7e058c1957c2019ea4db85c`. Finding IDs refer to
`docs/SECURITY-REVIEW.md`; requirement IDs to `docs/REQUIREMENTS-MATRIX.md`.

Principles: fix correctness before features; offer generic fixes upstream first;
keep every step reversible and behind green unit tests; report readiness per track.

**Scope update (2026-12-03):** [ADR-0003](adr/0003-mydevil-runtime.md) sets MyDevil as the preferred runtime host and narrows MVP operations to basic health and queue status. Mac mini is development/QA only. A custom dashboard, MCP, fleet and MMS expansion are not MVP. Verify the provider before deployment; see [MyDevil DEV](MYDEVIL-DEV.md).

## Sequence overview

| Release | Theme | Exit criterion |
|---|---|---|
| **R0** | Foundations (no functional change) | Fork CI runs unit tests and the build on every PR with placeholder config; requirements confirmed |
| **R1** | Delivery correctness and containment | No resend after crash/reboot (fault-injection tests green); exported/backup exposures closed |
| **R2** | Appliance flavor: security and cloud independence | `appliance` APK builds without google-services; outbound HTTPS/SSE to private backend, no phone-side listener; approved outbound destinations only (emulator capture) |
| **R3** | Operations and platform currency | Health/metrics complete; FGS model decided; SDK bump plan executed |
| **R4** | Field validation | Emulator soak + approved physical-device test plan executed; production-readiness review |

## Prioritised backlog

Effort: S ≤ 1 day, M 2–4 days, L 1–2 weeks (one engineer, including tests).
Upstream: **U** = offer upstream, **F** = fork-only, **U?** = discuss with maintainer.

### R0 — Foundations

| # | Item | Class | Effort | Upstream | Depends on |
|---|---|---|---|---|---|
| R0-1 | Confirm or correct derived requirements (REQUIREMENTS-MATRIX) with product owner | BLOCKER (scope) | S | F | — |
| R0-2 | Fork CI: unit tests + `assembleDebug` with generated placeholder `google-services.json`, JDK 17, no secrets; disable or guard upstream-only workflows (S3 upload, Discord, docs publish, `pull_request_target` labels) | IMPORTANT | S | F | — |
| R0-3 | Dependency locking + OSV/Dependabot scan job | IMPORTANT | S | U? | R0-2 |
| R0-4 | ADR-001: fork strategy (thin fork + `appliance` flavor) and Room schema-version numbering | IMPORTANT | S | F | — |
| R0-5 | Emulator test harness for instrumented tests (existing workflow adapted, no secrets) | IMPORTANT | M | F | R0-2 |

### R1 — Delivery correctness and containment

| # | Item | Finding | Class | Effort | Upstream |
|---|---|---|---|---|---|
| R1-1 | Add `Dispatching` (internal) and `Unknown` (public) states, transitions, migration, API docs | DEL-02 | BLOCKER | M | U |
| R1-2 | Persist dispatch marker before `SmsManager`/`MmsSender`; startup reconciliation `Dispatching → Unknown`; no auto-resend | DEL-01 | BLOCKER | M | U |
| R1-3 | Fault-injection unit tests: throw/kill between dispatch and persist for SMS, multipart, data, MMS; reboot simulation | DEL-01 | BLOCKER | M | U |
| R1-4 | Periodic reconciliation `Processed` older than window → `Unknown`; setting for window | DEL-02 | BLOCKER | S | U |
| R1-5 | Persistent emergency stop honoured by all send paths after process death and reboot; sending limits independent of priority | — | BLOCKER (product) | M | U? |
| R1-6 | `receivers.EventsReceiver` → `exported="false"`; emulator test that callbacks still arrive | SEC-01 | IMPORTANT | S | U |
| R1-7 | `BROADCAST_SMS` permission on `MessagesReceiver` (manifest + dynamic) | SEC-02 | IMPORTANT | S | U |
| R1-8 | Appliance manifest overlay: `allowBackup="false"` + `dataExtractionRules` excluding all | SEC-06 | BLOCKER | S | F (rules U?) |
| R1-9 | Per-part sent/delivery tracking and aggregation | DEL-03 | IMPORTANT | M | U |

**No reliable operator-side containment exists before R1 lands.** Turning `autostart`
off does not help: it only gates `OrchestratorService.start()`, while the persisted
WorkManager job (`SendMessagesWorker`) resumes on its own after process death or reboot
and calls `sendPendingMessages()` without checking that setting. The ambiguous recipient
is also still `Pending` (not `Processed`), so it is indistinguishable from a message that
was never sent. Until R1-1…R1-3 are merged and verified, the appliance must not carry
traffic where a duplicate SMS is unacceptable, and client systems must treat any message
that was `Pending` or `Processed` at the time of an app crash or restart as possibly sent.
R1-2 is therefore the first code change of Phase 2.

### R2 — Appliance flavor: security and cloud independence

| # | Item | Finding | Class | Effort | Upstream |
|---|---|---|---|---|---|
| R2-1 | `appliance`/`upstream` product flavors; google-services plugin + Firebase only in `upstream`; `PushTransport` seam with no-op | CLD-01 | IMPORTANT | M | F (seam U?) |
| R2-2 | Disable FCM auto-init unless cloud mode on; skip public-IP lookup when cloud off; verify with emulator network capture | CLD-02, CLD-03 | IMPORTANT | S | U |
| R2-3 | Transport per ADR-0001 (device-initiated HTTPS to a self-hosted backend); local API disabled in the appliance flavor | SEC-03 | BLOCKER¹ | M | F |
| R2-4 | Basic auth limited to `/auth/token` in appliance; ≥128-bit generated password; constant-time compare; per-IP backoff; failed-login log | SEC-04 | IMPORTANT | M | U |
| R2-5 | Keystore-wrapped secrets for password, JWT secret, passphrase, signing key, private token + migration | SEC-05 | IMPORTANT | M | U |
| R2-6 | Appliance network security config: system anchors only; upstream CA scoped to its domain or removed; per-webhook custom CA | SEC-07 | IMPORTANT | S | F |
| R2-7 | Generic 500 body with correlation id; split `/health/live` (public) from detailed `/health` (auth) | SEC-08 | IMPORTANT | S | U |
| R2-8 | Toolchain upgrade: Gradle 8.x current, AGP 8.x, Kotlin 1.9/2.x, KSP; then Ktor 2.3.x → Netty 4.1 current; java-jwt 4.x → jackson current; okhttp/okio; remove duplicate `preference-ktx` | SEC-09 | IMPORTANT | L | U |
| R2-9 | Log policy: minimum persisted level (appliance INFO), phone redaction, no PDUs/bodies; remove sensitive `Log.d` | PRIV-01, PRIV-03 | IMPORTANT | M | U |
| R2-10 | Appliance retention defaults (logs, outgoing, inbox) | PRIV-02 | IMPORTANT | S | F |
| R2-11 | Lower JWT TTL ceiling in appliance | SEC-12 | OPTIONAL | S | F |

¹ BLOCKER for any non-loopback exposure (see SECURITY-REVIEW).

### R3 — Operations and platform currency

| # | Item | Finding | Class | Effort | Upstream |
|---|---|---|---|---|---|
| R3-1 | Extended health checks (SIM, registration, signal, queue depth, oldest pending, stale Processed/Unknown, storage, temperature, uptime, FGS/worker state, version + upstream base SHA) | OBS-01 | IMPORTANT | M | U |
| R3-2 | `/metrics` Prometheus endpoint (auth) | OBS-01 | IMPORTANT | M | U? |
| R3-3 | ADR-002: foreground-service model for targetSdk 34/35 (types, permissions, boot start, `dataSync` limits); then SDK bump | LIF-01 | IMPORTANT | M | U |
| R3-4 | Appliance boot policy: forced autostart, FGS start failures surfaced in health, drop `ACTION_SHUTDOWN` start | LIF-02 | IMPORTANT | S | F/U |
| R3-5 | Release pipeline: fork signing key outside repo, SBOM, OSV report, SHA-256, release notes with upstream base SHA | SEC-11 | IMPORTANT | M | F |
| R3-6 | Configurable default country instead of `RU` | DEL-05 | OPTIONAL | S | U |
| R3-7 | Document state semantics (`Delivered → Failed`, `Cancelled → …`, `Unknown`) in API contract | DEL-04 | OPTIONAL | S | U |
| R3-8 | Passphrase E2E threat-model review (CBC without MAC, PBKDF2-SHA1) | SEC-10 | OPTIONAL | S | U? |

### R4 — Field validation (each step needs owner approval)

| # | Item | Class |
|---|---|---|
| R4-1 | Emulator soak: 72 h with synthetic load to emulator SMS sink, forced process kills and reboots; assert zero duplicates | BLOCKER for production |
| R4-2 | Physical-device test plan (named device, test SIM, synthetic recipients the owner controls, spend cap) — written approval required by AGENTS.md §3 | BLOCKER for production |
| R4-3 | External security test of local API (TLS config, auth, fuzzing) | IMPORTANT |
| R4-4 | Production readiness review against confirmed requirements | BLOCKER for production |

## Immediate vs. long-term

| Immediate (next 2 sprints) | Long-term |
|---|---|
| R0-1…R0-5, R1-1…R1-8 | Self-hosted backend hardening, metrics, SDK 35, field validation, possible core-library extraction (ARCHITECTURE option C) if flavor seams grow |

Out of the initial MVP (product decision, 2026-12-03): MMS, multi-device failover, MCP,
external business integrations, any automated retry of ambiguous transmissions. Existing
upstream MMS code stays as is; no new MMS work.

## Risks to the plan

| Risk | Effect | Mitigation |
|---|---|---|
| Upstream declines state-model changes | Fork diverges in the hottest file | Make `Unknown` additive and flag-gated; keep fork patch small |
| Upstream clients reject unknown enum value | Client breakage | Check client SDKs in R1-1; gate behind API flag if needed |
| Ktor/Netty upgrade breaks Android runtime (Netty on ART) | Build or runtime failures | Upgrade in small steps; emulator tests (R0-5) before merge |
| Self-hosted backend unavailable (hosting or network outage) | No sending; queue builds up on the backend | Health monitoring of backend and device; documented manual fallback; no retries of ambiguous sends |
| No runtime test path until R4 | Unverified claims | Keep readiness tracks separate; no "ready" label without evidence |
