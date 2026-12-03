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

## Remaining scope

This increment separates the build-time Firebase dependency. It does NOT
yet enforce private-server-only URL selection, disable all local listeners,
remove all upstream cloud calls, or demonstrate network isolation.
Do not install or activate this intermediate appliance APK.
The next increment must enforce the ADR transport constraints, followed
by emulator validation including a network capture and packaged manifest
inspection. The existing OSV advisories remain open.
