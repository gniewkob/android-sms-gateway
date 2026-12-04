# Project status and evidence register

Snapshot: 2026-12-04. Reviewed master: `408a62f2d2bf889c603358239888df7907f07517`.
This is a work-package view of the [original roadmap](IMPLEMENTATION-ROADMAP.md)
and [baseline requirements](REQUIREMENTS-MATRIX.md), not a replacement for them.

## Goal and scope

A small, secure, reliable transactional SMS gateway for authorized applications.
MyDevil is the preferred runtime host; Mac mini is DEV/QA only.
Android/SIM and an approved internet SMS API are alternative transport routes.
The latter requires a separate integration; the current APK is not a generic API adapter.
Keep authorization, queueing, cost control, privacy, audit, STOP and uncertain-outcome
handling as common acceptance requirements. No bulk campaigns, new MMS work,
fleet management or custom dashboard in this MVP.

Both transport routes remain operationally unapproved. No live messaging,
real recipients, device activation, provider credentials or production changes.
See [transport readiness](TRANSPORT-READINESS.md).

## Work packages

DONE means completed only in the explicitly described scope, not production accepted.
PARTIAL means implementation or evidence is incomplete. PENDING means external
decision required. TODO means the defined work package is not yet complete.
Eight DONE, seven PARTIAL, one PENDING, four TODO at this snapshot.
These counts are not effort-weighted or a production-readiness percentage.

| ID | Package | Status | Evidence / remaining acceptance |
|---|---|---|---|
| 01 | Audit, architecture and requirements (R0-1/4) | DONE | Baseline audit, requirements, ADRs; transport decision remains separately tracked. |
| 02 | Local release gate and OSV (R0-2/3/5) | DONE | PR #6 and subsequent local gates; local QA scope only; hosted CI and dependency locking are not certified complete. |
| 03 | Dependency maintenance (R2-8) | DONE | PR #25/#26, exact candidate unit/build/emulator QA; limited maintenance scope, not full original toolchain upgrade. |
| 04 | Dispatch/recovery (R1-1–4/9) | PARTIAL | PR #4 and subsequent regression gates; full lifecycle, multipart callback aggregation and field behavior unverified. |
| 05 | Backup and receiver hardening (R1-6–8) | DONE | PR #8/#9 source/build checks; full callback/backup runtime acceptance not claimed. |
| 06 | Emergency STOP and work hours (R1-5) | PARTIAL | PR #5/#7/#19/#27, scoped JVM/emulator tests; full lifecycle and atomic dispatch boundary unverified. |
| 07 | Appliance dependency isolation (R2-1/2) | DONE | PR #10/#17/#20; Firebase/local server dependencies absent in Appliance build; network capture separate. |
| 08 | Private HTTPS/outbound policy (R2-3/6) | PARTIAL | PR #12/#14/#16/#20; controlled configuration and tests; complete network evidence pending. |
| 09 | Keystore token storage (R2-5) | DONE | PR #18 and #25 emulator fixture; token-storage scope only, not all upstream secrets. |
| 10 | Segment budget policy and fixture | DONE | PR #28/#29: model gates PASS and independent SQLite fixture PASS; not operational enforcement. |
| 11 | Durable operational budget control | TODO | No approved runtime ledger or integration. |
| 12 | Privacy and retention (R2-9/10) | PARTIAL | Source review and existing controls; shared privacy acceptance contract merged in PR #30; P1/P2 reference fixture PASS (PR #31); P3/P4 reference fixture PASS (PR #32); P5 reference fixture PASS (PR #33); P6 and operational enforcement pending. |
| 13 | MyDevil build and DEV smoke | DONE | Pinned appliance backend, local/TLS probe, isolated schema migration and bounded DEV smoke reported PASS; not sustained deployment. |
| 14 | Supervisor/recovery (R3-4) | PARTIAL | PR #21/#22 synthetic macOS/FreeBSD tests; actual sustained backend runtime unverified. |
| 15 | REST/SSE integration | PARTIAL | PR #23/#24/#25 synthetic fixtures PASS; end-to-end contract and reconnect not established. |
| 16 | Health/monitoring (R3-1/2) | PARTIAL | Basic health and operator UI; minimal monitoring reference fixture 10/10 PASS (isolated Python, verified file blob); pinned backend source mapping completed; runtime signal integration and operational acceptance pending. See [gap analysis](BACKEND-MONITORING-GAP.md). See [monitoring acceptance](MONITORING-ACCEPTANCE.md). |
| 17 | Transport selection/authorization | PENDING | Intended-use and contractual/compliance assessment; no route approved. |
| 18 | Approved transport integration | TODO | Depends on 17 and shared controls; deferred. |
| 19 | Network and stability acceptance (R4-1–3) | TODO | No full capture, soak or field acceptance. |
| 20 | Release and production review (R3-5/R4-4) | TODO | No signed release or operational authorization. |

Original roadmap items outside the narrowed MVP or still open (including broader
upstream auth/security maintenance, SDK/FGS upgrade, full metrics, country
normalization and encryption review) are not implicitly closed by this aggregation.

## Current evidence

- PR #26: tested maintenance candidate `272fa5bd07de99f9ac8009fa522331c98f8a1977`
  integrated without file differences; both local gates PASS; 4 emulator tests started,
  build successful, exit 0. Individual instrumentation XML outcomes not supplied.
- PR #27: exact candidate `e49d9028ca78522cea76df881c9bc625539a35a2`
  both local gates PASS; master tree equivalent at merge.
- PR #28: exact candidate `29bb1ed9d0fbabdcde05cbd707421983823ec261`
  both local gates PASS; Appliance 0 and upstream 10 affected runtime coordinates
  in OSV report-only scan. Not a security clearance. Individual suite counts not supplied.
- PR #29: exact candidate `0f1d7712d94682cb1ad84eac6f64699f67887929`
  owner reported fixture PASS; individual test output not supplied. Merged tree
  verified equivalent at reviewed master.
- PR #31: exact candidate `b7d000dd4ef50bb8854382e5a42a2efbc82fb1ff`
  owner reported privacy fixture PASS; individual test output not supplied. Merged tree
  verified equivalent at reviewed master.
- PR #32: exact candidate `4126b326b8f4f3b87a36f62b638a8d1e60de60b2`
  owner reported retention fixture PASS; individual test output not supplied. Merged tree
  verified equivalent at reviewed master.
- PR #33: exact candidate `d7f06566692fac551512428966456827a6e8ae69`
  owner reported access/export fixture PASS; individual test output not supplied. Merged tree
  verified equivalent at reviewed master.
- PR #34: exact candidate `b83a33e061e6e9d336e240f8408767453892a26f`
  owner reported monitoring fixture PASS; individual local test output not supplied.
  Merged tree verified equivalent at reviewed master. No runtime changes.
- Monitoring gap analysis: pinned Go source and fork supervisor/overlay reviewed;
  documentation-only scope. No new runtime tests or deployment.
- CI, full runtime integration, signed release, field/production acceptance remain open.

## Current action

Continue transport-neutral acceptance preparation only. Monitoring contract and pinned backend source mapping are complete.
Resolve transport selection and authorization before implementing shared operational
controls; any isolated backend runtime acceptance requires a separately approved scope. Do not equate
documentation, test fixtures or source review with operational enforcement.
Update this register on each accepted work package with exact source and evidence.
