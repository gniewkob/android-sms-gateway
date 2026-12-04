"""Synthetic P3/P4 retention decision fixture; never deletes or opens data.

Durations and timestamps are fictional test units, not approved retention periods.
No transport, application storage, provider, or personal data.
"""
import unittest
from dataclasses import dataclass, replace


CATEGORIES = frozenset({"logs", "audit", "queue", "inbox", "reservation", "backup"})
STATES = frozenset({"settled", "pending", "unknown"})


@dataclass(frozen=True)
class Record:
    category: str
    created_at: int
    state: str = "settled"
    hold: bool = False
    protected_until: int = 0


def retention_decision(record, now, durations, *, budget_window, dedup_window):
    """Return eligibility only, never permission to delete or an actual deletion.

    The caller would need an approved complete policy, a trusted clock, complete
    protection metadata, and atomic revalidation before any real deletion.
    """
    if type(now) is not int or now < 0:
        return "INVALID"
    if (type(durations) is not dict or set(durations) != CATEGORIES or
            any(type(v) is not int or v <= 0 for v in durations.values())):
        return "INVALID"
    if any(type(v) is not int or v <= 0 for v in (budget_window, dedup_window)):
        return "INVALID"
    if not isinstance(record, Record):
        return "INVALID"
    if (type(record.category) is not str or record.category not in CATEGORIES or
            type(record.state) is not str or record.state not in STATES or
            type(record.created_at) is not int or not 0 <= record.created_at <= now or
            type(record.protected_until) is not int or record.protected_until < 0 or
            type(record.hold) is not bool):
        return "INVALID"
    if record.hold or record.state in {"pending", "unknown"}:
        return "PROTECTED"
    if record.category == "backup":
        return "MANUAL_REVIEW"
    if now <= record.protected_until:
        return "PROTECTED"
    age = now - record.created_at
    if record.category == "reservation" and age <= max(budget_window, dedup_window):
        return "PROTECTED"
    if age <= durations[record.category]:
        return "RETAIN"
    if record.category == "reservation":
        # Expired cost accounting does not establish that a replay is impossible.
        # Require a separate deduplication/archival decision; never grant deletion here.
        return "MANUAL_REVIEW"
    return "ELIGIBLE_FOR_REVIEW"


class RetentionPolicyFixtureTest(unittest.TestCase):
    def setUp(self):
        self.policy = {"logs": 10, "audit": 40, "queue": 30, "inbox": 20,
                       "reservation": 5, "backup": 60}

    def check(self, record, now=100, policy=None, budget=20, dedup=50):
        return retention_decision(
            record, now, self.policy if policy is None else policy,
            budget_window=budget, dedup_window=dedup)

    def test_category_specific_durations(self):
        self.assertEqual(self.check(Record("logs", 85)), "ELIGIBLE_FOR_REVIEW")
        self.assertEqual(self.check(Record("audit", 85)), "RETAIN")
        self.assertEqual(self.check(Record("inbox", 85)), "RETAIN")

    def test_exact_expiry_is_retained(self):
        self.assertEqual(self.check(Record("logs", 90)), "RETAIN")
        self.assertEqual(self.check(Record("logs", 89)), "ELIGIBLE_FOR_REVIEW")

    def test_missing_or_unrecognized_policy_fails_closed(self):
        for policy in ({}, {k: v for k, v in self.policy.items() if k != "audit"},
                       dict(self.policy, unknown=10)):
            self.assertEqual(self.check(Record("logs", 0), policy=policy), "INVALID")

    def test_bad_duration_fails_closed(self):
        for value in (0, -1, True, 1.5, None):
            self.assertEqual(self.check(Record("logs", 0),
                                       policy=dict(self.policy, logs=value)), "INVALID")

    def test_bad_clock_or_future_record(self):
        self.assertEqual(self.check(Record("logs", 101)), "INVALID")
        self.assertEqual(self.check(Record("logs", 0), now=-1), "INVALID")
        self.assertEqual(self.check(Record("logs", -1)), "INVALID")

    def test_pending_and_unknown_protected(self):
        for state in ("pending", "unknown"):
            for category in ("queue", "reservation", "audit"):
                self.assertEqual(self.check(Record(category, 0, state)), "PROTECTED")

    def test_explicit_hold_protected(self):
        self.assertEqual(self.check(Record("logs", 0, hold=True)), "PROTECTED")

    def test_protection_boundary_inclusive(self):
        record = Record("logs", 0, protected_until=100)
        self.assertEqual(self.check(record), "PROTECTED")
        self.assertEqual(self.check(record, now=101), "ELIGIBLE_FOR_REVIEW")

    def test_budget_window_not_shortened_by_retention(self):
        record = Record("reservation", 80)
        self.assertEqual(self.check(record, budget=20, dedup=1), "PROTECTED")
        self.assertEqual(self.check(record, now=101, budget=20, dedup=1), "MANUAL_REVIEW")

    def test_dedup_window_not_shortened_by_retention(self):
        record = Record("reservation", 50)
        self.assertEqual(self.check(record), "PROTECTED")
        self.assertEqual(self.check(record, now=101), "MANUAL_REVIEW")

    def test_extended_window_keeps_history_protected(self):
        record = Record("reservation", 30)
        self.assertEqual(self.check(record), "MANUAL_REVIEW")
        self.assertEqual(self.check(record, dedup=100), "PROTECTED")

    def test_backups_require_separate_review(self):
        self.assertEqual(self.check(Record("backup", 0)), "MANUAL_REVIEW")

    def test_invalid_metadata_or_protection_windows(self):
        record = Record("logs", 0)
        for invalid in (replace(record, category="other"),
                        replace(record, state="other"),
                        replace(record, hold="false"),
                        replace(record, protected_until=-1)):
            self.assertEqual(self.check(invalid), "INVALID")
        self.assertEqual(self.check(record, budget=0), "INVALID")
        self.assertEqual(self.check(record, dedup=True), "INVALID")


if __name__ == "__main__":
    unittest.main(verbosity=2)
