import unittest
from unittest.mock import Mock, patch

from measure_epub_turns import latency_summary, open_from_shelf, settle, trip, turn_summary


class TurnTests(unittest.TestCase):
    def test_latency_thresholds_and_median_with_opening(self):
        for opened, press, middle, end, passed in [
                (12000, 400, 100, 400, True), (12001, 400, 100, 400, False),
                (12000, 401, 100, 400, False), (12000, 400, 101, 400, False),
                (12000, 400, 100, 401, False)]:
            rows = [dict(stable_ms=t) for t in (press, 60, middle, middle, middle, end)]
            for exclude in (True, False):
                s = turn_summary(rows, layout=dict(tap_to_log_ms=opened), exclude_first=exclude)
                self.assertEqual(s["first_max_ms"], press)
                self.assertEqual(s["subsequent_p99_ms"], end)
                self.assertEqual(s["overall_p50_ms"], middle)
                self.assertIs(s["latency_target_met"], passed)

    def test_p99_pools_raw_samples_and_excludes_every_opening(self):
        rows = [dict(stable_ms=t) for t in [375] + [80] * 49 + [200, 690]]
        second = [dict(stable_ms=t) for t in [395] + [70] * 49]
        s = latency_summary([(dict(tap_to_log_ms=12000), rows), (None, second)])
        self.assertEqual(s["first_max_ms"], 395)
        self.assertEqual(s["subsequent_samples"], 100)
        self.assertEqual(s["subsequent_p99_ms"], 200)
        self.assertEqual(s["subsequent_p50_ms"], 80)
        self.assertNotIn("latency_target_met", s)
        for invalid in ([], rows[:-1], [rows[0], dict(stable_ms=1, return_pixels=101)]):
            with self.assertRaises(ValueError):
                latency_summary([(None, invalid)])

    def test_first_touch_excluded_from_timing_only(self):
        rows = [dict(stable_ms=ms) for ms in (900, 300, 220, 230)]
        layout = dict(tap_to_log_ms=30000)
        summary = turn_summary(rows, layout=layout, exclude_first=True)
        self.assertEqual(summary["samples"], 3)
        self.assertEqual(summary["excluded_first_ms"], 900)
        self.assertEqual(summary["mean_stable_ms"], 250)
        self.assertEqual(summary["next_mean_stable_ms"], 300)
        self.assertEqual(summary["previous_mean_stable_ms"], 225)
        self.assertTrue(summary["both_within_target"])
        self.assertFalse(turn_summary(rows, layout=layout)["both_within_target"])
        rows[0]["stable_ms"] = None
        self.assertFalse(turn_summary(rows, exclude_first=True)["valid"])

    def test_one_step_still_checks_return_when_excluding_first(self):
        rows = [dict(stable_ms=500), dict(stable_ms=251, return_pixels=0)]
        summary = turn_summary(rows, exclude_first=True)
        self.assertIsNone(summary["next_mean_stable_ms"])
        self.assertEqual(summary["previous_mean_stable_ms"], 251)
        self.assertFalse(summary["mean_within_250_ms"])
        rows[-1]["return_pixels"] = 101
        self.assertFalse(turn_summary(rows, exclude_first=True)["valid"])

    def test_shelf_target_includes_the_full_tap_to_log_delay(self):
        for elapsed, last, expected in [(30000, 250, True), (30001, 250, False), (29500, 251, False)]:
            with self.subTest(elapsed=elapsed, last=last):
                layout = dict(tap_to_log_ms=elapsed, layout_ms=19000, tap_command_ms=2000)
                turns = [(page, dict(first_ms=120, stable_ms=ms, changed_pixels=20000))
                         for page, ms in zip([20000, 60000, 20000, 0], [300, 250, 200, last])]
                with patch("measure_epub_turns.settle", side_effect=turns):
                    self.run_trip([20000, 60000, 20000, 0], summary=True, layout=layout)
                summary = self.reports[-1]["summary"]
                self.assertEqual(summary["tap_to_log_ms"], elapsed)
                self.assertEqual(summary["shelf_within_30_s"], elapsed <= 30000)
                self.assertEqual(summary["both_within_target"], expected)

    def test_no_joint_result_when_the_return_page_changes(self):
        self.run_trip([20000, 60000, 20101, 0], return_limit=500, summary=True,
                      layout=dict(tap_to_log_ms=1000))
        summary = self.reports[-1]["summary"]
        self.assertFalse(summary["valid"])
        self.assertNotIn("both_within_target", summary)

    def test_verify_shelf_book_before_the_first_turn(self):
        device, tap = Mock(), [2, 3]
        with patch("measure_epub_turns.measure", return_value=dict(chapters=43)) as opening:
            self.assertEqual(open_from_shelf(device, tap, 43), dict(chapters=43))
            opening.assert_called_once_with(device, tap, 180, collect_gc=True, pointer=None, on_log=None)
            press, received = Mock(), Mock()
            open_from_shelf(device, tap, 43, pointer=press, on_log=received)
            opening.assert_called_with(device, tap, 180, collect_gc=True, pointer=press, on_log=received)
            with self.assertRaisesRegex(RuntimeError, "chapter count"):
                open_from_shelf(device, tap, 42)

    def test_reject_small_changes_and_discard_temporary_flash(self):
        samples = [(.1, 10000), (.15, 20000), (.2, 0), (.4, 30000), (.75, 30101),
                   (1., 30190), (2.9, 30091), (3.2, 30103)]
        _, metrics = settle(0, samples, lambda a, b: abs(a - b))
        self.assertEqual(metrics, dict(first_ms=400, stable_ms=750, changed_pixels=30103))

    def test_timeout_does_not_count_as_a_fast_turn(self):
        for samples in ([], [(1, 10000), (20, 10000)], [(1, 11000), (1.2, 20000)]):
            with self.assertRaises(RuntimeError):
                settle(0, samples, lambda a, b: abs(a - b))

    def test_watch_first_discards_a_late_reversal_even_after_a_stable_second(self):
        difference = lambda a, b: abs(a - b)
        samples = [(.37, 103110), (1.3, 103110), (4.098, 0), (4.188, 103110), (6.5, 103110)]
        _, row = settle(0, samples, difference, continuous=True, observe_ms=6500)
        self.assertEqual(row["stable_ms"], 4188)
        self.assertEqual(row["interval_ms"], 6500)
        with self.assertRaises(RuntimeError):
            settle(0, samples[:3] + [(6.6, 0)], difference, continuous=True, observe_ms=6500)

    def test_watch_first_does_not_delay_other_presses(self):
        with patch("measure_epub_turns.settle", wraps=settle) as measure:
            self.run_trip([20000, 60000, 20000, 0], continuous=True, observe_first_ms=2500)
        self.assertEqual([c.kwargs["observe_ms"] for c in measure.call_args_list], [2500, 0, 0, 0])
        self.assertEqual(self.reports[0]["observe_first_ms"], 2500)
        self.assertNotIn("observe_first_ms", self.reports[1])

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

    def test_damage_waits_do_not_replace_pixel_checks_or_elapsed_times(self):
        wait = Mock()
        self.run_trip([20000, 60000, 20000, 0], wait_for_paint=wait)
        self.assertEqual([c.args[0] for c in wait.call_args_list], [0, .08, .08] * 4)
        self.assertEqual([r["stable_ms"] for r in self.reports], [250] * 4)
        with self.assertRaisesRegex(RuntimeError, "Return page differs"):
            self.run_trip([20000, 60000, 30000, 0], wait_for_paint=wait)

    def test_reverse_order_and_input_to_first_frame(self):
        self.run_trip([20000, 60000, 20000, 0])
        self.assertEqual(self.directions, [True, True, False, False])
        self.assertEqual([r["first_ms"] for r in self.reports], [250] * 4)
        self.assertEqual([r.get("return_pixels") for r in self.reports], [None, None, 0, 0])

    def test_log_to_input_includes_validation_without_changing_turn_latency(self):
        self.run_trip([20000, 60000, 20000, 0], continuous=True, layout_received=-.725)
        self.assertEqual(self.reports[0]["layout_to_input_ms"], 725)
        self.assertEqual(self.reports[0]["stable_ms"], 250)
        self.assertTrue(all("layout_to_input_ms" not in row for row in self.reports[1:]))

    def test_continuous_waits_for_both_interval_and_stable_return(self):
        samples = [(.22, 20000), (.55, 20000), (1.1, 30000), (1.25, 30000), (1.4, 30000)]
        _, row = settle(0, samples, lambda a, b: abs(a - b), continuous=True)
        self.assertEqual(row, dict(first_ms=220, stable_ms=1100, interval_ms=1400, changed_pixels=30000))
        self.run_trip([20000, 60000, 20000, 0], continuous=True, summary=True, exclude_first=True)
        self.assertEqual(self.reports[1]["input_gap_ms"], 10000)
        self.assertEqual(self.reports[-1]["summary"]["samples"], 3)
        self.assertEqual(self.reports[-1]["summary"]["mean_stable_ms"], 250)

    def test_continuous_stops_before_tapping_another_activity(self):
        check = Mock(side_effect=[None, RuntimeError("Lost focus"), None])
        press = Mock()
        with patch("measure_epub_turns.time.sleep"), patch("measure_epub_turns.settle",
                return_value=(20000, dict(stable_ms=180))):
            with self.assertRaisesRegex(RuntimeError, "Lost focus"):
                trip(1, check, lambda: 0, lambda a, b: abs(a - b), press, Mock(), continuous=True)
        press.assert_called_once_with(True)

    def test_continuous_rejects_a_late_change_before_reporting_success(self):
        capture = Mock(side_effect=[0, 0, 20000, 1000])
        with patch("measure_epub_turns.time.sleep"), patch("measure_epub_turns.settle",
                side_effect=[(20000, dict(stable_ms=180)), (0, dict(stable_ms=190))]):
            with self.assertRaisesRegex(RuntimeError, "after the return trip"):
                trip(1, Mock(), capture, lambda a, b: abs(a - b), Mock(), Mock(),
                     summary=True, continuous=True)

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
                within_250_ms=1, mean_within_250_ms=False,
                max_stable_ms=800, within_500_ms=3 if last == 500 else 2,
                openings=1, first_max_ms=200, subsequent_samples=3,
                subsequent_p50_ms=last, subsequent_p99_ms=800, overall_p50_ms=(500 + last) / 2,
                mean_within_500_ms=last == 500)))

    def test_250_ms_target_includes_boundary_and_compares_unrounded_mean(self):
        for last, count, passed in [(249, 3, True), (250, 3, True), (251, 2, False)]:
            with self.subTest(last=last):
                rows = [dict(first_ms=100, stable_ms=ms) for ms in (200, 250, 300, last)]
                summary = turn_summary(rows)
                self.assertEqual(summary["mean_stable_ms"], (750 + last) / 4)
                self.assertEqual(summary["within_250_ms"], count)
                self.assertIs(summary["mean_within_250_ms"], passed)
                self.assertEqual(summary["within_500_ms"], 4)
                self.assertTrue(summary["mean_within_500_ms"])

    def test_timeout_after_fast_turn_does_not_report_partial_success(self):
        with patch("measure_epub_turns.settle", side_effect=[
                (20000, dict(first_ms=100, stable_ms=150, changed_pixels=20000)),
                RuntimeError("No stable page change")]), self.assertRaisesRegex(RuntimeError, "stable"):
            self.run_trip([20000, 60000], summary=True)
        self.assertEqual(len(self.reports), 1)
        self.assertNotIn("summary", self.reports[0])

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
