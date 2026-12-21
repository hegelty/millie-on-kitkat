import io
import json
import unittest
from unittest.mock import patch

if __package__:
    from . import measure_download as download
else:
    import measure_download as download


def transfer():
    # Deliberately wrong old summaries and unrelated traffic around the tap.
    return dict(
        fields=["touch_relative_ms", "rx_bytes_delta", "stored_bytes_delta",
                "directory_changed", "realm_changed"],
        storage_percent=99, button_percent=99, rx_MBps=99, sample_max_ms=99,
        samples=[
            [-100, 40000, 1000, True, True],
            [0, 10000, 1000, False, False],
            [100, 7000, 0, False, False],
            [200, 0, 0, False, False],
            [300, 8192, 0, False, False],
            [450, 5808, 100000, True, False],
            [550, 0, 0, False, True],
            [650, 986000, 600000, False, False],
            [700, 0, 200000, True, False],
            [750, 11, 0, False, True],
            [900, 10, 0, False, False],
        ] + [[t, 0, 0, False, False] for t in range(1000, 1701, 100)],
    )


class DownloadTests(unittest.TestCase):
    def test_bulk_keeps_small_packets_and_stalls_and_excludes_setup_and_tail_rx(self):
        report = download.summarize(transfer())
        self.assertEqual(report["bulk_bytes"], 8192)
        run, = report["runs"]
        self.assertEqual((run["sample_count"], run["sample_median_ms"], run["sample_max_ms"]),
                         (19, 100, 150))
        self.assertEqual(run["first_rx_ms"], 100)
        self.assertEqual(run["pre_bulk_rx_bytes"], 7000)
        self.assertEqual((run["bulk_start_left_ms"], run["bulk_start_right_ms"], run["bulk_end_ms"]),
                         (200, 300, 650))
        self.assertEqual((run["bulk_ms"], run["received_bytes"]), (450, 1000000))
        self.assertAlmostEqual(run["rx_MBps"], 1000 / 450)
        self.assertEqual(run["stored_bytes"], 900000)
        self.assertEqual((run["storage_begin_ms"], run["storage_end_ms"]), (450, 700))
        self.assertEqual((run["storage_tail_ms"], run["storage_tail_bytes"]), (50, 200000))
        self.assertEqual(run["observed_after_storage_ms"], 1000)
        self.assertEqual((run["directory_last_change_ms"], run["realm_last_change_ms"]), (700, 750))
        self.assertEqual(run["active"]["ms"], 500)
        self.assertEqual(run["active"]["MBps"], 1.8)
        self.assertEqual(run["end_to_end"]["ms"], 700)
        self.assertAlmostEqual(run["end_to_end"]["MBps"], 900 / 700)
        self.assertIsNone(run["tap_to_ready"])

    def test_no_self_reference_or_legacy_percentages(self):
        report = download.summarize([transfer(), transfer()])
        self.assertIsNone(report["reference"])
        self.assertEqual(len(report["runs"]), 2)
        for run in report["runs"]:
            for name in ("active", "end_to_end"):
                self.assertIsNone(run[name]["percent_of_reference"])
                self.assertIsNone(run[name]["at_least_90_percent"])
            for key in ("fields", "samples", "storage_percent", "button_percent"):
                self.assertNotIn(key, run)

    def test_independent_median_of_rates_and_exact_target(self):
        run = dict(transfer(), ready_ms=900)
        report = download.summarize(run, [(1000000, 1000), (8000000, 4000), (5000000, 1000)])
        ref = report["reference"]
        self.assertEqual((ref["min_MBps"], ref["median_MBps"], ref["max_MBps"]), (1, 2, 5))
        result, = report["runs"]
        self.assertEqual(result["active"]["percent_of_reference"], 90)
        self.assertTrue(result["active"]["at_least_90_percent"])
        self.assertAlmostEqual(result["end_to_end"]["percent_of_reference"], 450 / 7)
        self.assertFalse(result["end_to_end"]["at_least_90_percent"])
        self.assertEqual(result["tap_to_ready"]["percent_of_reference"], 50)
        self.assertEqual(result["tap_to_ready"]["ms"], 900)

    def test_no_rounding_up_or_clamping(self):
        stats = download.summarize(transfer(), [(2000001, 1000)])["runs"][0]
        self.assertFalse(stats["active"]["at_least_90_percent"])
        stats = download.summarize(transfer(), [(500000, 1000), (1500000, 1000)])["runs"][0]
        self.assertEqual(stats["active"]["percent_of_reference"], 180)

    def test_time_budget_keeps_measured_intervals_and_counts_tail_once(self):
        refs = [(1000000, 1000), (4000000, 1000)]
        normal = download.summarize(transfer(), refs)
        report = download.summarize(transfer(), refs, budget=True, expected_bytes=[900000])
        self.assertEqual(report["runs"][0].pop("budget_90_percent"), {
            "max_duration_ms": 400,
            "active_saving_ms": 100,
            "end_to_end_saving_ms": 300,
            "tap_to_ready_saving_ms": None,
            "bulk_saving_even_without_tail_ms": 50,
        })
        self.assertEqual(report, normal)

    def test_budget_rounds_down_only_after_exact_rate_comparison(self):
        for size, deadline, saving in ((2000000, 500, 0), (2000001, 499, 1), (1000000, 1000, 0)):
            with self.subTest(size=size):
                run, = download.summarize(transfer(), [(size, 1000)], budget=True)["runs"]
                budget = run["budget_90_percent"]
                self.assertEqual(budget["max_duration_ms"], deadline)
                self.assertEqual(budget["active_saving_ms"], saving)
                self.assertEqual(budget["bulk_saving_even_without_tail_ms"], 0)
                self.assertEqual(run["active"]["at_least_90_percent"], saving == 0)
        with self.assertRaises(download.MeasurementError):
            download.summarize(transfer(), budget=True)

    def test_expected_size_rejects_incomplete_or_mixed_transfers_even_if_quiet(self):
        small = transfer()
        small["samples"][7][2] -= 1
        runs = [transfer(), small]
        self.assertEqual(download.summarize(runs, expected_bytes=[900000, 899999]),
                         download.summarize(runs))
        for sizes in ([], [900000], [899999, 900000], [900000, 900000],
                      [900000, 899998], [900000, 899999.0], [True, 899999], "PRIVATE"):
            with self.subTest(sizes=sizes), self.assertRaises(download.MeasurementError):
                download.summarize(runs, expected_bytes=sizes)

    def test_threshold_is_configurable_and_reported(self):
        report = download.summarize(transfer(), bulk_bytes=7000)
        self.assertEqual(report["bulk_bytes"], 7000)
        run, = report["runs"]
        self.assertEqual(run["bulk_start_left_ms"], 0)
        self.assertEqual(run["active"], run["end_to_end"])

    def test_bad_reference_or_threshold(self):
        for value in (0, -1, True, "123", None, 1.5, float("nan"), float("inf")):
            for pair in ((value, 1000), (5000, value)):
                with self.subTest(pair=pair), self.assertRaises(download.MeasurementError):
                    download.summarize(transfer(), [pair])
            with self.assertRaises(download.MeasurementError):
                download.summarize(transfer(), bulk_bytes=value)

    def test_reject_bad_rows_and_order(self):
        for index, column, value in ((2, 0, 0), (3, 0, 99), (3, 0, 200.5), (2, 1, True),
                                     (4, 1, -1), (5, 2, -1), (5, 2, 1.5), (1, 3, 1),
                                     (0, 4, "false")):
            run = transfer()
            run["samples"][index][column] = value
            with self.subTest(index=index, column=column), self.assertRaises(download.MeasurementError):
                download.summarize(run)

    def test_incomplete_or_ambiguous_transfer(self):
        rows = transfer()["samples"]
        for inputs in ([], {}, dict(transfer(), samples=[]), dict(transfer(), fields=[]),
                       dict(transfer(), samples=rows[2:]), dict(transfer(), samples=rows[:4]),
                       dict(transfer(), samples=rows[:5]), dict(transfer(), samples=rows[:9]),
                       dict(transfer(), samples=rows + [[1800, 8192, 0, False, False]]),
                       dict(transfer(), samples=[rows[0]] + rows[4:]),
                       dict(transfer(), ready_ms=699), dict(transfer(), ready_ms=True),
                       dict(transfer(), ready_ms=1701)):
            with self.assertRaises(download.MeasurementError):
                download.summarize(inputs)
        with self.assertRaises(download.MeasurementError):
            download.summarize(transfer(), bulk_bytes=8193)  # storage predates detected bulk

    def test_stall_cannot_substitute_for_observed_success(self):
        run = transfer()
        run["samples"][-1][0] -= 1  # 999 ms of silence
        with self.assertRaisesRegex(download.MeasurementError, "1 s"):
            download.summarize(run)
        run["ready_ms"] = 750
        stats, = download.summarize(run)["runs"]
        self.assertEqual(stats["tap_to_ready"]["ms"], 750)
        self.assertIsNone(stats["tap_to_ready"]["percent_of_reference"])


