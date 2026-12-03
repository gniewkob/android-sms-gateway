#!/usr/bin/env python3
"""Synthetic end-to-end tests for the local gate; no Android SDK or network."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = Path(__file__).resolve().parent

FAKE_GRADLE = """#!/usr/bin/env bash
set -eu
if [[ "$*" == *-Pappliance=true* ]]; then
  test ! -e app/google-services.json
else
  test -f app/google-services.json
fi
case "$*" in
  *testDebugUnitTest*)
    if [[ "${FAKE_CASE:-}" == no-results ]]; then exit 0; fi
    mkdir -p app/build/test-results/testDebugUnitTest
    if [[ "${FAKE_CASE:-}" == failing-test ]]; then
      printf '<testsuite name="fake" tests="1" failures="1" errors="0" skipped="0"/>'
    else
      printf '<testsuite name="fake" tests="1" failures="0" errors="0" skipped="0"/>'
    fi > app/build/test-results/testDebugUnitTest/TEST-fake.xml
    if [[ "${FAKE_CASE:-}" == failing-test ]]; then exit 1; fi
    ;;
  *assembleDebug*)
    if [[ "${FAKE_CASE:-}" == failing-build ]]; then exit 1; fi
    mkdir -p app/build/outputs/apk/debug
    printf 'synthetic artifact, NOT an APK' > app/build/outputs/apk/debug/app-debug.apk
    ;;
  *debugRuntimeClasspath*)
    if [[ "${FAKE_CASE:-}" == unresolved-dependency ]]; then
      printf 'example:fixture:1.0 FAILED\\n'
    elif [[ "${FAKE_CASE:-}" == firebase-dependency ]]; then
      printf 'com.google.firebase:firebase-messaging:1.0\\n'
    elif [[ "${FAKE_CASE:-}" == server-dependency ]]; then
      printf 'io.netty:netty-codec:4.1.86.Final\\n'
    else
      printf 'example:fixture:1.0\\n'
    fi
    ;;
  *) exit 99 ;;
