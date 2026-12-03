#!/usr/bin/env python3
"""Local debug QA for an exact, locally available Git commit; no device access."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone


def run(argv, cwd, env=None, log=None):
    if log is None:
        return subprocess.check_output(argv, cwd=cwd, env=env, text=True).strip()
    print("Running:", " ".join(map(str, argv)), flush=True)
    with log.open("w", encoding="utf-8") as out:
        return subprocess.run(argv, cwd=cwd, env=env, stdout=out,
                              stderr=subprocess.STDOUT, check=False).returncode


def git(repo, *args):
    return run(["git", *args], repo)


def check_sha(repo, sha):
    if not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise ValueError("Provide a full lowercase 40-character commit SHA.")
    if git(repo, "cat-file", "-t", sha) != "commit":
        raise ValueError("Expected a locally available commit object.")
    return sha


def test_summary_ok(summary):
    counts = summary["total"]
    return (summary["files"] > 0 and
            counts["tests"] - counts["skipped"] > 0 and
            counts["failures"] == 0 and counts["errors"] == 0)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def preflight(args):
    env = os.environ.copy()
    # Do not supply release-signing or CI Firebase material to debug Gradle.
    for key in ("SIGNING_STORE_PASSWORD", "SIGNING_KEY_ALIAS",
                "SIGNING_KEY_PASSWORD", "GOOGLE_SERVICES_JSON"):
        env.pop(key, None)
    if args.java_home:
        env["JAVA_HOME"] = str(args.java_home.expanduser().resolve())
    if not env.get("JAVA_HOME") and sys.platform == "darwin":
        env["JAVA_HOME"] = run(["/usr/libexec/java_home", "-v", "17"], Path.cwd())
    java = str(Path(env["JAVA_HOME"]) / "bin/java") if env.get("JAVA_HOME") else "java"
    version = subprocess.run([java, "-version"], env=env, text=True,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                             check=True).stdout
    if not re.search(r'version "17(?:[."]|$)', version):
        raise ValueError("JDK 17 required; use --java-home.")
    sdk = args.sdk or env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
    if not sdk and sys.platform == "darwin":
        sdk = Path.home() / "Library/Android/sdk"
    if not sdk:
        raise ValueError("Android SDK not found; use --sdk.")
    sdk = Path(sdk).expanduser().resolve()
    for required in ("platforms/android-33/android.jar",
                     "build-tools/33.0.1"):
        if not (sdk / required).exists():
            raise ValueError("Missing SDK component: " + required)
    env["ANDROID_HOME"] = env["ANDROID_SDK_ROOT"] = str(sdk)
    env["GRADLE_USER_HOME"] = str(args.gradle_home.expanduser().resolve())
    return env, version.splitlines()[0]


def gate(args):
    appliance_host = getattr(args, "appliance_host", None)
    if appliance_host and not args.appliance:
        raise ValueError("--appliance-host requires --appliance")
    helpers = Path(__file__).resolve().parent
    repo = Path(git(helpers, "rev-parse", "--show-toplevel"))
    output_parent = args.output_parent.expanduser().resolve()
    if output_parent == repo or repo in output_parent.parents:
        raise ValueError("Evidence directory must be outside the source checkout.")
    output_parent.mkdir(parents=True, exist_ok=True)
    output = Path(tempfile.mkdtemp(prefix="qa-", dir=output_parent))
    record = {
        "requested_sha": args.sha,
        "source_sha": None,
        "gate_sha": None,
        "created_utc": datetime.now(timezone.utc).isoformat(),
        "command_exit_codes": {},
        "tracks": {k: "NOT_RUN" for k in (
            "preflight", "unit_tests", "debug_apk", "dependency_scan", "cleanup")},
        "ci": "NOT_RUN_BY_THIS_GATE",
        "emulator": "NOT_RUN",
        "physical_device": "NOT_RUN",
        "production": "NOT_EVALUATED",
        "build_profile": "appliance" if args.appliance else "upstream",
        "appliance_host": (appliance_host or "sms-dev.example.invalid") if args.appliance else None,
        "firebase_config": ("absent; no runtime network evidence" if args.appliance
                            else "placeholder; no runtime network evidence"),
        "firebase_dependencies": "NOT_CHECKED",
        "local_server_dependencies": "NOT_CHECKED",
    }
    tracks = record["tracks"]
    work_parent = None
    work = None
    added = False
    try:
        record["gate_sha"] = git(repo, "rev-parse", "HEAD")
        # Require the gate and its helper scripts to be tracked and unmodified.
        for name in (Path(__file__).name, "placeholder-google-services.sh",
                     "test_report.py", "osv_scan.py"):
            relative = str((helpers / name).relative_to(repo))
            git(repo, "ls-files", "--error-unmatch", relative)
        if git(repo, "status", "--porcelain", "--untracked-files=no", "--",
               str(helpers.relative_to(repo))):
            raise ValueError("Commit or restore changes to scripts/ci first.")
        check_sha(repo, args.sha)
        env, record["java_version"] = preflight(args)
        work_parent = Path(tempfile.mkdtemp(prefix="smsgate-qa-"))
        work = work_parent / "source"
        git(repo, "-c", "core.hooksPath=/dev/null", "worktree", "add",
            "--detach", str(work), args.sha)
        added = True
        record["source_sha"] = git(work, "rev-parse", "HEAD")
        if record["source_sha"] != args.sha:
            raise ValueError("Checked-out SHA mismatch.")
        if git(work, "status", "--porcelain"):
            raise ValueError("Disposable worktree is not clean.")
        if (work / "app/google-services.json").exists():
            raise ValueError("Target contains Firebase config; refusing to build.")
        if (work / "app/keystore.jks").exists():
            raise ValueError("Target contains signing material; refusing to build.")
        if not args.appliance and run(["bash", str(helpers / "placeholder-google-services.sh")],
               work, env, output / "placeholder.log"):
            raise RuntimeError("Placeholder creation failed.")
        tracks["preflight"] = "PASS"
        gradle = ["bash", "./gradlew", "--no-daemon", "--stacktrace"]
        gradle.append("-Pappliance=true" if args.appliance else "-Pappliance=false")
        if args.appliance:
            gradle.append("-PapplianceHost=" + (appliance_host or "sms-dev.example.invalid"))
        if args.offline:
            gradle.append("--offline")
        test_rc = run(gradle + ["testDebugUnitTest"], work, env, output / "tests.log")
        record["command_exit_codes"]["unit_tests"] = test_rc
        results = work / "app/build/test-results/testDebugUnitTest"
        summary = output / "unit-test-summary.json"
        if results.is_dir():
            shutil.copytree(results, output / "junit")
        if not results.is_dir():
            tracks["unit_tests"] = "BLOCKED" if test_rc else "FAIL"
        else:
            report_rc = run([sys.executable, str(helpers / "test_report.py"),
                             str(results), str(summary)],
                            work, env, output / "test-summary.log")
            valid = (report_rc == 0 and summary.is_file() and
                     test_summary_ok(json.loads(summary.read_text())))
            tracks["unit_tests"] = "PASS" if test_rc == 0 and valid else "FAIL"
        build_rc = run(gradle + ["assembleDebug"], work, env, output / "build.log")
        record["command_exit_codes"]["debug_apk"] = build_rc
        apk = work / "app/build/outputs/apk/debug/app-debug.apk"
        if build_rc == 0 and apk.is_file() and apk.stat().st_size:
            shutil.copy2(apk, output / apk.name)
            record["apk_sha256"] = sha256(output / apk.name)
            record["apk_bytes"] = (output / apk.name).stat().st_size
            tracks["debug_apk"] = "PASS"
        else:
            tracks["debug_apk"] = "FAIL"
        deps = output / "dependencies.txt"
        deps_rc = run(gradle + ["-q", ":app:dependencies", "--configuration",
                                "debugRuntimeClasspath"], work, env, deps)
        record["command_exit_codes"]["dependency_resolution"] = deps_rc
        dependency_text = deps.read_text(errors="replace")
        if deps_rc or re.search(r"\bFAILED\b", dependency_text):
            tracks["dependency_scan"] = "BLOCKED"
        else:
            has_firebase = bool(re.search(r"\bcom\.google\.firebase:", dependency_text))
            record["firebase_dependencies"] = "PRESENT" if has_firebase else "ABSENT"
            has_server = bool(re.search(r"\b(?:io\.netty:|io\.ktor:ktor-server-|com\.auth0:(?:java-jwt|jwks-rsa):|com\.fasterxml\.jackson\.core:|com\.google\.guava:guava:)", dependency_text))
            record["local_server_dependencies"] = "PRESENT" if has_server else "ABSENT"
            scan = output / "osv-report.json"
            rc = run([sys.executable, str(helpers / "osv_scan.py"),
                      str(deps), str(scan)], work, env, output / "osv.log")
            record["command_exit_codes"]["dependency_scan"] = rc
            if rc == 0 and scan.is_file():
                report = json.loads(scan.read_text())
                if report["coordinates"] > 0:
                    record["advisory_coordinates"] = len(report["affected"])
                    tracks["dependency_scan"] = "REPORT_ONLY"
                else:
                    tracks["dependency_scan"] = "BLOCKED"
            else:
                tracks["dependency_scan"] = "BLOCKED"
    except (OSError, ValueError, KeyError, RuntimeError,
            subprocess.SubprocessError) as exc:
        record["error"] = str(exc)
        if tracks["preflight"] != "PASS":
            tracks["preflight"] = "BLOCKED"
    finally:
        if added:
            try:
                # Only this invocation's newly created, detached worktree.
                git(repo, "worktree", "remove", "--force", str(work))
                tracks["cleanup"] = "PASS"
            except (OSError, subprocess.SubprocessError) as exc:
                tracks["cleanup"] = "BLOCKED"
                record["retained_worktree"] = str(work)
                record["cleanup_error"] = str(exc)
        if work_parent is not None:
            try:
                work_parent.rmdir()
            except OSError:
                record["retained_work_parent"] = str(work_parent)
                tracks["cleanup"] = "BLOCKED"
        record["gate"] = (
            "PASS" if not record.get("error")
            and all(tracks[k] == "PASS" for k in
                    ("preflight", "unit_tests", "debug_apk", "cleanup"))
            and tracks["dependency_scan"] == "REPORT_ONLY"
            and (not args.appliance or (record["firebase_dependencies"] == "ABSENT"
                                        and record["local_server_dependencies"] == "ABSENT"))
            else "NOT_PASS"
        )
        (output / "evidence.json").write_text(json.dumps(record, indent=2) + "\n")
        print(json.dumps(record, indent=2))
        print("EVIDENCE_DIR=" + str(output), flush=True)
    return 0 if record["gate"] == "PASS" else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sha", required=True, help="Full locally available commit SHA")
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--java-home", type=Path)
    parser.add_argument("--gradle-home", type=Path,
                        default=Path.home() / ".gradle-smsgate-qa")
    parser.add_argument("--output-parent", type=Path,
                        default=Path.home() / "smsgate-qa-evidence")
    parser.add_argument("--appliance", action="store_true",
                        help="Build explicit appliance profile without Firebase config")
    parser.add_argument("--appliance-host", help="Approved DNS hostname; defaults to a non-routable fixture")
    parser.add_argument("--offline", action="store_true",
                        help="Gradle offline only; OSV scan still needs internet")
    args = parser.parse_args()
    try:
        return gate(args)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        print("BLOCKED: " + str(exc), file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
