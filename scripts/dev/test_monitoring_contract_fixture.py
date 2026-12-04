"""Synthetic monitoring contract; no runtime, network, or transport access."""
import unittest


FLAGS = ("live", "storage_ready", "transport_approved", "transport_available",
         "budget_ready", "emergency_stop")


def public_liveness(sample):
    return {"live": type(sample) is dict and sample.get("live") is True}


def private_status(sample, authorized):
    """Trusted synthetic authorization flag; not an authentication implementation."""
    if authorized is not True:
        return None
    if (type(sample) is not dict or
            any(type(sample.get(key)) is not bool for key in FLAGS) or
            type(sample.get("queue_depth")) is not int or sample["queue_depth"] < 0):
        return {"ready": False, "status": "invalid_or_missing"}
    ready = (all(sample[key] for key in FLAGS if key != "emergency_stop")
             and not sample["emergency_stop"])
    return {**{key: sample[key] for key in FLAGS},
            "queue_depth": sample["queue_depth"], "ready": ready,
            "status": "ready" if ready else "blocked"}


class MonitoringContractFixtureTest(unittest.TestCase):
    def setUp(self):
        self.sample = dict(live=True, storage_ready=True, transport_approved=True,
                           transport_available=True, budget_ready=True,
                           emergency_stop=False, queue_depth=3)

    def status(self, **changes):
        return private_status(dict(self.sample, **changes), True)

    def test_healthy_synthetic_snapshot(self):
        self.assertTrue(self.status()["ready"])
        self.assertEqual(self.status()["queue_depth"], 3)

    def test_each_failed_dependency_blocks_readiness(self):
        for flag in FLAGS:
            if flag != "emergency_stop":
                with self.subTest(flag=flag):
                    self.assertFalse(self.status(**{flag: False})["ready"])

    def test_emergency_stop_blocks_readiness(self):
        self.assertFalse(self.status(emergency_stop=True)["ready"])

    def test_live_without_transport_approval(self):
        self.assertEqual(public_liveness(self.sample), {"live": True})
        self.assertFalse(self.status(transport_approved=False)["ready"])

    def test_public_liveness_is_minimal(self):
        self.assertEqual(public_liveness(dict(self.sample, token="FIXTURE_SECRET")),
                         {"live": True})
        self.assertEqual(public_liveness({"live": 1}), {"live": False})

    def test_private_status_requires_authorization(self):
        for actor in (False, None, 1, "true"):
            self.assertIsNone(private_status(self.sample, actor))

    def test_invalid_or_missing_data_fails_closed(self):
        for key in (*FLAGS, "queue_depth"):
            candidate = dict(self.sample)
            del candidate[key]
            self.assertEqual(private_status(candidate, True),
                             {"ready": False, "status": "invalid_or_missing"})
        self.assertFalse(private_status(None, True)["ready"])

    def test_invalid_types_and_negative_depth(self):
        for depth in (-1, True, 1.5, "3"):
            self.assertFalse(self.status(queue_depth=depth)["ready"])
        self.assertFalse(self.status(transport_approved=1)["ready"])

    def test_private_status_discards_raw_fields(self):
        result = self.status(body="FIXTURE_BODY", token="FIXTURE_SECRET",
                             recipient="FIXTURE_RECIPIENT", error="FIXTURE_ERROR")
        self.assertEqual(set(result), set(FLAGS) | {"queue_depth", "ready", "status"})
        self.assertNotIn("FIXTURE_", repr(result))

    def test_queue_depth_alone_does_not_authorize_transport(self):
        self.assertFalse(self.status(queue_depth=0, transport_approved=False)["ready"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