class CommandTests(unittest.TestCase):
    counters = """-25 4000000 500000 0 0 0
0 4010000 500000 0 0 0
100 4010120 500000 0 0 0
200 4050120 510000 1 0 0
250 4080120 550000 0 0 0
300 4080120 560000 1 0 0
400 4080120 560000 0 1 1
500 4080120 560000 0 0 1
"""

    def invoke(self, data, *args, fails=False):
        out, err = io.StringIO(), io.StringIO()
        with patch("sys.stdin", io.StringIO(data)), patch("sys.stdout", out), patch("sys.stderr", err):
            if fails:
                with self.assertRaises(SystemExit) as exit_code:
                    download.main(args)
                self.assertEqual(exit_code.exception.code, 2)
                self.assertEqual(out.getvalue(), "")
                self.assertNotIn("PRIVATE", err.getvalue())
                return
            download.main(args)
        self.assertEqual(err.getvalue(), "")
        return json.loads(out.getvalue())

    def test_cumulative_stdin_differences_and_first_observed_success(self):
        report = self.invoke(self.counters, "--counters", "--reference", "200000", "1000",
                             "--reference", "800000", "2000")
        self.assertEqual(report["reference"]["median_MBps"], .3)
        run, = report["runs"]
        self.assertEqual((run["stored_bytes"], run["received_bytes"]), (60000, 70000))
        self.assertEqual(run["active"]["percent_of_reference"], 100)
        self.assertAlmostEqual(run["end_to_end"]["percent_of_reference"], 100 * 2 / 3)
        self.assertEqual(run["tap_to_ready"]["percent_of_reference"], 50)
        self.assertNotIn("4010120", json.dumps(report))

    def test_json_replay_from_file_or_stdin(self):
        data = json.dumps([transfer()])
        with patch("builtins.open", return_value=io.StringIO(data)):
            report = self.invoke("", "PRIVATE")
        self.assertEqual(report, self.invoke(data, "-"))
        self.assertNotIn("PRIVATE", json.dumps(report))
        self.assertEqual(report, download.summarize(transfer()))

    def test_budget_and_expected_size_cli(self):
        report = self.invoke(self.counters, "--counters", "--reference", "500000", "1000",
                             "--budget", "--expected-bytes", "60000", "--require-ready")
        self.assertEqual(report["runs"][0]["budget_90_percent"]["max_duration_ms"], 133)
        self.assertEqual(report["runs"][0]["budget_90_percent"]["tap_to_ready_saving_ms"], 267)
        self.invoke(self.counters, "--counters", "--budget", fails=True)
        self.invoke(self.counters, "--counters", "--expected-bytes", "60001", fails=True)
        self.invoke(self.counters, "--counters", "--expected-bytes", "PRIVATE", fails=True)
        self.invoke(json.dumps([transfer(), transfer()]), "--expected-bytes", "900000",
                    "--expected-bytes", "899999", fails=True)

    def test_quiet_after_full_write_does_not_prove_success_in_checked_batch(self):
        ready = dict(transfer(), ready_ms=900)
        quiet = transfer()
        data = json.dumps([ready, quiet])
        sizes = ("--expected-bytes", "900000", "--expected-bytes", "900000")
        self.assertIsNone(self.invoke(data, *sizes)["runs"][1]["tap_to_ready"])
        self.invoke(data, *sizes, "--require-ready", fails=True)
        self.invoke(json.dumps([ready, ready]), *sizes, "--require-ready")

    def test_counter_reset_missing_or_extra_column_and_invalid_bits(self):
        for line in ("600 1 560000 0 0 1", "600 4080120 559999 0 0 1",
                     "600 4080120 560000 0 0", "600 4080120 560000 0 2 1",
                     "600 4080120 560000 0 0 1 PRIVATE", "600 PRIVATE 560000 0 0 1"):
            self.invoke(self.counters + line, "--counters", fails=True)

    def test_no_partial_output_or_input_in_diagnostics(self):
        bad = transfer()
        bad["samples"][2].append("PRIVATE")
        for data in ('{"PRIVATE":', '{"PRIVATE":1,"PRIVATE":2}', json.dumps([transfer(), bad]),
                     json.dumps(dict(transfer(), PRIVATE=1)), json.dumps(dict(transfer(), checks="PRIVATE"))):
            self.invoke(data, fails=True)
        self.invoke("", "--reference", "PRIVATE", "1", fails=True)
        self.invoke("", "--PRIVATE", fails=True)
        with patch("builtins.open", side_effect=OSError("PRIVATE")):
            self.invoke("", "PRIVATE", fails=True)


if __name__ == "__main__":
    unittest.main()
