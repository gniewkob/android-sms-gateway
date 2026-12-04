# Backend monitoring gap analysis

Reviewed 2026-12-04 against fork master `408a62f2d2bf889c603358239888df7907f07517` and the pinned
upstream Go backend source `f07dbc74c353e87a7781203d8af74918aa6784c8`.
Source review only. The appliance overlay in scripts/dev/apply_backend_appliance.py
does not directly edit the health or message-count sources reviewed here.
This does not establish parity with any deployed executable.

## Mapping to the minimum contract

| Signal | Source evidence | Assessment |
|---|---|---|
| Process liveness | Upstream health handler and system provider | Existing; runtime acceptance and minimal public representation pending. |
| Backend readiness | Upstream health service and database readiness provider | Existing backend check, not authorization or end-to-end readiness. |
| Storage | Database readiness provider uses PingContext | Connectivity signal only; does not establish transaction, schema or budget-ledger availability. |
| Queue | Scoped message listing and count service, with filtering and cached totals | Candidate source for a scoped observation, not an accepted aggregate monitoring interface. Define state and freshness before use. |
| Supervisor | Existing fork backend supervisor checks loopback live/ready | Synthetic fixture coverage; actual backend supervision pending. |
| Transport authorization/availability | No approved operational transport identified | Blocked; never infer approval from a healthy backend or device connection. |
| Budget and STOP | Existing separate controls and fixtures | Shared runtime enforcement/integration remains open. |

The upstream message state metrics use a CounterVec. Cumulative event counts
must not be represented as instantaneous queue depth. Do not fetch raw message
records merely to display an aggregate. Confirm access scope and minimum
data exposure before selecting a queue observation mechanism.

## Minimal next acceptance increment

Reuse existing backend probes; do not introduce Prometheus infrastructure,
a custom dashboard, or a new provider integration. Distinguish backend
process/readiness observations from the separate policy authorization and
operational prerequisites. Policy STOP or a compliance hold must never be
treated as a reason to restart a healthy backend.

Before implementing a shared operational status:
1. Confirm a selected transport and approved use, and decide the accountable
   enforcement component for budget, STOP and authorization.
2. Confirm the scope, state semantics and freshness of an aggregate queue
   observation; absent, stale or invalid evidence must not imply zero.
3. Validate minimal public liveness and authorized operational status separately.
   Preserve existing upstream API compatibility. Assess exposure privately.
4. Obtain separate authorization for bounded isolated DEV runtime acceptance,
   with synthetic records, no live transport and no changes to other services.

No new runtime code is proposed by this analysis. No live probes, database
access, configuration edits, deployment or device tests were performed.
Package 16 remains PARTIAL. The contract is not an implemented control.

## Reviewed sources

- [Pinned backend README](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/README.md)
- [Health handler](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/handlers/health.go)
- [Health service](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/pkg/health/service.go)
- [System health provider](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/pkg/health/health.go)
- [Database health provider](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/modules/db/health.go)
- [Message listing](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/handlers/messages/3rdparty.go)
- [Message service](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/modules/messages/service.go)
- [Message metrics](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/modules/messages/metrics.go)
- [Fork supervisor](../scripts/dev/backend_supervisor.py)
- [Appliance overlay](../scripts/dev/apply_backend_appliance.py)
