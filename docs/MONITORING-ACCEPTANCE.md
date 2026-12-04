# Minimal monitoring acceptance

Scope: transport-neutral synthetic contract, not an endpoint or live monitoring system.
The MVP needs basic health and queue status; no custom dashboard or new monitoring infrastructure.

- Public liveness: process status only; no queue, provider, credentials or message information.
- Authorized operational status: allowlisted process/storage status, queue depth, transport approval and availability, budget-control availability and emergency STOP.
- Readiness in this fixture means the synthetic operational prerequisites are satisfied. It is not a production permission to send; actual authorization and controls must independently enforce policy.
- Unknown or malformed required inputs prevent readiness. STOP and missing transport approval prevent readiness, even when the process is alive.
- The fixture uses a trusted synthetic authorization flag; real authentication, scope binding and access control are not established.
- No new HTTP endpoints, transport clients, live probes, storage access, scheduling or runtime changes.

## Acceptance evidence

Run `python3 scripts/dev/test_monitoring_contract_fixture.py`.
Ten synthetic tests passed in the assistant's isolated Python environment; the repository
file blob matches the tested file: `aecbf0f06e8abb35b2dbb8717f3fa61c0263c1ac`.
This is file-level evidence, not an exact-final-commit application build or integration test.
Real health signal acquisition, queue and budget integration, stale-data handling,
authenticated endpoint behavior and operational acceptance remain pending.

PR #34: owner-reported exact-SHA fixture QA PASS on
`b83a33e061e6e9d336e240f8408767453892a26f`; individual local test output not supplied.
The [backend gap analysis](BACKEND-MONITORING-GAP.md) now maps existing signals.
Actual integration and runtime acceptance are deferred. Do not equate transport-neutral fixtures with working
production controls.
