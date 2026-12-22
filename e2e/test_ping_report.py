import unittest

from report_ping import stats


class PingReportTest(unittest.TestCase):
    def test_spike_cannot_hide_in_median(self):
        report = stats([1.0] * 99 + [500.0])
        self.assertEqual(report["median_ms"], 1.0)
        self.assertEqual(report["max_ms"], 500.0)
        self.assertEqual(report["over_100ms"], 1)

    def test_missing_pong_is_not_reported_as_zero_latency(self):
        self.assertEqual(stats([]), {"samples": 0})

    def test_p95_uses_the_nearest_rank(self):
        self.assertEqual(stats(list(range(20)))["p95_ms"], 18)
