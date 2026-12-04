"""Transport-neutral P1/P2 acceptance fixture; not a runtime logging integration.

Synthetic data only. Standard library; no network, application storage or provider SDK.
"""
import json
import unittest


EVENTS = frozenset({"accepted", "rejected", "unknown", "storage_failure", "invalid_input"})
REASONS = {
    "accepted": frozenset({"none"}),
    "rejected": frozenset({"policy", "quota"}),
    "unknown": frozenset({"uncertain"}),
    "storage_failure": frozenset({"unavailable"}),
    "invalid_input": frozenset({"malformed"}),
}


def safe_event(candidate):
    """Build a new allowlisted record; never serialize the input or its exceptions."""
    fallback = {"event": "invalid_input", "reason": "malformed"}
    if type(candidate) is not dict:
        return fallback
    event = candidate.get("event")
    reason = candidate.get("reason")
    if type(event) is not str or event not in EVENTS:
        return fallback
    if type(reason) is not str or reason not in REASONS[event]:
        return fallback
    return {"event": event, "reason": reason}


def encode_event(candidate):
    return json.dumps(safe_event(candidate), sort_keys=True, separators=(",", ":"))


class PrivacyEventContractTest(unittest.TestCase):
    def assert_record(self, candidate, event, reason):
        self.assertEqual(json.loads(encode_event(candidate)),
                         {"event": event, "reason": reason})

    def test_normal_event(self):
        self.assert_record({"event": "accepted", "reason": "none"}, "accepted", "none")

    def test_policy_rejection(self):
        self.assert_record({"event": "rejected", "reason": "policy"}, "rejected", "policy")

    def test_quota_rejection(self):
        self.assert_record({"event": "rejected", "reason": "quota"}, "rejected", "quota")

    def test_ambiguous_result(self):
        self.assert_record({"event": "unknown", "reason": "uncertain"}, "unknown", "uncertain")

    def test_raw_fields_never_serialized(self):
        candidate = {"event": "accepted", "reason": "none",
                     "recipient": "FIXTURE_RECIPIENT",
                     "message": "FIXTURE_BODY",
                     "token": "FIXTURE_SECRET",
                     "provider": {"raw": "FIXTURE_PROVIDER"}}
        self.assert_record(candidate, "accepted", "none")
        self.assertNotIn("FIXTURE_", encode_event(candidate))

    def test_raw_exception_never_serialized(self):
        candidate = {"event": "storage_failure", "reason": "unavailable",
                     "exception": ValueError("FIXTURE_EXCEPTION")}
        self.assert_record(candidate, "storage_failure", "unavailable")
        self.assertNotIn("FIXTURE_", encode_event(candidate))

    def test_invalid_event_not_echoed(self):
        self.assert_record({"event": "FIXTURE_SECRET", "reason": "none"},
                           "invalid_input", "malformed")

    def test_invalid_reason_not_echoed(self):
        self.assert_record({"event": "rejected", "reason": "FIXTURE_BODY"},
                           "invalid_input", "malformed")

    def test_inconsistent_event_reason_rejected(self):
        self.assert_record({"event": "accepted", "reason": "quota"},
                           "invalid_input", "malformed")

    def test_malformed_input_and_types(self):
        for candidate in (None, [], "FIXTURE_BODY", {},
                          {"event": [], "reason": "none"},
                          {"event": "accepted", "reason": {}},
                          {"event": True, "reason": 0}):
            with self.subTest(candidate_type=type(candidate).__name__):
                self.assert_record(candidate, "invalid_input", "malformed")

    def test_unknown_values_not_coerced(self):
        class UnsafeValue:
            def __str__(self):
                raise AssertionError("Unexpected coercion")
            def __repr__(self):
                raise AssertionError("Unexpected repr")
        self.assert_record({"event": UnsafeValue(), "reason": "none"},
                           "invalid_input", "malformed")
        self.assert_record({"event": "accepted", "reason": "none",
                            "raw": UnsafeValue()}, "accepted", "none")

    def test_control_characters_not_echoed(self):
        encoded = encode_event({"event": "accepted", "reason": "none",
                                "raw": "FIXTURE\n\r\t"})
        self.assertEqual(encoded, '{"event":"accepted","reason":"none"}')


if __name__ == "__main__":
    unittest.main(verbosity=2)
