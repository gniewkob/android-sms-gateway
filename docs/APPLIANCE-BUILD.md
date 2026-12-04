# Appliance build profile (Phase 2C, increment 3)

The app keeps the existing Gradle task names and upstream default behavior.
Select the appliance explicitly with `-Pappliance=true`; this is a build
profile, not an additional Android product flavor. Each invocation builds
one profile only. Use separate disposable worktrees for evidence.

| Profile | Selection | Google services plugin | Registration |
|---|---|---|---|
| Upstream | default or `-Pappliance=false` | applied; placeholder needed for non-production QA | existing FCM/SSE implementation |
| Appliance | `-Pappliance=true` | not applied; no google-services.json | no push token provider; Firebase implementation and service declaration excluded |

The upstream classpath still declares the Google services Gradle plugin at
the root project as build tooling. That is not an Android runtime dependency.
The existing package/application ID and build task names remain unchanged.

## QA (no installation or device access)

Use the local release gate **from this revision** to test both profiles on
the same reviewed target SHA:

```bash
python3 scripts/ci/test_local_release_gate.py
python3 scripts/ci/local_release_gate.py --sha "$SHA"
python3 scripts/ci/local_release_gate.py --sha "$SHA" --appliance
```

Supply the existing JDK/SDK arguments if not configured in the shell.
The appliance gate skips creation of the Firebase placeholder, selects the
profile explicitly and fails unless the resolved debug runtime dependency
report has no Firebase coordinates. The JVM test additionally checks class
availability without initialization. Record evidence independently for each
build. Neither artifact is a production release.

## Private transport policy

For an appliance build, pass an independently approved DNS host using
`-PapplianceHost=host.example.invalid`, or use the local release gate with
`--appliance --appliance-host host.example.invalid`. The default is the
non-routable fixture `sms-dev.example.invalid`. No hostname is inferred
from imported settings. The mobile REST base and event stream use the
same approved HTTPS origin; redirects are disabled on both clients.

The local HTTP component and its settings are disabled in appliance builds.
The public-address lookup is disabled; the appliance network security
configuration permits only system trust anchors and no cleartext. Gateway
enablement, registration and private registration credentials are scoped
by profile and approved hostname; no upstream credential migration is
performed. A fresh registration is needed for each new host. The profile
uses SSE regardless of the stored notification preference.

## Remaining scope

This change controls the gateway REST/SSE transport, not a global egress
firewall. Other features (webhooks, ping, ancillary outbound requests),
credential-at-rest hardening, UI provisioning, packaged manifest checks,
emulator network capture and full synthetic end-to-end testing remain
separate acceptance items. Do not install or activate this debug APK on a
physical device. The existing OSV advisories remain open.

Record the exact target SHA, build profile, approved host and APK checksum
in local evidence. No live SMS, production credentials or network requests
are required for the JVM fixtures.


## Local server dependency isolation

The appliance profile does not compile the upstream-only local HTTP server,
routes or JWT implementation. It retains shared domain models and mapping,
and an inert service facade for the common lifecycle interface. The upstream
profile retains its original server implementation and dependency declarations.
The appliance selects Okio 3.4.0 as a bounded compatibility candidate.

The local release gate now requires local server dependencies to be absent
from the appliance runtime graph (Ktor server, Netty, Auth0 JWT/JWKS,
Jackson core group and full Guava). The JVM profile test checks representative
classes and availability of ListenableFuture, which WorkManager needs.
These checks do not replace packaged APK and runtime validation. Review the
resolved Okio versions and OSV report after each build; a PASS gate is not
a claim that every remaining advisory is resolved.


## Gateway credential storage

Appliance now requires API 23 (upstream remains API 21). The gateway
registration record (including device token and account password) and
private registration token are stored separately with Android Keystore
AES-256-GCM. The provider generates a fresh IV for each write; the envelope
is versioned and authenticated against its host-scoped field. Writes use
synchronous preferences commits. Key creation and updates are serialized.
Missing keys or invalid records fail closed with a sanitized error; there
is no software-key or plaintext fallback.

This increment assumes a fresh appliance provisioning. Previous plaintext
settings are not imported, deleted, or overwritten by this storage layer.
Any previously provisioned installation requires a separately approved
migration or credential rotation/reset procedure. No hardware-backed
Keystore or direct-boot claim is made. The key does not require user
authentication for unattended use after normal device startup/unlock.

Other settings, message data, webhook secrets, logging and UI provisioning
are separate scope. JVM tests use synthetic keys and records. An Android
instrumentation fixture exercises the actual Keystore with a unique test
alias and isolated preferences; execute only on an emulator. Debug APKs
remain non-production artifacts.


## Local operator setup screen

Appliance builds use a dedicated home screen; upstream tabs remain unchanged.
This screen is intentionally a local setup and inspection increment, not a
service activation flow. It shows the configured endpoint, Android internet
signal, pull-worker scheduling, stored credential state and counts of Cloud
messages in Pending, Dispatching and Unknown. Counts are message-level, not
recipient or SMS segment counts. Worker and network signals are not evidence
of an authenticated backend connection.

A masked token field uses the protected gateway storage. Editing requires
STOP set, gateway disabled, observed inactive pull worker and readable
unregistered credentials. It does not register a device or start work.
The screen does not expose stored tokens, account passwords or message
content; the activity uses FLAG_SECURE in appliance builds. A failed
credential read is shown as recovery required. No automated key reset.

The STOP control only asserts the existing emergency-stop setting; there
is no release or start action in this increment. Appliance writes to this
setting use checked synchronous preferences commits. This does not recall
prior hand-offs, demonstrate persistence across actual power failure, or
make the UI a backend-wide authorization control. Other entry points,
remote setting changes, activation, real SSE connection indicators, and
recovery remain separate work. Test with an isolated emulator, invalid
endpoint and synthetic values only. No actual credentials or messages.


## Outbound transport boundaries

Appliance REST and SSE OkHttp clients check the actual request origin and
encoded path before network execution. Only the build-owned HTTPS host on
port 443 and the supported mobile API paths are allowed. Redirects remain
disabled. Queries on supported paths are permitted; this is a destination
policy, not API authorization. System trust anchors remain required.

The ancillary ping service is manifest-disabled and cannot be enabled
through its appliance settings. Device webhook registration, synchronization,
emission and both new and previously scheduled webhook dispatch workers are
disabled in appliance builds. Existing webhook database and preference
records are not deleted or migrated. The direct webhook HTTP clients are
not initialized in this profile. Backend-generated notifications and
health reporting are separate integration work.

This is application-level containment of the reviewed clients, not an OS
firewall or a complete network audit. DNS, certificate validation, other
Android components, system/carrier traffic and remaining framework paths
require separate review and runtime evidence. Verify both build profiles,
the merged manifest and the isolated emulator fixture. Do not use actual
credentials, messages, live endpoints or a physical device for these tests.
