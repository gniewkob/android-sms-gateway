# Transport readiness and deferred integration

Status: isolated DEV/QA only; operational transport not approved.

The current Android implementation and the transport-neutral budget model are retained.
No carrier or API provider has been selected or approved. A working implementation does
not establish contractual permission or legal compliance.

## Transport decision gate

- SIM/device route: obtain confirmation for the intended automated usage and tariff from
  the operator, including the distinction between transactional and bulk traffic.
- Internet API route: confirm the provider's acceptable-use rules, permitted purposes,
  contractual terms, applicable privacy obligations and commercial limits.
- For either route, establish recipient authorization/consent where required,
  applicable retention rules, cost ceiling, responsibility and an explicit go/no-go.
- Do not infer permission from a low volume or a successful technical test.
- No live messages, device activation, real recipient data, production credentials or
  provider integration in this phase.

## Shared acceptance contract (future design, not implementation)

Keep transport selection separate from authorization, idempotency, cost controls and
audit. Validate these controls for any future transport. A provider acknowledgment is
not proof of delivery. Ambiguous submissions must not be automatically repeated.
Provider-specific charging units and delivery semantics need separate verification.
The existing Android APK is not a drop-in client for an arbitrary internet SMS API.

## Durable budget experiment

`scripts/dev/test_segment_reservation_fixture.py` is a disposable, standard-library
SQLite test fixture with synthetic integer units and opaque fixture IDs. It exercises
transaction serialization, duplicate reservation rejection, reopen, rollback, expiry,
clock rollback, missing/corrupt storage and invalid input. It never uses the application
database, creates a network client, or invokes a transport.

The fixture is deliberately not a production persistence implementation. It duplicates
the relevant budget arithmetic from the Kotlin policy for the independent experiment;
it does not establish parity across every possible input. It is not crash/power-loss
qualification, storage-loss detection after restore, a retention design, a trusted
clock, or multi-host coordination. A repeated reservation ID is not a new grant.

## Exit criteria for the current phase

1. Run the synthetic fixture on the local development environment and record results.
2. Retain the already validated Kotlin model and current master baseline.
3. Stop transport-specific development pending the transport decision.
4. Production remains blocked; do not activate or provision either transport.
