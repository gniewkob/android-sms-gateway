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


## H. Bounded DEV supervision (candidate; no deployment)

`scripts/dev/backend_supervisor.py` provides a foreground supervisor using
Python 3.11+ standard libraries. It starts only the approved binary in a
dedicated private directory, verifies the supplied binary and configuration
SHA-256 before every launch, rejects an unexpected .env, requires JSON
configuration with the expected private mode and loopback listener, and
uses a minimal child environment with the host's trusted CA bundle.

The supervisor checks both /health/live and /health/ready on loopback.
Startup grace is 20 seconds, polling interval 2 seconds, and three
consecutive failed checks after readiness trigger a restart. There are at
most three restarts per invocation with exponential backoff; the requested
run window is capped at 300 seconds (plus bounded probe/termination time).
SIGINT/SIGTERM request shutdown and suppress restart. Termination addresses
only the direct subprocess owned by this invocation, not arbitrary PIDs
or other applications. A private advisory lock is inherited by the child;
an occupied port blocks launch. These are cooperative single-instance
controls, not proof of process identity or hard-crash orphan recovery.
Do not start this candidate alongside a manually launched backend.

Only sanitized supervisor lifecycle events are logged, in a rotating
64 KiB file with three backups (up to approximately 256 KiB total).
Raw backend stdout/stderr are discarded deliberately: this avoids copying
unreviewed application output into persistent logs, but limits diagnostic
detail. No database or application logs are altered. No maintenance worker,
migration, daemonization, cron changes or remote deployment are included.

Run the local synthetic fixture suite:

```sh
python3 scripts/dev/test_backend_supervisor.py
```

This suite uses a temporary directory, loopback HTTP fixture and child
processes that do not access the backend, database, external network or
SMS transport. It tests healthy completion, failure and restart budget,
recovery, startup readiness, lock contention, occupied port, stop,
prelaunch rejection, file permissions and bounded termination.

A separately authorized, isolated FreeBSD DEV runtime test must verify
the actual configuration, file permissions, binary and config digests,
lock behavior, readiness, stop, crash recovery and log behavior. Provider
permission for persistent supervision, worker operation, and reboot
startup is not established by the presence of Binexec or Cron. Before
any permanent service is approved, test orphan handling after forced
supervisor death, provider resource limits, long-lived SSE and database
recovery. Rollback of a bounded test means stop the owned child, preserve
the current binary/configuration/database and evidence, and leave the
proxy and other services unchanged. No automated rollback or restart of
an earlier binary is authorized.


### Hosting-specific fixture port

On shared FreeBSD hosting, an OS-assigned ephemeral port may not be
available for a subsequent explicit bind. The optional SMSGATE_QA_PORT
environment variable selects an independently reserved, unused DEV port
for all socket fixtures. Run sequentially, with the actual DEV backend
stopped, and only on a reservation approved for this test. Never select
a port belonging to another service or alter the host's network policy.
The fixture binds IPv4 loopback, exposes only synthetic HTTP status
responses at the two health paths, and closes its sockets on completion.
An existing reverse proxy may forward these synthetic responses.
No production credentials, backend binaries or database connections
are used. Default local workstation tests still use ephemeral ports.

The actual supervisor's bind and lock checks are unchanged. The reserved
port mode must pass the same occupied-port rejection and restart tests;
there is no bypass on EPERM.


### Recovery and resilience fixtures

The supervisor rechecks the stop flag and run deadline after prelaunch
validation, before spawning a child. This reduces the validation-window
race; a signal arriving during process creation can still require cleanup.
Log initialization and teardown remain inside the exclusive lock.
Tests exercise bounded log rotation and rejection of symlinked log backups.

The extended synthetic suite covers readiness loss after startup and
recovery within the restart budget, STOP/deadline during validation,
log retention and permissions, and inherited-lock behavior after abrupt
death of the synthetic supervisor. The orphan fixture has its own short
maximum lifetime and a test-only exit marker. No unknown PID is targeted.

Inherited locking is a fail-closed containment mechanism, not automatic
orphan recovery. Real Go child FD retention, provider behavior after a
forced supervisor death, and safe operator-led recovery remain separate
runtime gates. Never remove an active lock file or terminate unrelated
processes to bypass this condition. The actual backend is not started
by the fixture suite. No change to deployment, database, worker or cron.
