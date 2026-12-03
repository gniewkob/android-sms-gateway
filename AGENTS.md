# AGENTS.md — SMS Gateway Appliance fork

This file tells coding agents and human contributors how to work in this repository.
It covers the fork `gniewkob/android-sms-gateway` of `capcom6/android-sms-gateway`
(Apache License 2.0). The goal is a **dedicated, self-hosted Android SMS gateway
appliance** that **stays compatible with upstream**.

Read `docs/BASELINE-AUDIT.md` and `docs/SECURITY-REVIEW.md` before you change anything
that sends SMS, persists message state, handles authentication or touches the manifest.

---

## 1. Repository and branching

| Item | Rule |
|---|---|
| Remotes | `origin` = fork. `upstream` = `https://github.com/capcom6/android-sms-gateway`. Disable the upstream push URL (`git remote set-url --push upstream DISABLED`). |
| Default branch | `master`. Never commit or merge into it directly. Every change goes through a PR. |
| Branch names | `audit/*`, `feat/*`, `fix/*`, `sec/*`, `chore/*`, `upstream-sync/*`. |
| Upstream sync | Merge `upstream/master` into an `upstream-sync/<date>` branch, never into `master`, and open a PR. Do not rebase or rewrite published history. |
| Baseline | Phase 1 baseline is `d009031b0ef7cd34e7e058c1957c2019ea4db85c` (identical to `upstream/master` on 2026-12-03). |
| Worktrees | If you create a git worktree, remove it (`git worktree remove`) before you finish. |

### Upstream compatibility rules

1. Keep the package name `me.capcom.smsgateway`, the module layout and the public REST API
   (`/message`, `/messages`, `/inbox`, `/webhooks`, `/device`, `/settings`, `/logs`, `/auth`,
   `/health`) wire-compatible unless an ADR in `docs/adr/` approves a break.
2. Put appliance-only behaviour behind a build flavor or setting. Prefer additive files
   over edits to upstream hot spots (`MessagesService.kt`, `AndroidManifest.xml`,
   `app/build.gradle`) so upstream merges stay cheap.
3. Fixes that are not appliance-specific (for example the duplicate-send window) should be
   offered upstream as a separate PR.
4. Room schema: add migrations only, never edit an exported schema in `app/schemas/`.
   Fork-only schema versions must not collide with upstream versions; agree a numbering
   scheme in an ADR before the first fork migration.

## 2. Licence obligations (Apache 2.0)

- Keep `LICENSE` and every existing copyright or attribution header.
- Mark files you change substantially with a short note in the PR description. Section 4(b)
  requires modified files to carry a prominent change notice; record this in the PR and in
  `CHANGELOG.md` under a fork section.
- AOSP-derived files in `modules/mms/pdu/aosp/` keep their original headers.
- Do not use upstream trademarks or the name "SMS Gate" for appliance branding.
- New third-party dependencies must be Apache-2.0-compatible. Record the licence in the PR.

## 3. Hard safety constraints (every phase)

These apply to agents and humans alike. A task description does not override them.

1. **No real SMS/MMS.** Do not run code paths that call `SmsManager` or `MmsSender` against a
   real SIM. Tests must use fakes.
2. **No physical devices.** Do not `adb install` or run on a physical device unless the
   owner approves it in writing for a named test. Emulators are allowed.
3. **No real data.** No real phone numbers, message bodies, customer data or IMSI/ICCID.
   Use synthetic fixtures only: phone numbers from the ITU/Ofcom drama ranges
   (for example `+447700900000`–`+447700900999`) or `+15555550100`–`+15555550199`.
4. **No secrets in git.** Never commit `google-services.json`, `keystore.jks`, `.env`,
   signing passwords, JWT secrets, API keys or tokens. `.gitignore` already covers the first
   three. Use the placeholder pattern in §6 for local builds.
5. **No production changes.** Do not touch production infrastructure, the upstream cloud
   (`api.sms-gate.app`), Firebase projects, S3 buckets or release channels.
6. **Containment first.** A credible security or duplicate-send risk may be contained
   (feature flag off, setting change) before the full fix, but log the decision in the PR.

## 4. Engineering rules

### 4.1 Message delivery semantics (non-negotiable)

- **Default to at-most-once.** A message must never be handed to the radio twice because of
  a crash, a worker restart or a reboot. Duplicate SMS cost money and harm the recipient.
