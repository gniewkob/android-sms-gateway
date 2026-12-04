#!/usr/bin/env python3
"""Synthetic process supervision fixtures; no backend, database or credentials."""
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

from backend_supervisor import exclusive, supervise, owned_file, stop_child, port_free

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
class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass
    def do_GET(self):
        if self.path not in ("/health/live", "/health/ready"):
            self.send_response(404)
        else:
            self.send_response(503 if mode == "unready" else 200)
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


if __name__ == "__main__":
    unittest.main(verbosity=2)
