import unittest
from unittest.mock import Mock, patch

from measure_epub_turns import settle, trip


class TurnTests(unittest.TestCase):
    def test_reject_small_changes_and_discard_temporary_flash(self):
        samples = [(.1, 10000), (.15, 20000), (.2, 0), (.4, 30000), (.75, 30101),
                   (1., 30190), (2.9, 30091), (3.2, 30103)]
        _, metrics = settle(0, samples, lambda a, b: abs(a - b))
        self.assertEqual(metrics, dict(first_ms=400, stable_ms=750, changed_pixels=30103))

    def test_timeout_does_not_count_as_a_fast_turn(self):
        for samples in ([], [(1, 10000), (20, 10000)], [(1, 11000), (1.2, 20000)]):
            with self.assertRaises(RuntimeError):
                settle(0, samples, lambda a, b: abs(a - b))

    def test_small_change_records_a_separate_metric_only_when_requested(self):
        samples = [(.1, 1400), (.3, 3200), (3., 3200), (4.5, 3200)]
        difference = lambda a, b: abs(a - b)
        with self.assertRaises(RuntimeError):
            settle(0, samples, difference)
        _, metrics = settle(0, samples, difference, sparse=True)
        self.assertEqual(metrics, dict(first_ms=None, stable_ms=None, changed_pixels=3200,
                                       sparse_first_ms=300, sparse_stable_ms=300))
        _, metrics = settle(0, samples[:3] + [(3.1, 13000), (6., 13000)], difference, sparse=True)
        self.assertEqual(metrics["first_ms"], 3100)

    def run_trip(self, destinations, **kwargs):
        value = 0
        self.reports = []
        self.directions = []

        def tap(forward):
            nonlocal value
            value = destinations[len(self.directions)]
            self.directions.append(forward)

        clock = [i * 10 + t for i in range(4) for t in (0, .05, .25, 2.6, 2.7)]
        with patch("measure_epub_turns.time.monotonic", side_effect=clock), \
                patch("measure_epub_turns.time.sleep"):
            trip(2, Mock(), lambda: value, lambda a, b: abs(a - b), tap, self.reports.append,
                 **kwargs)

    def test_reverse_order_and_input_to_first_frame(self):
        self.run_trip([20000, 60000, 20000, 0])
        self.assertEqual(self.directions, [True, True, False, False])
        self.assertEqual([r["first_ms"] for r in self.reports], [250] * 4)
        self.assertEqual([r.get("return_pixels") for r in self.reports], [None, None, 0, 0])

    def test_summary_uses_every_stable_time_and_does_not_round_before_comparison(self):
        for last in (500, 501):
            turns = [(page, dict(first_ms=100, stable_ms=ms, changed_pixels=20000))
                     for page, ms in zip([20000, 60000, 20000, 0], [200, 500, 800, last])]
            with patch("measure_epub_turns.settle", side_effect=turns):
                self.run_trip([20000, 60000, 20000, 0], summary=True)
            self.assertEqual(len(self.reports), 5)
            self.assertEqual(self.reports[-1], dict(summary=dict(
                valid=True, samples=4, mean_stable_ms=(1500 + last) / 4,
                next_mean_stable_ms=350, previous_mean_stable_ms=(800 + last) / 2,
                max_stable_ms=800, within_500_ms=3 if last == 500 else 2,
                mean_within_500_ms=last == 500)))

    def test_one_sparse_change_invalidates_the_whole_summary(self):
        turns = [(page, dict(first_ms=250, stable_ms=250, changed_pixels=20000))
                 for page in (20000, 30050, 20100, 0)]
        turns[2] = (20100, dict(first_ms=None, stable_ms=None, changed_pixels=9950,
                               sparse_first_ms=250, sparse_stable_ms=350))
        with patch("measure_epub_turns.settle", side_effect=turns):
            self.run_trip([20000, 30050, 20100, 0], summary=True, sparse=True)
        self.assertEqual(self.reports[-1], dict(summary=dict(
            valid=False, samples=4, uncertain_samples=1)))

    def test_diagnostic_return_limit_cannot_validate_an_uncertain_page(self):
        self.run_trip([20000, 60000, 20101, 0], return_limit=500, summary=True)
        self.assertEqual(self.reports[-1], dict(summary=dict(
            valid=False, samples=4, uncertain_samples=1)))
        self.run_trip([20000, 60000, 20100, 0], return_limit=500, summary=True)
        self.assertTrue(self.reports[-1]["summary"]["valid"])

    def test_no_summary_when_last_return_or_final_focus_check_fails(self):
        with self.assertRaisesRegex(RuntimeError, "Return page differs"):
            self.run_trip([20000, 60000, 20000, 500], summary=True)
        self.assertEqual(len(self.reports), 4)
        self.assertNotIn("summary", self.reports[-1])
        reports = []
        check = Mock(side_effect=[None, None, RuntimeError("Viewer closed")])
        with patch("measure_epub_turns.time.sleep"), \
                patch("measure_epub_turns.time.monotonic", side_effect=[0, 1]), \
                patch("measure_epub_turns.settle", side_effect=[(20000, {}), (0, {})]), \
                self.assertRaisesRegex(RuntimeError, "Viewer closed"):
            trip(1, check, Mock(side_effect=[0, 0, 20000, 20000]),
                 lambda a, b: abs(a - b), Mock(), reports.append, summary=True)
        self.assertEqual(len(reports), 2)

    def test_wrong_return_stops_before_next_input(self):
        with self.assertRaisesRegex(RuntimeError, "Return page differs"):
            self.run_trip([20000, 60000, 30000, 0])
        self.assertEqual(self.directions, [True, True, False])
        self.assertEqual(self.reports[-1]["return_pixels"], 10000)

    def test_larger_diagnostic_limit_still_reports_actual_difference(self):
        with self.assertRaisesRegex(RuntimeError, "Return page differs"):
            self.run_trip([20000, 60000, 20415, 0])
        self.run_trip([20000, 60000, 20415, 0], return_limit=500)
        self.assertEqual([r["return_pixels"] for r in self.reports[-2:]], [415, 0])

    def test_late_page_change_stops_before_next_press(self):
        tap = Mock()
        with patch("measure_epub_turns.time.sleep"), \
                patch("measure_epub_turns.time.monotonic", side_effect=[0, .1, .2, 2.6, 2.7]), \
                self.assertRaisesRegex(RuntimeError, "between inputs"):
            trip(1, Mock(), Mock(side_effect=[0, 0, 20000, 20000, 24000]),
                 lambda a, b: abs(a - b), tap, Mock())
        tap.assert_called_once_with(True)

    def test_never_press_an_unstable_page(self):
        tap = Mock()
        with patch("measure_epub_turns.time.sleep"), self.assertRaisesRegex(RuntimeError, "Unstable"):
            trip(1, Mock(), Mock(side_effect=[0, 101]), lambda a, b: abs(a - b), tap, Mock())
        tap.assert_not_called()