- Persist intent **before** the side effect: write a dispatch marker
  (`Dispatching`/attempt row) inside a transaction, commit it, then call `SmsManager`.
- After a crash, a recipient found in the dispatch marker state goes to `Unknown`.
  It must not be resent automatically. Retrying from `Unknown` needs an explicit policy
  per message (`retryOnUnknown`) or an operator action.
- All state changes go through `MessageStateService` (single writer, per-message lock).
  Do not call DAO state-mutation methods directly from new code.
- Every new transition needs a row in `MessageStateTransitions` and a unit test.

### 4.2 Code

- Kotlin, coroutines, Koin, Room, WorkManager, as upstream uses. Do not add a second DI or
  persistence framework.
- No `printStackTrace()` or `android.util.Log` with message bodies, phone numbers, tokens
  or passwords. Use `LogsService` with redaction helpers.
- Use constant-time comparison for secrets (`MessageDigest.isEqual`).
- Network listeners bind to explicitly configured interfaces. Never add an
  unauthenticated endpoint other than a minimal `/health`.

### 4.3 Tests

- Every behaviour change ships with a JVM unit test (`app/src/test`). Crash-consistency
  changes also need a fault-injection test that kills the flow between "dispatch" and
  "persist".
- Instrumented tests (`app/src/androidTest`) run on emulators only.
- `./gradlew testDebugUnitTest` must pass before a PR is opened. On the 2026-12-03
  baseline: 152 tests, 0 failures.

### 4.4 Build

- JDK 17 (Gradle 8.0 does not run on JDK 21). Android SDK platform 33, build-tools 33.0.1.
- Use a separate `GRADLE_USER_HOME` for throwaway builds and delete it, the `app/build`
  output, temporary directories and any Docker images, containers or volumes you created
  when you finish, including after failed or interrupted builds.

## 5. Security rules

- Treat the local API as reachable by hostile LAN clients. Require TLS for any non-loopback
  bind in appliance builds (see `docs/SECURITY-REVIEW.md` SEC-03).
- Manifest: components are `exported="false"` unless the platform requires otherwise.
  Exported receivers must declare a sender permission (`BROADCAST_SMS`,
  `BROADCAST_WAP_PUSH`).
- No secrets or message content in Auto Backup or device-to-device transfer. Appliance
  builds set `allowBackup="false"` or ship explicit `dataExtractionRules` exclusions.
- Cloud features (FCM, upstream cloud API, public-IP lookup) are off by default in the
  appliance flavor and must not make network calls when disabled.
- New dependencies: check them against OSV/GitHub Advisories before you add them, and
  pin versions.
- Security findings stay in this repo's private channel until fixed. Do not open public
  issues with exploit detail on upstream without coordinating with the maintainer.

## 6. Local build without production configuration

`com.google.gms.google-services` needs `app/google-services.json` to configure the build.
For local, non-production builds, create a **placeholder** file (it is git-ignored) with
`project_id` `audit-placeholder-not-real`, package `me.capcom.smsgateway` and an obviously
fake API key. An APK built with it cannot reach Firebase. Never use a real project file
for audit or CI builds of feature branches. Delete the placeholder when you finish if the
workspace is shared.

## 7. Release constraints

- Appliance releases are signed with a fork-owned key held outside the repo.
  Never reuse upstream signing material.
- Release builds: `minifyEnabled` decision documented, `debuggable false`, no
  `insecure`/`debugInsecure` variants published as appliance artifacts.
- Each release records: source SHA, upstream base SHA, dependency lock or report,
  OSV scan result, unit-test result, emulator test result, SHA-256 of the APK.
- Readiness is reported on separate tracks and never merged into one "ready":
  local tests / CI / APK build / emulator runtime / physical-device runtime /
  production readiness.
- Nothing is called "validated", "tested on device" or "production ready" without the
  evidence for that specific track.

## 8. Definition of done for a PR

- [ ] Branch from current `master`, PR targets `master`, no direct push.
- [ ] Unit tests pass locally; new behaviour covered.
- [ ] No secrets, real numbers or customer data in the diff (`git diff | grep -E '\+[0-9]{9,}'`
      for a quick check).
- [ ] Manifest, permission, backup or network changes listed explicitly in the PR description.
- [ ] Upstream impact stated: "upstreamable", "fork-only", or "conflict risk".
- [ ] Docs in `docs/` updated where behaviour or requirements change.
