# MyDevil DEV — SMS gateway deployment preparation

## Scope and target

The Mac mini is a build/test workstation only. The runtime target is an
isolated MyDevil service with its own MySQL database and an Android test
device connecting outbound over HTTPS. No phone-side listener or custom
dashboard is required. No real SMS, client records, device installation,
production migration, credentials or changes to existing sites are in this
preparation scope.

Candidate backend: https://github.com/android-sms-gateway/server
Candidate source commit for assessment:
`f07dbc74c353e87a7781203d8af74918aa6784c8`.
This is a pinned upstream source candidate, not an approved release.
The exact revision declares Go 1.26.0 in go.mod. Its sample configuration
supports MySQL 8.0.13+ or MariaDB 10.2.7+, local HTTP binding and SSE.
Review source, dependency advisories, build compatibility and runtime
before selecting a deployment release. Do not follow a moving latest tag.

## A. Read-only preflight (no SSH credentials in this repository)

Use an existing authorized SSH session on the host. Run
`sh scripts/dev/mydevil-preflight.sh` after copying only that script
to a temporary local path, or feed its contents directly to sh.
The script collects OS/architecture, selected tool presence, installed
Go version and file-descriptor limit. It does not read configurations,
enumerate existing domains/ports, connect to databases, create files,
or change hosting settings. Missing Go does not imply a failed host:
a separately validated FreeBSD build may be possible.

Provider documentation:
- https://pomoc.mydevil.net/Binexec/
- https://pomoc.mydevil.net/Rezerwacja_portow/
- https://pomoc.mydevil.net/Strona_WWW/
- https://pomoc.mydevil.net/Cron/
- https://docs.sms-gate.app/features/private-server/

Ask the provider to confirm: allowed continuously running native Go
process and maintenance worker, restart/supervision mechanism, resource
limits, local-only reserved port with TLS proxy, SSE response buffering,
idle/request timeouts and supported DB version. Documentation confirms
the existence of the proxy and reservation mechanisms, not their runtime
behavior for this account.

## B. DEV-only setup — requires explicit authorization

Reserve an unused DEV subdomain and port. Use a unique directory outside
web roots, a new empty database and a dedicated DB user; never reuse an
existing application database or credentials. Verify DB grant scope and
server version. Use a native binary built from the reviewed exact commit
for the verified host OS and architecture. Prefer no Docker or Redis
for a single backend instance unless testing establishes a need.

Configure private mode, loopback-only HTTP listener, TLS termination in
the provider proxy, no debug logging, private registration token and
separate JWT secret if needed. Store configuration outside web roots
with restrictive permissions; generate and provision secrets locally,
never in Git or chat. Start with the server and maintenance worker
stopped; inspect the exact upstream configuration and migration command
before any execution. Migrations target only the new empty DEV database.
No automatic deployment, port reservation, cron changes or DNS changes
are performed by this document.

The upstream example defaults to public-server push relay configuration
even in private mode. SSE-only operation must be verified on both ends;
no claim of upstream independence from an Android build alone.
Keep outbound connections limited to approved services, confirm no
unintended push relay traffic during the acceptance tests.

## C. Acceptance evidence (synthetic only)

| Gate | Required evidence |
|---|---|
| Host compatibility | Native executable runs, version and exact build hash recorded |
| Isolation | Separate DEV database and account permissions, loopback-only listener, TLS and authentication |
| Proxy | SSE streams through TLS without buffering, keepalive and reconnect under bounded synthetic test |
| Supervision | Controlled restart recovers service without touching other services |
| Android build | Both profiles pass local QA; appliance has no Firebase runtime coordinates |
| Transport | Private-server-only, SSE-only, no local listener; emulator capture verifies allowed destinations |
| Delivery | Synthetic queue, receipt/status semantics, no duplicate hand-off on restart; UNKNOWN never retried |
| Operational | Limits and stop, restricted app access, health/queue visibility, retention, remediation of relevant advisories |

The Galaxy M11 is a DEV/UAT reference device only due to outdated security
patches. Initial validation is emulator-only, with fake transport and
synthetic messages. Device installation and physical tests require a
separate named authorization. Carrier rules and security support must be
confirmed before any production decision. No customer data.

## D. Rollback and decision

For the isolated DEV setup, stop only its own process(es) and disable
only its own proxy if a test fails; keep evidence and DB until retention
or removal is separately approved. No changes to existing sites, DBs or
schedules. If native process supervision or SSE cannot be supported,
evaluate a bounded HTTPS polling alternative before considering new
infrastructure. Do not assume compatibility or create a custom backend
until the actual gap is established.
