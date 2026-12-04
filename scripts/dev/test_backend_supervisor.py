#!/usr/bin/env python3
"""Synthetic process supervision fixtures; no backend, database or credentials."""
import os
from pathlib import Path
import socket
import select
import time
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

from backend_supervisor import exclusive, supervise, owned_file, stop_child, port_free, lifecycle_log

FAKE = """
import sys
from pathlib import Path
from http.server import BaseHTTPRequestHandler, HTTPServer
port, mode = int(sys.argv[1]), sys.argv[2]
if mode == "crash":
    sys.exit(7)
if mode == "crash-once":
    marker = Path("fixture-crashed")
    if not marker.exists():
        marker.touch()
        sys.exit(7)
lose_readiness = False
if mode == "ready-loss-once":
    marker = Path("fixture-readiness-lost")
    lose_readiness = not marker.exists()
    marker.touch()
class Handler(BaseHTTPRequestHandler):
    ready_checks = 0
    def log_message(self, *_):
        pass
    def do_GET(self):
        if self.path not in ("/health/live", "/health/ready"):
            self.send_response(404)
        else:
            if self.path == "/health/ready":
                Handler.ready_checks += 1
            failed = mode == "unready" or (
                lose_readiness and self.path == "/health/ready" and Handler.ready_checks > 2
            )
            self.send_response(503 if failed else 200)
        self.end_headers()
HTTPServer(("127.0.0.1", port), Handler).serve_forever()
"""


class SupervisorTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        reserved = os.environ.get("SMSGATE_QA_PORT")
        if reserved is not None:
            self.port = int(reserved)
            if not 1024 <= self.port <= 65535:
                raise ValueError("Dedicated nonprivileged QA port required")
            self.assertTrue(port_free(self.port), "Reserved QA port unavailable")
        else:
            with socket.socket() as sock:
                sock.bind(("127.0.0.1", 0))
                self.port = sock.getsockname()[1]
        self.stop = threading.Event()
        self.events = []
        self.env = {"PATH": os.defpath, "PYTHONDONTWRITEBYTECODE": "1"}

    def run_fake(self, mode, duration=2, **options):
        config = dict(startup=0.7, interval=0.05, failures=2,
                      restart_limit=2, backoff=0.05)
        config.update(options)
        return supervise([sys.executable, "-c", FAKE, str(self.port), mode],
                         self.root, self.env, self.port, duration, self.stop,
                         self.events.append, **config)

    def test_healthy_window_and_cleanup(self):
        self.assertEqual(self.run_fake("healthy"), 0, self.events)
        self.assertIn("READY", self.events)
        self.assertEqual(self.events[-1], "WINDOW_COMPLETE")
        self.assertEqual(self.events.count("CHILD_STARTED"), 1)
        self.assertEqual(self.events.count("CHILD_STOPPED"), 1)

    def test_crash_restarts_and_recovers(self):
        self.assertEqual(self.run_fake("crash-once", duration=3), 0, self.events)
        self.assertIn("CHILD_EXITED", self.events)
        self.assertEqual(self.events.count("RESTART_SCHEDULED"), 1)
        self.assertEqual(self.events.count("CHILD_STARTED"), 2)
        self.assertEqual(self.events.count("CHILD_STOPPED"), 2)
        self.assertIn("READY", self.events)

    def test_restart_budget(self):
        self.assertEqual(self.run_fake("crash", duration=5, restart_limit=1), 1)
        self.assertEqual(self.events.count("CHILD_STARTED"), 2)
        self.assertEqual(self.events.count("CHILD_STOPPED"), 2)
        self.assertEqual(self.events[-1], "RESTART_BUDGET_EXHAUSTED")

    def test_unready_never_becomes_healthy(self):
        self.assertEqual(self.run_fake("unready", duration=3, restart_limit=0), 1)
        self.assertIn("STARTUP_TIMEOUT", self.events)
        self.assertNotIn("READY", self.events)

    def test_occupied_port_refuses_to_launch(self):
        with socket.socket() as sock:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("127.0.0.1", self.port))
            sock.listen(1)
            self.assertEqual(self.run_fake("healthy"), 1)
            self.assertEqual(self.events, ["START_BLOCKED"])
            self.assertEqual(sock.getsockname()[1], self.port)

    def test_exclusive_lock_refuses_second_owner(self):
        with exclusive(self.root):
            with self.assertRaises(BlockingIOError):
                with exclusive(self.root):
                    self.fail("Second owner acquired lock")
        with exclusive(self.root):
            pass

    def test_operator_stop_never_restarts(self):
        def record(event):
            self.events.append(event)
            if event == "READY":
                self.stop.set()
        result = supervise([sys.executable, "-c", FAKE, str(self.port), "healthy"],
                           self.root, self.env, self.port, 4, self.stop,
                           record, interval=0.05)
        self.assertEqual(result, 0, self.events)
        self.assertEqual(self.events[-2:], ["CHILD_STOPPED", "STOPPED"])
        self.assertNotIn("RESTART_SCHEDULED", self.events)

    def test_prelaunch_failure_does_not_spawn(self):
        def reject():
            raise ValueError("fixture")
        with patch("backend_supervisor.subprocess.Popen") as popen:
            with self.assertRaises(ValueError):
                self.run_fake("healthy", prelaunch=reject)
            popen.assert_not_called()

    def test_private_file_and_symlink_checks(self):
        file = self.root / "fixture"
        file.write_text("synthetic")
        file.chmod(0o600)
        self.assertEqual(owned_file(file, private=True), file)
        file.chmod(0o644)
        with self.assertRaises(ValueError):
            owned_file(file, private=True)
        link = self.root / "link"
        link.symlink_to(file)
        with self.assertRaises(ValueError):
            owned_file(link)

    def test_stop_escalation_is_limited_to_child(self):
        with patch("backend_supervisor.subprocess.Popen") as factory:
            child = factory.return_value
            child.poll.return_value = None
            child.wait.side_effect = [subprocess.TimeoutExpired("fixture", 0.1), 0]
            stop_child(child, grace=0.1)
            child.terminate.assert_called_once_with()
            child.kill.assert_called_once_with()


    def test_readiness_loss_triggers_restart_and_recovery(self):
        self.assertEqual(self.run_fake("ready-loss-once", duration=3), 0, self.events)
        self.assertEqual(self.events.count("READY"), 2, self.events)
        self.assertEqual(self.events.count("HEALTH_FAILURE"), 1, self.events)
        self.assertEqual(self.events.count("RESTART_SCHEDULED"), 1)
        self.assertEqual(self.events.count("CHILD_STOPPED"), 2)
        self.assertEqual(self.events[-1], "WINDOW_COMPLETE")

    def test_stop_during_prelaunch_does_not_spawn(self):
        with patch("backend_supervisor.subprocess.Popen") as popen:
            self.assertEqual(self.run_fake("healthy", prelaunch=self.stop.set), 0)
            popen.assert_not_called()
        self.assertEqual(self.events, ["STOPPED"])

    def test_deadline_during_prelaunch_does_not_spawn(self):
        with patch("backend_supervisor.subprocess.Popen") as popen, \
                patch("backend_supervisor.time.monotonic", side_effect=[0, 0, 3]):
            self.assertEqual(self.run_fake("healthy", duration=2), 1)
            popen.assert_not_called()
        self.assertEqual(self.events, ["START_BLOCKED"])

    def test_lifecycle_log_rotation_and_permissions(self):
        previous = os.umask(0o077)
        try:
            with exclusive(self.root), lifecycle_log(self.root, max_bytes=256, backups=3) as record:
                for _ in range(100):
                    record("CHILD_STARTED")
                record("WINDOW_COMPLETE")
        finally:
            os.umask(previous)
        logs = sorted(self.root.glob("supervisor.log*"))
        self.assertEqual(len(logs), 4)
        for log in logs:
            self.assertLessEqual(log.stat().st_size, 256)
            self.assertEqual(log.stat().st_mode & 0o777, 0o600)
        self.assertIn("WINDOW_COMPLETE", (self.root / "supervisor.log").read_text())

    def test_log_symlink_rejected_without_writing_target(self):
        target = self.root / "fixture-log-target"
        target.write_text("unchanged")
        (self.root / "supervisor.log.1").symlink_to(target)
        with exclusive(self.root), self.assertRaises(ValueError):
            with lifecycle_log(self.root):
                self.fail("Unexpected log initialization")
        self.assertEqual(target.read_text(), "unchanged")
        self.assertFalse((self.root / "supervisor.log").exists())

    def test_inherited_lock_survives_supervisor_death(self):
        # The only forcibly terminated process is this test's own synthetic supervisor.
        # Its synthetic child has a bounded lifetime and can exit via a fixture marker.
        child_code = """import time
from pathlib import Path
deadline = time.monotonic() + 8
while not Path("release-child").exists() and time.monotonic() < deadline:
    time.sleep(0.02)
"""
        parent_code = """import sys, threading
from pathlib import Path
sys.path.insert(0, sys.argv[1])
from backend_supervisor import supervise
root = Path(sys.argv[2])
supervise([sys.executable, "-c", sys.argv[4]], root, {},
          int(sys.argv[3]), 6, threading.Event(),
          lambda event: print(event, flush=True), interval=0.1)
"""
        parent = subprocess.Popen(
            [sys.executable, "-c", parent_code, str(Path(__file__).resolve().parent),
             str(self.root), str(self.port), child_code],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
            env=self.env
        )
        try:
            self.assertTrue(select.select([parent.stdout], [], [], 4)[0],
                            "Synthetic supervisor did not launch")
            self.assertEqual(parent.stdout.readline().strip(), "CHILD_STARTED")
            parent.kill()
            parent.wait(timeout=3)
            with self.assertRaises(BlockingIOError):
                with exclusive(self.root):
                    self.fail("Inherited lock was released while child remained alive")
        finally:
            (self.root / "release-child").touch()
            if parent.poll() is None:
                parent.kill()
                parent.wait(timeout=3)
            parent.stdout.close()
            deadline = time.monotonic() + 9
            while True:
                try:
                    with exclusive(self.root):
                        break
                except BlockingIOError:
                    if time.monotonic() >= deadline:
                        self.fail("Synthetic child failed to release lock")
                    time.sleep(0.05)


if __name__ == "__main__":
    unittest.main(verbosity=2)
