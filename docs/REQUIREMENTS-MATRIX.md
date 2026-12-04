# Requirements Matrix — SMS Gateway Appliance (MVP)

> **Current status:** this document retains the original baseline and planning scope. See [Project status and evidence register](PROJECT-STATUS.md) for updated work packages, evidence and transport decision gates.

| | |
|---|---|
| Scope source | Owner product decisions, 2026-12-03 (replaces the Phase 1 derived list) |
| Code baseline | `d009031b0ef7cd34e7e058c1957c2019ea4db85c` (no appliance code merged yet) |
| Transport | `docs/adr/0001-appliance-transport.md` (proposed: device-initiated HTTPS to a self-hosted backend) |

## Product scope

**Mandatory MVP capabilities:** SMS sending, SMS receiving, delivery reporting, reliable
persistence, secure transport, autonomous recovery, monitoring, operational dashboard.

**Constraints:** thin upstream fork; dedicated self-hosted Appliance variant; no mandatory
Firebase or upstream-cloud dependency in the Appliance variant; no public Android API
exposure; no automated retries of ambiguous SMS transmissions; sending restricted to
authorized applications, approved purposes and configured quotas; preserve existing
upstream capabilities without expanding their scope.

**Outside the initial MVP:** MMS, multi-device failover, MCP, external business
integrations. Existing upstream MMS code is kept unchanged and is not an MVP acceptance
item.

## How to read the status columns

| Column | Meaning |
|---|---|
| **Implemented** | Code exists in the fork's `master` and is covered by unit tests. **Yes / Partial / No.** For upstream features: "Upstream" = present in the baseline, unchanged. |
| **Runtime-validated** | Observed working on an emulator or an owner-approved device, with evidence recorded (test log, capture, APK SHA-256). **No** for every row today: no runtime test has been run. |
| **Gap** | What is missing for the MVP and where it is planned. |

Unit tests and a successful build never move a row to runtime-validated.

## 1. Mandatory MVP capabilities

| ID | Requirement | Implemented | Runtime-validated | Gap / plan |
|---|---|---|---|---|
| M-01 | Send SMS (text and data SMS) through an authorized client | Upstream | No | Authorization and quotas (M-10); appliance path via backend (ADR-0001) |
| M-02 | Receive SMS and deliver it to authorized consumers | Upstream | No | Receiver hardening (SEC-02); consumer via backend/webhook |
| M-03 | Delivery reporting: per-recipient states incl. `Unknown` | Partial (no `Unknown`; multipart aggregation inaccurate) | No | DEL-02, DEL-03 → Phase 2B |
| M-04 | Reliable persistence: at most one hand-off to the Android SMS transport per recipient; crash and reboot never cause a resend; ambiguous outcomes reported as `Unknown` | **No** (dispatch before persist) | No | DEL-01 → Phase 2B (first increment) |
| M-05 | No automated retry of ambiguous transmissions; recovery never resets them to `Pending` | **No** (recovery resends `Pending`) | No | Phase 2B |
| M-06 | Secure transport, no public Android API exposure | **No** (local API is plain HTTP on all interfaces) | No | ADR-0001 → Phase 2C (appliance flavor) |
| M-07 | Autonomous recovery after crash, reboot and network loss | Partial (boot restart gated by setting; reconnect logic upstream) | No | LIF-02; emulator reboot tests |
| M-08 | Monitoring: health endpoint and device telemetry | Partial (failed count, connectivity, battery) | No | OBS-01 |
| M-09 | Operational dashboard | No (in the app: basic UI only) | No | Upstream web dashboard against the self-hosted backend (ADR-0001, V4) |
| M-10 | Sending restricted to authorized applications, approved purposes and quotas | Partial (scoped JWT tokens; global rate limit; no per-application quota or purpose) | No | Design in Phase 2C; device-side enforcement mandatory |
| M-11 | Persistent emergency stop, honoured after process death and reboot | **No** | No | Phase 2B |
| M-12 | Sending limits cannot be bypassed by message priority | **No** (expedited priority skips the rate limit when it exceeds the previous message's priority, and always skips work hours: `MessagesService.kt:302-311`) | No | Phase 2B |
| M-13 | No mandatory Firebase or upstream-cloud dependency in the Appliance variant | **No** (build requires google-services; cloud call at local-server start) | No | CLD-01/02/03 → Phase 2C; proof only by runtime network capture |
| M-14 | Secrets and message data excluded from backups | No | No | SEC-06 → Phase 2C |
| M-15 | Personal data minimised in logs; default retention | No | No | PRIV-01, PRIV-02 |

## 2. Engineering and compatibility

| ID | Requirement | Implemented | Runtime-validated | Gap / plan |
|---|---|---|---|---|
| E-01 | Thin fork: upstream capabilities preserved, not expanded | Yes (fork = upstream) | n/a | Keep via flavors |
| E-02 | Existing persisted messages and API clients remain compatible after schema/state changes | n/a (no change yet) | No | Room migration tests from v25; wire-compat check for `Unknown` |
| E-03 | Fork-owned CI without upstream or production secrets | No | n/a | Phase 2A |
| E-04 | Dependency scanning | No (manual OSV run in Phase 1) | n/a | Phase 2A |
| E-05 | Emulator test harness | No | No | Phase 2A |
| E-06 | Apache-2.0 compliance incl. §4(b) in-file modification notices | Rule defined (AGENTS.md §2) | n/a | Applied from the first code PR |

## 3. Explicitly out of MVP scope

| Item | Treatment |
|---|---|
| MMS | Upstream code unchanged; not tested or extended for MVP |
| Multi-device failover | Not built (the backend may support several devices; not an MVP requirement) |
| MCP | Not built |
| External business integrations | Not built; clients integrate through the backend API |
| Automated retry of ambiguous sends | Prohibited (not deferred) |
| Exactly-once carrier delivery | Not claimed |

## 4. Summary

| Group | Rows | Implemented: Yes/Upstream | Partial | No | Runtime-validated |
|---|---|---|---|---|---|
| MVP capabilities | 15 | 2 | 4 | 9 | 0 |
| Engineering | 6 | 1 (+1 rule) | 0 | 3 | 0 |

The functional core inherited from upstream sends and receives SMS. Every MVP quality
attribute (persistence guarantees, transport, cloud independence, control, monitoring) is
open, and nothing has been validated at runtime.
