"""P5 reference acceptance fixture; no real authentication, data, files or transport.

The principal and scope are supplied by a trusted synthetic test boundary.
This is not a production authorization or export implementation.
"""
import json
import unittest
from dataclasses import dataclass
from test_privacy_event_contract import safe_event


@dataclass(frozen=True)
class Principal:
    scope: str
    permissions: frozenset


def operational_summary(principal, requested_scope, operation, load):
    """Check permissions before accessing records; return only aggregate counts."""
    if type(principal) is not Principal:
        return None
    if (type(principal.scope) is not str or not principal.scope or
            type(requested_scope) is not str or requested_scope != principal.scope or
            type(principal.permissions) is not frozenset or
            any(type(p) is not str for p in principal.permissions) or
            type(operation) is not str or operation not in {"read", "export"}):
        return None
    required = {"read"} if operation == "read" else {"read", "export"}
    if not required.issubset(principal.permissions):
        return None
    try:
        records = load(requested_scope)
        if type(records) is not list:
            return None
        counts = {}
        for record in records:
            if (type(record) is not dict or type(record.get("scope")) is not str or
                    record["scope"] != requested_scope):
                return None
            event = safe_event(record)["event"]
            counts[event] = counts.get(event, 0) + 1
        result = {"total": sum(counts.values()), "events": counts}
        return json.dumps(result, sort_keys=True) if operation == "export" else result
    except Exception:
        # Fixed denial; never echo a source error or partial result.
        return None


class AccessExportFixtureTest(unittest.TestCase):
    def setUp(self):
        self.reader = Principal("fixture-a", frozenset({"read"}))
        self.exporter = Principal("fixture-a", frozenset({"read", "export"}))
        self.records = [
            {"scope": "fixture-a", "event": "accepted", "reason": "none",
             "body": "FIXTURE_BODY", "recipient": "FIXTURE_RECIPIENT"},
            {"scope": "fixture-a", "event": "unknown", "reason": "uncertain",
             "token": "FIXTURE_SECRET", "id": "FIXTURE_ID"},
        ]
        self.calls = []

    def load(self, scope):
        self.calls.append(scope)
        return self.records

    def request(self, principal, scope="fixture-a", operation="read"):
        return operational_summary(principal, scope, operation, self.load)

    def test_authorized_read(self):
        self.assertEqual(self.request(self.reader),
                         {"total": 2, "events": {"accepted": 1, "unknown": 1}})
        self.assertEqual(self.calls, ["fixture-a"])

    def test_read_permission_does_not_grant_export(self):
        self.assertIsNone(self.request(self.reader, operation="export"))
        self.assertEqual(self.calls, [])

    def test_export_without_read_is_denied(self):
        actor = Principal("fixture-a", frozenset({"export"}))
        self.assertIsNone(self.request(actor, operation="export"))
        self.assertEqual(self.calls, [])

    def test_authorized_export_is_aggregate_only(self):
        encoded = self.request(self.exporter, operation="export")
        self.assertEqual(json.loads(encoded),
                         {"total": 2, "events": {"accepted": 1, "unknown": 1}})
        self.assertNotIn("FIXTURE_", encoded)
        self.assertNotIn("fixture-a", encoded)

    def test_missing_principal_denied_before_load(self):
        self.assertIsNone(self.request(None))
        self.assertEqual(self.calls, [])

    def test_cross_scope_request_denied_before_load(self):
        self.assertIsNone(self.request(self.exporter, scope="fixture-b", operation="export"))
        self.assertEqual(self.calls, [])

    def test_unexpected_cross_scope_row_rejects_entire_result(self):
        self.records.append({"scope": "fixture-b", "event": "accepted", "reason": "none"})
        self.assertIsNone(self.request(self.exporter, operation="export"))

    def test_missing_scope_metadata_rejects_entire_result(self):
        self.records.append({"event": "accepted", "reason": "none"})
        self.assertIsNone(self.request(self.reader))

    def test_invalid_operation_denied_before_load(self):
        self.assertIsNone(self.request(self.exporter, operation="delete"))
        self.assertEqual(self.calls, [])

    def test_untrusted_event_values_not_exported(self):
        self.records.append({"scope": "fixture-a", "event": "FIXTURE_SECRET",
                             "reason": "FIXTURE_BODY"})
        encoded = self.request(self.exporter, operation="export")
        self.assertEqual(json.loads(encoded)["events"]["invalid_input"], 1)
        self.assertNotIn("FIXTURE_", encoded)

    def test_source_error_returns_fixed_denial(self):
        def broken(_):
            raise RuntimeError("FIXTURE_SECRET")
        self.assertIsNone(operational_summary(self.exporter, "fixture-a", "export", broken))

    def test_malformed_principal_denied_before_load(self):
        for actor in ({"scope": "fixture-a", "permissions": ["read"]},
                      Principal("fixture-a", "read"),
                      Principal("", frozenset({"read"}))):
            self.assertIsNone(self.request(actor))
        self.assertEqual(self.calls, [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
