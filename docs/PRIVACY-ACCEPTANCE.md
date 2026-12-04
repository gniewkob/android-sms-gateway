# Privacy and retention acceptance — transport neutral

Status: draft design / acceptance criteria; no production implementation claim.
Applies to any future approved transport and supporting services.

## Principles

Use synthetic data in DEV/QA. Prefer structured, allowlisted operational event codes
and metadata over raw request, response or exception data. Use a scoped opaque
correlation reference only where necessary. Avoid logging message contents,
recipient identifiers, credentials, or raw provider payloads. Treat logs and audit
records as distinct from the application queue and cost-accounting ledger.

## Acceptance checks

| ID | Control objective | Proposed verification |
|---|---|---|
| P1 | Logs contain only necessary operational fields | Synthetic fixtures covering normal, rejected and ambiguous results; assert forbidden marker values are absent. |
| P2 | Errors and diagnostics preserve confidentiality | Synthetic error and malformed-data fixtures; assert no raw input, credentials or sensitive exception content appears. |
| P3 | Retention defined separately by data category | Approved retention matrix for operational logs, audit, queue, inbox, reservations and backups; verify deletion boundaries with synthetic records. |
| P4 | Retention does not weaken cost or uncertain-outcome controls | Synthetic expiry and reconciliation tests; verify required reservation and deduplication history is preserved for the approved horizon. |
| P5 | Access and exports restricted | Verify authorized access boundaries and sanitized exports in a separately approved integration test. |
| P6 | Provider terms and privacy obligations assessed | Record selected provider, applicable contractual conditions, permitted purpose, data handling and owner decision before activation. |

## Baseline and decisions

The current log settings specify a 30-day migration default for application logs,
which is not proof of effective retention for every installation or other stores.
No final retention values or legal basis are set by this document. Those depend on
approved purposes, provider terms and applicable obligations. Do not adopt a
universal duration or silently change existing data retention. Existing controls
need further acceptance evidence. The test-only reservation fixture is not a
production ledger or a retention implementation.

The next safe milestone is synthetic acceptance coverage against these criteria,
not activation of any SMS transport.

## P1/P2 reference fixture

`python3 scripts/dev/test_privacy_event_contract.py` exercises a minimal allowlisted
operational record (`event`, `reason`) with twelve synthetic tests. It deliberately
omits arbitrary text, identifiers, provider payloads, and exception objects. Invalid
or inconsistent values become a fixed malformed-input record; unknown extra fields
are discarded. This is an independent acceptance example, not a change to Android or
backend logging. Runtime call-site coverage, existing log remediation, access control
and retention remain unverified. Owner-reported exact-SHA fixture QA PASS on PR #31; individual test output not supplied.

## P3/P4 reference fixture

`python3 scripts/dev/test_retention_policy_fixture.py` evaluates retention eligibility
on synthetic records in thirteen tests. It checks category-specific durations,
inclusive expiration boundaries, invalid policy/metadata, future timestamps,
explicit holds, pending/unknown outcomes and protected accounting/deduplication
windows. Reservations outside the windows and backups require manual review;
no deletion is granted or performed. All durations are fictional fixture values,
not approved retention periods. Runtime policy, trusted clock, complete protection
metadata, atomic revalidation and actual retention enforcement remain open.
Owner-reported exact-SHA fixture QA PASS on PR #32; individual test output not supplied.

## P5 reference fixture

`python3 scripts/dev/test_access_export_fixture.py` provides twelve synthetic tests
of separate read/export permissions, scope checks before data access, rejection of
unexpected cross-scope or unscoped records, aggregate-only output, and fixed denial
on errors. It reuses the P1/P2 allowlist. The principal is supplied by a trusted
fixture boundary; authentication, principal binding, actual access control, small-cell
inference risks and runtime exports are not validated. Owner-reported exact-SHA fixture QA PASS on PR #33; individual test output not supplied.
