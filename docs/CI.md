# Fork CI

All fork workflows run only in `gniewkob/android-sms-gateway`, use **no repository secrets**,
and request `permissions: contents: read`. Inherited upstream workflows are guarded with
`if: github.repository == 'capcom6/android-sms-gateway'` and are skipped in the fork.

## Workflows

| Workflow | Trigger | What it does | Artifacts |
|---|---|---|---|
| `fork-ci.yml` | PR to `master`, push to `master`, manual | Checks out the **exact** commit under test (PR head SHA for PRs) and verifies it, runs `testDebugUnitTest` and `assembleDebug` with a placeholder Firebase config | JUnit XML + HTML report + `unit-test-summary.json` (30 days); debug APK, `app-debug.apk.sha256`, `build-record.json` (14 days) |
| `fork-dependency-scan.yml` | PR touching Gradle files, weekly (Mon), manual | Resolves `debugRuntimeClasspath`, queries OSV for every coordinate | `dependencies.txt`, `osv-report.json` (30 days) |
| `fork-emulator-tests.yml` | Manual (API level input, default 30), weekly (Sat) | Builds app and test APKs, installs them on an x86_64 emulator and runs them with `am instrument` (upstream's API 35 workaround for the AGP 8.1.2 test launcher); fails unless ≥ 1 test ran and none failed | `instrumented-output.txt`, `logcat.txt` on failure, `emulator-run.json` |

`build-record.json` holds repository, commit SHA, event, run id and attempt, APK size and
SHA-256. It also states that the Firebase config was a non-production placeholder **and
that no runtime network evidence exists**.

## Inherited upstream workflows (guarded, not run in the fork)

| Workflow | Why guarded |
|---|---|
| `pr-build.yml`, `release-build.yml` (→ `build-apk.yml`) | Need upstream signing and Firebase secrets; upload to upstream S3 / GitHub releases |
| `instrumented-tests.yml` | Needs upstream `GOOGLE_SERVICES_JSON`; replaced in the fork by `fork-emulator-tests.yml` |
| `docs-publish.yml` | Publishes GitHub Pages |
| `discord-release-notify.yml` | Posts to the upstream Discord webhook |
| `close-issues-prs.yml` | Closes stale issues and PRs |
| `pr-labels.yml` | Runs on `pull_request_target` with a write token |

`build-apk.yml` is only `workflow_call`ed by guarded jobs, so it is not changed.

## Enabling Actions on the fork (owner action)

GitHub disables Actions on forks by default. The fork has had no workflow runs so far.

1. Merge the PR that adds these guards **before** enabling Actions.
2. Settings → Actions → General: allow actions; set **Workflow permissions** to
   "Read repository contents" (the workflows request only `contents: read` anyway).
3. Optionally restrict allowed actions to GitHub-owned plus `gradle/actions` and
   `reactivecircus/android-emulator-runner`.
4. Re-run `Fork CI` on `master` (manual trigger) to get the first baseline evidence.

## Gate policy

| Check | Gate |
|---|---|
| Unit tests | Blocking: any failure fails the job |
| Debug APK build | Blocking |
| Dependency scan | **Report-only** for now, because pre-existing advisories (SECURITY-REVIEW SEC-09) would block every PR. Becomes blocking for *new* advisories once the dependency upgrade (roadmap R2-8) lands. |
| Emulator tests | Not on PRs (cost); manual or weekly. A PR that changes persistence or migrations must link a manual emulator run. |

## Evidence tracks

CI evidence is one track. It is never reported as emulator runtime, physical-device
runtime or production readiness (AGENTS.md §7).

## Local reproduction

```bash
scripts/ci/placeholder-google-services.sh      # refuses to overwrite an existing file
./gradlew testDebugUnitTest assembleDebug       # JDK 17
python3 scripts/ci/test_report.py app/build/test-results/testDebugUnitTest summary.json
./gradlew -q :app:dependencies --configuration debugRuntimeClasspath > deps.txt
python3 scripts/ci/osv_scan.py deps.txt osv-report.json
rm app/google-services.json                     # clean up the placeholder
```

## Known limits

- Third-party actions are pinned to major tags, not commit SHAs. Pinning to SHAs is a
  follow-up hardening item.
- No Dependabot: it would open many PRs against an upstream-tracking fork. The weekly OSV
  scan covers detection.
