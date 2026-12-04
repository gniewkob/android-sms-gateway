# Fork changelog (gniewkob/android-sms-gateway)

Changes made by this fork on top of upstream `capcom6/android-sms-gateway`. Upstream's own
`CHANGELOG.md` is left untouched to keep upstream merges conflict-free. Every modified
upstream file also carries an in-file Apache 2.0 §4(b) notice.

## Unreleased

### Supervisor resilience fixtures
- Recheck STOP and deadline after artifact validation; extract locked lifecycle-log context. Add synthetic readiness-loss, prelaunch STOP/deadline, log rotation/symlink and inherited-lock tests. Actual orphan recovery remains a separate runtime gate.

### Bounded backend supervision
- Add a Python standard-library DEV supervisor with artifact digest checks, loopback readiness/liveness, cooperative locking, bounded restart budget and sanitized rotating lifecycle logs. Add synthetic process fixtures. No host configuration, deployment or permanent supervision changes.

### Appliance outbound transport
- Enforce the approved HTTPS origin and supported mobile API paths at REST and SSE request boundaries. Disable ancillary ping and device webhook scheduling/execution in the appliance profile, including previously scheduled work. Upstream profile remains unchanged. Runtime network evidence pending.

### Appliance operator setup UI
- Appliance-only local setup screen with redacted credential state, system connectivity and worker indicators, cloud message counts, and persistent STOP assertion. No registration, activation or STOP release on this screen. Upstream navigation unchanged. Android runtime validation pending.

### Appliance gateway credential storage
- Protect device registration records and private registration tokens with a host-scoped Android Keystore AES-GCM key. Appliance requires API 23; upstream stays on API 21. No plaintext fallback or automatic legacy credential migration. JVM and emulator fixtures added; runtime acceptance pending.

### Appliance dependency isolation
- Move local HTTP server implementation and authentication routes into upstream-only sources; preserve the shared domain mapping and tests. Appliance keeps an inert manifest-disabled service facade. Select the patched Okio 3.4.0 candidate for appliance builds and gate against local server dependency reintroduction. Compatibility and resolved dependencies require QA.

### Android appliance transport
- Scope REST and event-stream destinations and registration credentials to an independently selected build host; force SSE, disable redirects, use system trust anchors only, and disable the local HTTP service and public-address lookup in appliance builds. Add profile fixtures. Runtime and broader outbound-policy acceptance remain pending.

### Appliance security foundations (Phase 2C)
- Add explicit `-Pappliance=true` build profile with separated registration implementation and no Firebase runtime dependencies. Transport policy and runtime acceptance are subsequent work.
- Apply receiver access policy consistently across manifest and runtime registration. Use the existing explicit callback intents with a manifest-only receiver; runtime compatibility remains to be verified.
- Disable Android app backup and configure explicit storage exclusions for cloud backup and device transfer. This applies to every fork build variant. Existing backup copies are not removed; runtime verification remains required.

### Emergency stop and limits (Phase 2B, increment 2)
- Persistent `messages.emergency_stop` setting: halts all hand-offs, survives process
  death and reboot, shown in `/health`; releasing it resumes sending without a restart.
- Coordinate settings-triggered worker wake-ups with delayed scheduling; retain the existing in-flight dispatch guard.
- Sending limit applies regardless of priority, counts hand-offs per recipient and is
  checked before every recipient.

### Delivery reliability (Phase 2B, increment 1)
- Durable dispatch tracking: a `Dispatching` state is committed before every hand-off to the
  Android SMS transport (SMS text, multipart, data SMS and MMS).
- New `Unknown` state for ambiguous outcomes (interrupted dispatch, or no send confirmation
  within 30 minutes). Never resent automatically; late callbacks may still resolve it.
- Recovery runs at the start of every send-worker pass and never resets a recipient to
  `Pending`.
- An exception after some recipients were dispatched only fails the recipients that were
  never dispatched.
- Compatibility: fork-only states are reported as `Processed` to the upstream server and,
  by default, on the local API; `?extendedStates=true` exposes `Unknown` locally.
- Room schema unchanged (version 25); emulator schema test added.

### Private endpoint policy foundation
- Add a pure private endpoint validation policy and synthetic regression tests; runtime integration remains pending.
- Align the private endpoint validator with the selected backend's default `/api/mobile/v1` prefix; add regression coverage for the former path.
- Prepare a local-only, pinned FreeBSD amd64 backend build with checksum evidence; no service startup or deployment.

### REST/SSE contract fixtures
- Add local JVM loopback fixtures for read-only REST status/empty queue decoding and actual OkHttp SSE parsing with explicit re-open. No production transport changes; real integration and automatic reconnect remain unverified.

- Repair Android JVM test compilation by replacing the JDK HTTP server fixture with test-only MockWebServer aligned to OkHttp 4.10.0. Preserve all eight cases and loopback restrictions.

### Ktor maintenance candidate
- Align all Ktor modules to 2.3.13 and coroutine modules to 1.7.1. Retain the current Kotlin/KSP, AGP, Gradle and Room versions for the first compatibility gate. Full resolved dependency scans, both profile builds/tests and runtime compatibility remain pending. No schema or application source changes.

- Resolve the upstream-only Guava/ListenableFuture capability conflict by selecting the existing full Guava provider, as documented for Guava 32.1.x. No forced version, global exclusion, or appliance dependency change. Verify resolved graphs, duplicate-class checks, compilation, tests and OSV before merge.

- After observed metadata 1.9 incompatibility in Okio 3.7.0 and Kotlin stdlib 1.9.21, align Kotlin plugin to 1.9.21 and KSP to 1.9.21-1.0.16. Retain Gradle, AGP, Room and schema versions; no metadata-check bypass. Kotlin's published full compatibility range ends at AGP 8.1.0 for this plugin series; current AGP 8.1.2 requires actual QA. The upstream-only dependency scan still has advisories; no security clearance is implied.

### Appliance work-hours policy
- Apply configured work hours independently of priority in the appliance profile. Recheck the window when the worker resumes, after acquiring the send mutex, and at the existing dispatch gate. Preserve upstream priority behaviour. Clock-boundary tests use fixed UTC calendars and a synthetic dispatcher; no transport invocation, persistent data, or schema changes. The existing disabled/equal-start-and-end semantics are unchanged. WorkManager scheduling and a clock boundary between the final gate and transport hand-off remain runtime-unverified; no atomicity claim.

### Segment budget policy (foundation only)
- Add a pure rolling-window budget decision model and nine synthetic tests. Account in segments multiplied by recipients; retain ambiguous reservations until expiry; reject invalid inputs and future-dated history; guard arithmetic against overflow. No runtime wiring, new settings, schema, transport, or dependency changes. Accepted decisions are not persisted reservations. Future integration requires independent durable history, atomic reservation before side effects, retention across policy changes, fail-closed storage handling, and recovery tests. No operational quota or production-readiness claim.

### Transport-neutral reservation experiment
- Add an isolated Python/SQLite test fixture for durable budget reservation semantics and a transport decision gate. No application runtime, Android schema, provider, or dispatch changes. The fixture is not a production ledger. Operational transport remains unapproved; defer further transport-specific work.
