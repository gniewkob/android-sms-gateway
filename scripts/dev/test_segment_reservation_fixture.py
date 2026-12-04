"""Transport-neutral synthetic SQLite experiment; not an operational ledger.

No SMS, provider SDK, application database, network, recipient, or real data.
Run: python3 scripts/dev/test_segment_reservation_fixture.py
"""
import concurrent.futures
import sqlite3
import tempfile
import threading
import unittest
from pathlib import Path


class FixtureLedger:
    """A test-only model of atomic conservative budget reservation."""

    def __init__(self, path):
        self.path = Path(path)

    def initialize(self):
        # Explicit test setup, never silently recreate a missing ledger.
        with self.path.open("xb"):
            pass
        db = sqlite3.connect(self.path)
        try:
            db.execute("PRAGMA synchronous=FULL")
            db.execute(
                "CREATE TABLE reservations ("
                "id TEXT PRIMARY KEY NOT NULL, at_ms INTEGER NOT NULL, "
                "units INTEGER NOT NULL CHECK(units > 0))"
            )
            db.commit()
        finally:
            db.close()

    def reserve(self, key, now, period, limit, segments, recipients,
                *, fail_before_commit=False):
        numbers = (now, period, limit, segments, recipients)
        if (not isinstance(key, str) or not key or
                any(type(n) is not int for n in numbers) or now < 0 or
                min(period, limit, segments, recipients) <= 0 or
                max(numbers) > 2**63 - 1):
            return "INVALID"
        units = segments * recipients
        db = None
        try:
            db = sqlite3.connect(self.path.resolve().as_uri() + "?mode=rw",
                                 uri=True, timeout=5, isolation_level=None)
            db.execute("PRAGMA synchronous=FULL")
            db.execute("BEGIN IMMEDIATE")
            rows = db.execute("SELECT id, at_ms, units FROM reservations").fetchall()
            if any(type(at) is not int or at < 0 or at > now or
                   type(count) is not int or count <= 0 for _, at, count in rows):
                return "INVALID"
            # Replay is never a new grant, even if the old reservation has expired.
            if any(old_key == key for old_key, _, _ in rows):
                return "ALREADY_RESERVED"
            if units > limit:
                return "EXCEEDS_LIMIT"
            used = sum(count for _, at, count in rows if at >= now - period)
            if used + units > limit:
                return "EXHAUSTED"
            db.execute("INSERT INTO reservations VALUES (?, ?, ?)", (key, now, units))
            if fail_before_commit:
                raise sqlite3.OperationalError("synthetic transaction failure")
            db.commit()
            return "RESERVED"
        except (sqlite3.Error, OSError, OverflowError):
            return "STORAGE_FAILURE"
        finally:
            if db is not None:
                db.close()  # Rolls back an uncommitted transaction, including early exits.


class DurableReservationFixtureTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / "fixture.sqlite"
        self.ledger = FixtureLedger(self.path)
        self.ledger.initialize()

    def reserve(self, key="a", now=100_000, period=60_000, limit=6,
                segments=3, recipients=2, **kwargs):
        return self.ledger.reserve(key, now, period, limit, segments, recipients, **kwargs)

    def test_exact_budget_and_exhaustion(self):
        self.assertEqual(self.reserve(), "RESERVED")
        self.assertEqual(self.reserve("b", segments=1, recipients=1), "EXHAUSTED")

    def test_reopen_preserves_charge_and_deduplication(self):
        self.assertEqual(self.reserve(), "RESERVED")
        self.ledger = FixtureLedger(self.path)
        self.assertEqual(self.reserve(), "ALREADY_RESERVED")
        self.assertEqual(self.reserve("b"), "EXHAUSTED")
        self.assertEqual(self.reserve(now=160_001), "ALREADY_RESERVED")

    def test_boundary_and_expiry_without_refund(self):
        self.assertEqual(self.reserve(), "RESERVED")
        self.assertEqual(self.reserve("b", now=160_000), "EXHAUSTED")
        self.assertEqual(self.reserve("b", now=160_001), "RESERVED")

    def test_atomic_concurrent_reservations(self):
        barrier = threading.Barrier(8)
        def attempt(i):
            barrier.wait(timeout=5)
            return self.reserve(str(i), segments=2, recipients=1)
        with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
            outcomes = list(pool.map(attempt, range(8)))
        self.assertEqual(outcomes.count("RESERVED"), 3)
        self.assertEqual(outcomes.count("EXHAUSTED"), 5)

    def test_concurrent_replay_never_grants_twice(self):
        barrier = threading.Barrier(2)
        def attempt(_):
            barrier.wait(timeout=5)
            return self.reserve()
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            outcomes = list(pool.map(attempt, range(2)))
        self.assertCountEqual(outcomes, ["RESERVED", "ALREADY_RESERVED"])

    def test_failure_before_commit_rolls_back(self):
        self.assertEqual(self.reserve(fail_before_commit=True), "STORAGE_FAILURE")
        self.ledger = FixtureLedger(self.path)
        self.assertEqual(self.reserve(), "RESERVED")

    def test_missing_storage_not_recreated(self):
        self.path.unlink()
        self.assertEqual(self.reserve(), "STORAGE_FAILURE")
        self.assertFalse(self.path.exists())

    def test_clock_rollback_fails_closed(self):
        self.assertEqual(self.reserve(), "RESERVED")
        self.assertEqual(self.reserve("b", now=99_999), "INVALID")

    def test_longer_window_preserves_history(self):
        self.assertEqual(self.reserve(), "RESERVED")
        self.assertEqual(self.reserve("b", now=160_001, period=120_000), "EXHAUSTED")

    def test_invalid_or_oversized_request(self):
        self.assertEqual(self.reserve(segments=0), "INVALID")
        self.assertEqual(self.reserve(period=0), "INVALID")
        self.assertEqual(self.reserve(limit=5), "EXCEEDS_LIMIT")
        self.assertEqual(self.reserve(segments=2**31-1, recipients=2**31-1), "EXCEEDS_LIMIT")

    def test_corrupt_storage_fails_closed(self):
        self.path.write_bytes(b"synthetic invalid sqlite fixture")
        self.assertEqual(self.reserve(), "STORAGE_FAILURE")


if __name__ == "__main__":
    unittest.main(verbosity=2)
