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
