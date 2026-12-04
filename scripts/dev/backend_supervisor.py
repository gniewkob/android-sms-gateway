#!/usr/bin/env python3
"""Bounded foreground DEV supervision; no deployment, migrations or cron changes."""
import argparse
import contextlib
import fcntl
import hashlib
import http.client
import json
import logging
from logging.handlers import RotatingFileHandler
import os
from pathlib import Path
import signal
import socket
import stat
import subprocess
import threading
import time

MAX_SECONDS = 300
CA = "/usr/local/share/certs/ca-root-nss.crt"


def owned_file(path, private=False):
    st = path.lstat()
    if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid():
        raise ValueError("Unexpected file type or owner")
    if st.st_mode & (0o077 if private else 0o022):
        raise ValueError("Unsafe file permissions")
    return path


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


@contextlib.contextmanager
def exclusive(directory):
    # Never unlink the lock: competing processes must lock the same inode.
    fd = os.open(directory / "supervisor.lock",
                 os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW, 0o600)
    try:
        st = os.fstat(fd)
        if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077:
            raise ValueError("Unsafe lock file")
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        yield fd
    finally:
        os.close(fd)


def health(port, path, timeout=1.0):
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=timeout)
    try:
        conn.request("GET", path, headers={"Connection": "close"})
        return conn.getresponse().status == 200
    except (OSError, http.client.HTTPException):
        return False
    finally:
        conn.close()


def port_free(port):
    # Conservative preflight; not a reservation or proof of ownership.
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        try:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("127.0.0.1", port))
            return True
        except OSError:
            return False


def stop_child(child, grace=5):
    if child.poll() is None:
        child.terminate()
        try:
            child.wait(timeout=grace)
        except subprocess.TimeoutExpired:
            child.kill()
            child.wait(timeout=grace)


def supervise(command, directory, env, port, duration, stop, record,
              *, startup=20, interval=2, failures=3, restart_limit=3, backoff=2,
              held_lock=None, prelaunch=lambda: None):
    """Own only our Popen child. Return 0 on bounded healthy completion or clean stop,
    nonzero on exhausted budget, occupied port or process that never became ready."""
    deadline = time.monotonic() + duration
    with (exclusive(directory) if held_lock is None else contextlib.nullcontext(held_lock)) as lock:
        for attempt in range(restart_limit + 1):
            if stop.is_set():
                record("STOPPED")
                return 0
            if time.monotonic() >= deadline or not port_free(port):
                record("START_BLOCKED")
                return 1
            prelaunch()
            if stop.is_set():
                record("STOPPED")
                return 0
            if time.monotonic() >= deadline:
                record("START_BLOCKED")
                return 1
            child = subprocess.Popen(command, cwd=directory, env=env,
                                     stdin=subprocess.DEVNULL,
                                     stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                     pass_fds=(lock,))
            healthy = False
            try:
                record("CHILD_STARTED")
                ready_by = min(deadline, time.monotonic() + startup)
                misses = 0
                last_ok = False
                while not stop.is_set() and time.monotonic() < deadline:
                    if child.poll() is not None:
                        last_ok = False
                        record("CHILD_EXITED")
                        break
                    ok = health(port, "/health/live") and health(port, "/health/ready")
                    if child.poll() is not None:
                        last_ok = False
                        record("CHILD_EXITED")
                        break
                    last_ok = ok
                    if ok:
                        if not healthy:
                            record("READY")
                        healthy = True
                        misses = 0
                    elif not healthy:
                        if time.monotonic() >= ready_by:
                            record("STARTUP_TIMEOUT")
                            break
                    else:
                        misses += 1
                        if misses >= failures:
                            record("HEALTH_FAILURE")
                            break
                    stop.wait(min(interval, max(0, deadline - time.monotonic())))
            finally:
                stop_child(child)
                record("CHILD_STOPPED")
            if stop.is_set():
                record("STOPPED")
                return 0
            if time.monotonic() >= deadline:
                record("WINDOW_COMPLETE" if healthy and last_ok else "WINDOW_FAILED")
                return 0 if healthy and last_ok else 1
            if attempt == restart_limit:
                record("RESTART_BUDGET_EXHAUSTED")
                return 1
            record("RESTART_SCHEDULED")
            stop.wait(min(backoff * (2 ** attempt), max(0, deadline - time.monotonic())))
    return 1


@contextlib.contextmanager
def lifecycle_log(directory, *, max_bytes=65536, backups=3):
    """Call under the exclusive lock. Only fixed lifecycle events are recorded."""
    for suffix in [""] + [f".{n}" for n in range(1, backups + 1)]:
        path = directory / ("supervisor.log" + suffix)
        if path.exists() or path.is_symlink():
            owned_file(path, private=True)
    logger = logging.Logger("supervisor")
    handler = RotatingFileHandler(directory / "supervisor.log",
                                  maxBytes=max_bytes, backupCount=backups)
    handler.setFormatter(logging.Formatter("%(asctime)s %(message)s"))
    logger.addHandler(handler)
    try:
        yield logger.info
    finally:
        logger.removeHandler(handler)
        handler.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, required=True)
    parser.add_argument("--binary-sha256", required=True)
    parser.add_argument("--config-sha256", required=True)
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--duration", type=int, required=True)
    parser.add_argument("--authorized-dev-window", action="store_true")
    args = parser.parse_args()
    if not args.authorized_dev_window or not 1 <= args.duration <= MAX_SECONDS or not 1024 <= args.port <= 65535:
        parser.error("Explicit bounded DEV window required")
    os.umask(0o077)
    directory = args.directory
    st = directory.lstat()
    if not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077:
        raise ValueError("Dedicated private directory required")
    directory = directory.resolve()
    binary = owned_file(directory / "sms-gateway")
    config = owned_file(directory / "config.yml", private=True)
    def prelaunch():
        owned_file(binary)
        owned_file(config, private=True)
        if (digest(binary) != args.binary_sha256 or digest(config) != args.config_sha256
                or os.path.lexists(directory / ".env")):
            raise ValueError("Artifact mismatch or unexpected environment file")
    prelaunch()
    # Existing DEV configuration is JSON (valid YAML); reject other shapes.
    data = json.loads(config.read_text())
    if data["http"]["listen"] != f"127.0.0.1:{args.port}" or data["gateway"]["mode"] != "private":
        raise ValueError("Unexpected listener or mode")
    if not Path(CA).is_file():
        raise ValueError("System CA unavailable")
    with exclusive(directory) as lock, lifecycle_log(directory) as record:
        stop = threading.Event()
        for sig in (signal.SIGTERM, signal.SIGINT):
            signal.signal(sig, lambda *_: stop.set())
        env = {"HOME": str(Path.home()), "PATH": "/usr/local/bin:/usr/bin:/bin",
               "TZ": "UTC", "SSL_CERT_FILE": CA, "SSL_CERT_DIR": "/etc/ssl/certs",
               "CONFIG_PATH": str(config)}
        return supervise([str(binary), "start"], directory, env, args.port,
                         args.duration, stop, record, held_lock=lock, prelaunch=prelaunch)


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, KeyError, TypeError) as exc:
        # Never print config values, child output or provider exception text.
        print("SUPERVISOR_BLOCKED=" + type(exc).__name__)
        raise SystemExit(1)