esac
"""


class GateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="smsgate-gate-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.repo = self.root / "repo"
        self.repo.mkdir()
        self.git("init", "-q")
        self.git("config", "user.name", "Synthetic fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        scripts = self.repo / "scripts/ci"
        scripts.mkdir(parents=True)
        for name in ("local_release_gate.py", "test_report.py",
                     "placeholder-google-services.sh"):
            shutil.copyfile(HERE / name, scripts / name)
        # Stub the network-dependent report step. No live OSV query.
        (scripts / "osv_scan.py").write_text(
            'import json,sys\n'
            'json.dump({"coordinates":1,"affected":[]},open(sys.argv[2],"w"))\n'
        )
        self.gate_script = scripts / "local_release_gate.py"
        (self.repo / "app").mkdir()
        (self.repo / "app/fixture").write_text("synthetic")
        (self.repo / "gradlew").write_text(FAKE_GRADLE)
        self.git("add", ".")
        self.git("commit", "-qm", "Synthetic test fixture")
        self.sha = self.git("rev-parse", "HEAD")
        self.jdk = self.root / "jdk"
        (self.jdk / "bin").mkdir(parents=True)
        java = self.jdk / "bin/java"
        java.write_text('#!/bin/sh\nprintf \'openjdk version "17.0.10"\\n\' >&2\n')
        java.chmod(0o755)
        self.sdk = self.root / "sdk"
        (self.sdk / "platforms/android-33").mkdir(parents=True)
        (self.sdk / "platforms/android-33/android.jar").touch()
        (self.sdk / "build-tools/33.0.1").mkdir(parents=True)

    def git(self, *args):
        return subprocess.check_output(
            ["git", *args], cwd=self.repo, text=True, stderr=subprocess.PIPE
        ).strip()

    def invoke(self, case="", sha=None, appliance=False):
        env = os.environ.copy()
        env["FAKE_CASE"] = case
        proc = subprocess.run(
            [sys.executable, str(self.gate_script), "--sha", sha or self.sha,
             "--java-home", str(self.jdk), "--sdk", str(self.sdk),
             "--gradle-home", str(self.root / "gradle"),
             "--output-parent", str(self.root / "evidence")]
            + (["--appliance"] if appliance else []),
            cwd=self.repo, env=env, text=True, capture_output=True
        )
        records = list((self.root / "evidence").glob("qa-*/evidence.json"))
        self.assertEqual(len(records), 1, proc.stdout + proc.stderr)
        evidence = json.loads(records[0].read_text())
        self.assertEqual(len([s for s in self.git("worktree", "list", "--porcelain").splitlines()
                              if s.startswith("worktree ")]), 1)
        self.assertEqual(self.git("status", "--porcelain"), "")
        return proc, evidence, records[0].parent

    def test_exact_sha_and_artifacts(self):
        proc, record, out = self.invoke()
        self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
        self.assertEqual(record["source_sha"], self.sha)
        self.assertEqual(record["gate_sha"], self.sha)
        self.assertEqual(record["gate"], "PASS")
        self.assertEqual(record["tracks"]["unit_tests"], "PASS")
        self.assertEqual(record["tracks"]["dependency_scan"], "REPORT_ONLY")
        self.assertEqual(len(record["apk_sha256"]), 64)
        self.assertTrue((out / "junit/TEST-fake.xml").is_file())
        self.assertTrue((out / "app-debug.apk").is_file())
        self.assertFalse((self.repo / "app/google-services.json").exists())
        self.assertEqual(record["physical_device"], "NOT_RUN")

    def test_appliance_without_firebase_config(self):
        proc, record, _ = self.invoke(appliance=True)
        self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
        self.assertEqual(record["build_profile"], "appliance")
        self.assertEqual(record["firebase_dependencies"], "ABSENT")
        self.assertEqual(record["local_server_dependencies"], "ABSENT")

    def test_appliance_with_firebase_dependency_cannot_pass(self):
        proc, record, _ = self.invoke("firebase-dependency", appliance=True)
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["firebase_dependencies"], "PRESENT")

    def test_appliance_with_server_dependency_cannot_pass(self):
        proc, record, _ = self.invoke("server-dependency", appliance=True)
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["local_server_dependencies"], "PRESENT")

    def test_no_test_results_cannot_pass(self):
        proc, record, _ = self.invoke("no-results")
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["unit_tests"], "FAIL")

    def test_failed_tests_cannot_pass(self):
        proc, record, _ = self.invoke("failing-test")
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["unit_tests"], "FAIL")

    def test_failed_build_cannot_pass(self):
        proc, record, out = self.invoke("failing-build")
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["debug_apk"], "FAIL")
        self.assertEqual(record["command_exit_codes"]["debug_apk"], 1)
        self.assertFalse((out / "app-debug.apk").exists())

    def test_unresolved_dependencies_cannot_pass(self):
        proc, record, _ = self.invoke("unresolved-dependency")
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["dependency_scan"], "BLOCKED")

    def test_unknown_sha_cannot_pass(self):
        proc, record, _ = self.invoke(sha="0" * 40)
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["preflight"], "BLOCKED")
        self.assertIsNone(record["source_sha"])

    def test_refuses_existing_config(self):
        (self.repo / "app/google-services.json").write_text("{}")
        self.git("add", "app/google-services.json")
        self.git("commit", "-qm", "Synthetic config")
        proc, record, _ = self.invoke(sha=self.git("rev-parse", "HEAD"))
        self.assertNotEqual(proc.returncode, 0)
        self.assertEqual(record["tracks"]["preflight"], "BLOCKED")
        self.assertEqual((self.repo / "app/google-services.json").read_text(), "{}")


if __name__ == "__main__":
    unittest.main()
