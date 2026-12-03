# Local debug release gate

Use this gate when GitHub-hosted CI cannot start. It does not replace CI,
instrumented tests, release signing, or production acceptance.

## Prerequisites

- Git, Bash, Python 3, JDK 17, Android SDK platform 33 and build-tools 33.0.1.
- The full target commit SHA must already be present in the local repository.
- Run the gate from a trusted checkout of this branch with unmodified
  `scripts/ci` files. Only build reviewed commits: Gradle executes repository code.
- No production configuration, release key, phone, SIM or device connection is required.

## Example

From the repository on the Mac:

```bash
git fetch origin
git switch chore/local-release-gate
python3 scripts/ci/test_local_release_gate.py
python3 scripts/ci/local_release_gate.py --sha 30334bbf90b82c2e271fdec32a36d368723c5548
```

If the local branch does not yet exist, use
`git switch --track origin/chore/local-release-gate`. Do not switch a dirty
checkout; use a separate clone if necessary. Replace the example SHA with the
actual PR head after any update. The gate does not fetch or merge anything.

On macOS, the gate can select JDK 17 using `/usr/libexec/java_home`, and defaults
to `~/Library/Android/sdk` if no Android SDK environment variable is set.
Override with `--java-home` and `--sdk` as required.

## Isolation and evidence

The gate builds a new detached temporary Git worktree at the exact requested
commit. It refuses to use an existing Firebase configuration or signing key in
the target. The placeholder is created only in the temporary worktree. The
original checkout and its ignored files are not changed. The temporary
worktree is removed after the run; if cleanup fails, the retained path is
reported rather than deleting arbitrary directories.

The dedicated Gradle cache defaults to `~/.gradle-smsgate-qa` and is
intentionally retained between runs to reduce repeat dependency downloads.
Use `--gradle-home` to select another dedicated non-production cache.
`--offline` affects Gradle only; OSV scanning still requires internet.
The gate strips the known release-signing and Firebase CI variables, but is
not a sandbox for untrusted source code.

Evidence is written to a fresh directory under `~/smsgate-qa-evidence`
(or `--output-parent` outside the source checkout). The output includes:

- `evidence.json`: requested and actual source SHA, gate SHA, track statuses,
  command exit codes, APK checksum/size, cleanup outcome;
- `tests.log`, JUnit XML and `unit-test-summary.json` when available;
- `build.log`, debug APK when successful, and SHA-256 in the evidence record;
- dependency resolution output and OSV report when available.

The dependency scan is report-only for existing advisories; failure to
produce a scan is not a successful gate. A failed Gradle command is not by
itself proof of a code defect; inspect the corresponding log for root cause.
The gate requires nonempty executed test results, a successful debug build,
a produced dependency report and successful cleanup. CI, emulator, physical
device and production readiness remain separate evidence tracks.

The synthetic gate tests use temporary Git repositories, a fake JDK/SDK,
fake Gradle output and a stub OSV response. They test orchestration only.
A synthetic fixture artifact is not a real Android APK.
