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


## E. Bounded synthetic SSE probe

`scripts/dev/sse_probe.py selftest` uses Python 3 standard libraries and a
temporary loopback listener. It sends four synthetic events at two-second
intervals. First event must arrive within four seconds; subsequent gaps
must be between one and four seconds. A burst is rejected. No files,
database, secrets, SMS, persistent processes or public listener are needed.
Use an ephemeral local port only if the host permits this; otherwise
record BLOCKED and use an explicitly approved reserved DEV port.

Only after approval of a dedicated DEV proxy and port, run the script's
serve mode on the reserved port and check mode from the client against the
exact HTTPS probe URL ending in /sse-probe. Never reuse an existing
production domain or port. The listener binds to loopback and accepts
one request, waiting at most 90 seconds for that request; socket operations
have an eight-second inactivity timeout. No cron or ongoing service.
Remove the temporary proxy configuration after the test if authorized.

A successful short stream verifies basic forwarding only. It does not
establish idle timeout, long-lived stream reliability, process supervision,
or production readiness. Subsequent controlled soak testing is required.


## F. Backend candidate build (local workstation only)

Prerequisite: Go 1.26 or newer locally, Git, file and shasum. Run
`sh scripts/dev/build_mydevil_backend.sh` from the Android repository.
It fetches the exact upstream source revision, uses isolated temporary
Go caches and a pinned Swagger generator, verifies module checksums and
cross-compiles a CGO-disabled FreeBSD amd64 binary. It records source SHA,
toolchain, build metadata, file type and binary SHA-256 in a new evidence
directory under HOME. Temporary source and caches are removed on exit.
No service is started; no SSH, database or production credentials are used.
A successful compilation does not establish native runtime or security.

The pinned source declares a default HTTP API prefix of /api, with mobile
routes at /api/mobile/v1 and third-party routes at /api/3rdparty/v1 (see
the pinned upstream README and configs/config.example.yml). Retain the
default prefix for the isolated DEV proxy; no path rewrite. The Android
private endpoint policy uses /api/mobile/v1 accordingly.

The candidate includes server-side Firebase dependencies and private-mode
push configuration. A CGO-disabled binary and Android profile without
Firebase are not evidence of no upstream server traffic. Review and test
SSE-only server behavior before deployment. Review advisories separately.
The candidate may require generated source and database migrations; no
migration may execute until a separate empty DEV database is authorized
and migration behavior verified against the exact source.

Sources at the exact candidate revision:
- https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/README.md
- https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/configs/config.example.yml
- https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/build/package/Dockerfile


## G. Appliance backend candidate (build only)

The `--appliance` build applies a bounded source overlay to the exact clean
upstream checkout before generation, targeted policy tests and cross-build.
Run the helper as a file, not through stdin, so that its sibling overlay
can be located. The ordinary upstream build remains available without the flag.
The appliance evidence includes the overlay checksum, tracked source diff,
new policy source and test files, upstream SHA, dirty VCS metadata and
binary SHA-256. Do not mix the appliance candidate with the earlier
unmodified binary.

The appliance candidate requires explicit private gateway configuration,
a loopback listener and verified MySQL TLS for server and worker.
Device event notification selects SSE; the private profile uses a disabled
network push client. These controls are not proof of total network isolation.
Other outbound features, migration behavior, startup, certificate discovery,
long-lived SSE, worker scheduling and runtime acceptance are separate gates.

On the intended FreeBSD hosting environment the application process must
use its accessible trusted system CA bundle via SSL_CERT_FILE. Never replace
verification with skip-verify or preferred. The driver uses its verified
TLS mode, confirmed by its pinned v1.10.1 DSN implementation.

No credentials, live service activation, database modifications or actual
SMS are included in this build. Targeted fixture tests are not the full suite.
