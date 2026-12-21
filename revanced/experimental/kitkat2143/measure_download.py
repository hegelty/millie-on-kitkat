"""Measure KitKat download throughput offline from anonymous counters.

Read a transfers.json array or a single object with fields and samples. Each
sample ends an interval. Times are milliseconds relative to ACTION_DOWN on
one monotonic clock. Keep a baseline at or before zero. An optional ready_ms
marks observed download availability on the same clock. Without that marker,
sample for at least 1 s past the last growth to filter short stalls, and
verify success separately.

For a direct AVD pipe use --counters and send one download per invocation.
Each line has six space-separated integers, in order

    touch_relative_ms uid_rx_total stored_total directory_changed realm_changed ready

Use cumulative byte counts, two metadata change bits and a success bit (keep
ready at zero if unobserved). Sample a single UID and interface and total
download file sizes on the device. Never send paths, URLs, headers, contents,
identifiers or logs. Start with a quiet shelf and keep other transfers idle.

Active throughput uses stored bytes from the left edge of the first bulk
interval through last size growth. End-to-end uses the same bytes from touch
through that growth. Both are storage proxies. tap_to_ready is separate.
UID RX includes overhead and other requests. The threshold estimates bulk
boundaries at the chosen sampling cadence, so keep cadence fixed across runs.

Supply --reference BYTES MS for each independent, uncached external transfer
measured on the same AVD and link near these runs. Use comparable sizes and
one stream. Count body bytes and elapsed ms from first to last body byte in
separate trials before and after the app run. The 90% checks use the median
of those rates and stay null without a reference. This measures performance
relative to that endpoint. MBps is decimal MB/s (1 MB = 10**6 bytes).

--budget adds the maximum whole milliseconds allowed at 90% of the reference
and the minimum savings needed for each interval. The bulk-only figure shows
how much faster reception would still have to be if the entire storage tail
vanished. Do not add the savings for overlapping intervals.

Use --expected-bytes to check the final stored delta against an independently
known size for each run, in input order. Add --require-ready
to reject a quiet or crashed run without observed download availability, even
when the last size was correct. Either check rejects the entire batch on error.
"""
import argparse
from contextlib import nullcontext
from fractions import Fraction
import json
import statistics
import sys


FIELDS = ["touch_relative_ms", "rx_bytes_delta", "stored_bytes_delta",
          "directory_changed", "realm_changed"]
BULK_BYTES = 8192
QUIET_MS = 1000
TARGET_PERCENT = 90
# Accept old numeric summaries for replay. Recompute everything from samples,
# including rates whose old percentages used the app's own UID as denominator.
LEGACY = {
    "sample_median_ms", "sample_max_ms", "first_rx_ms", "bulk_start_left_ms",
    "bulk_start_right_ms", "bulk_end_ms", "storage_begin_ms", "storage_end_ms",
    "realm_last_change_ms", "received_bytes", "stored_bytes", "rx_MBps",
    "storage_MBps", "storage_percent", "button_MBps", "button_percent", "checks",
}


class MeasurementError(ValueError):
    """Only fixed diagnostics may be shown to the operator."""


def counter_run(lines):
    """Convert one numeric sampler stream to the archived delta format."""
    samples = []
    previous = None
    ready_ms = None
    for line in lines:
        parts = line.split()
        if len(parts) != 6 or any(bit not in ("0", "1") for bit in parts[3:]):
            raise MeasurementError("Expected three integers and three bits per line")
        try:
            t, rx, size = map(int, parts[:3])
        except ValueError:
            raise MeasurementError("Invalid counter integer") from None
        if rx < 0 or size < 0:
            raise MeasurementError("Unavailable counter")
        if previous is None:
            previous = rx, size
        samples.append([t, rx - previous[0], size - previous[1], parts[3] == "1", parts[4] == "1"])
        previous = rx, size
        if parts[5] == "1" and ready_ms is None:
            ready_ms = t
    return dict(fields=FIELDS.copy(), samples=samples, ready_ms=ready_ms)


def _samples(run):
    if not isinstance(run, dict) or run.get("fields") != FIELDS:
        raise MeasurementError("Expected the transfers.json field order")
    if run.keys() - LEGACY - {"fields", "samples", "ready_ms"} or any(
            type(run[key]) not in (int, float) for key in run.keys() & LEGACY):
        raise MeasurementError("Unexpected transfer metadata")
    rows = run.get("samples")
    if not isinstance(rows, list) or not rows:
        raise MeasurementError("Missing counter samples")
    previous = None
    for row in rows:
        if (not isinstance(row, list) or len(row) != len(FIELDS)
                or any(type(x) is not int for x in row[:3])
                or any(type(x) is not bool for x in row[3:])):
            raise MeasurementError("Expected three integers and two booleans per sample")
        if previous is not None and row[0] <= previous:
            raise MeasurementError("Sample times must increase strictly")
        if row[1] < 0 or row[2] < 0:
            raise MeasurementError("Counter reset or storage shrinkage")
        previous = row[0]
    if rows[0][0] > 0:
        raise MeasurementError("Missing pre-touch baseline")
    return rows


def _throughput(size, ms, reference):
    rate = Fraction(size, ms * 1000)
    percent = 100 * rate / reference if reference is not None else None
    return dict(ms=ms, MBps=float(rate),
                percent_of_reference=float(percent) if percent is not None else None,
                at_least_90_percent=percent >= TARGET_PERCENT if percent is not None else None)


def _budget(run, reference):
    # Round the deadline down with exact arithmetic. Even a fraction of a
    # millisecond over budget requires a full tick on this sampler's clock.
    deadline = run["stored_bytes"] * 100 // (1000 * TARGET_PERCENT * reference)
    ready = run["tap_to_ready"]
    return dict(
        max_duration_ms=deadline,
        active_saving_ms=max(0, run["active"]["ms"] - deadline),
        end_to_end_saving_ms=max(0, run["end_to_end"]["ms"] - deadline),
        tap_to_ready_saving_ms=max(0, ready["ms"] - deadline) if ready is not None else None,
        bulk_saving_even_without_tail_ms=max(0, run["bulk_ms"] - deadline),
    )


def _measure(run, bulk_bytes, reference):
    rows = _samples(run)
    bulk = [i for i, (t, rx, *_) in enumerate(rows) if t > 0 and rx >= bulk_bytes]
    growth = [t for t, _, size, *_ in rows if t > 0 and size]
    if not bulk or not growth:
        raise MeasurementError("Expected both bulk RX and storage growth")

    # A delta belongs to (previous, current]. Keep small packets and stalls
    # inside the window. Discard setup traffic and late background requests.
    first, last = bulk[0], bulk[-1]
    left, right, end = rows[first - 1][0], rows[first][0], rows[last][0]
    finish = growth[-1]
    if left < 0 or growth[0] <= left or finish < end:
        raise MeasurementError("Ambiguous bulk and storage boundaries")
    # Both archived downloads pause for individual samples partway through.
    # Silence is only a truncation check. Never synthesize a ready event.
    ready = run.get("ready_ms")
    observed_after = rows[-1][0] - finish
    if ready is None and observed_after < QUIET_MS:
        raise MeasurementError("Need 1 s after last growth or observed download availability")
    if ready is not None and (type(ready) is not int or not finish <= ready <= rows[-1][0]):
        raise MeasurementError("Invalid download availability time")

    intervals = [b[0] - a[0] for a, b in zip(rows, rows[1:])]
    received = sum(row[1] for row in rows[first:last + 1])
    stored = sum(size for t, _, size, *_ in rows if t > 0)
    return dict(
        sample_count=len(rows), sample_median_ms=statistics.median(intervals),
        sample_max_ms=max(intervals),
        first_rx_ms=next(t for t, rx, *_ in rows if t > 0 and rx),
        pre_bulk_rx_bytes=sum(rx for t, rx, *_ in rows if 0 < t <= left),
        bulk_start_left_ms=left, bulk_start_right_ms=right, bulk_end_ms=end,
        bulk_ms=end - left,
        received_bytes=received, rx_MBps=received / ((end - left) * 1000),
        storage_begin_ms=growth[0], storage_end_ms=finish, stored_bytes=stored,
        storage_tail_ms=finish - end,
        storage_tail_bytes=sum(row[2] for row in rows[last + 1:]),
        observed_after_storage_ms=observed_after,
        directory_last_change_ms=max((t for t, _, _, flag, _ in rows if t > 0 and flag), default=None),
        realm_last_change_ms=max((t for t, _, _, _, flag in rows if t > 0 and flag), default=None),
        active=_throughput(stored, finish - left, reference),
        end_to_end=_throughput(stored, finish, reference),
        tap_to_ready=_throughput(stored, ready, reference) if ready is not None else None,
    )


def summarize(transfers, references=(), *, bulk_bytes=BULK_BYTES, budget=False,
              expected_bytes=None, require_ready=False):
    """Compare one batch to independent (body bytes, elapsed ms) observations."""
    if type(bulk_bytes) is not int or bulk_bytes <= 0:
        raise MeasurementError("Expected a positive bulk byte threshold")
    if isinstance(transfers, dict):
        transfers = [transfers]
    if not isinstance(transfers, list) or not transfers:
        raise MeasurementError("Expected at least one transfer")

    rates = []
    measurements = []
    for pair in references:
        if (not isinstance(pair, (tuple, list)) or len(pair) != 2
                or any(type(n) is not int or n <= 0 for n in pair)):
            raise MeasurementError("Reference bytes and milliseconds must be positive integers")
        size, ms = pair
        rates.append(Fraction(size, ms * 1000))
        measurements.append(dict(bytes=size, ms=ms))
    median = statistics.median(rates) if rates else None
    reference = None
    if median is not None:
        reference = dict(measurements=measurements, median_MBps=float(median),
                         min_MBps=float(min(rates)), max_MBps=float(max(rates)))
    if budget and median is None:
        raise MeasurementError("A time budget requires an independent reference")
    runs = [_measure(run, bulk_bytes, median) for run in transfers]
    if require_ready and any(run["tap_to_ready"] is None for run in runs):
        raise MeasurementError("Missing observed download availability")
    if expected_bytes is not None:
        if (not isinstance(expected_bytes, (list, tuple)) or len(expected_bytes) != len(runs)
                or any(type(n) is not int or n <= 0 for n in expected_bytes)):
            raise MeasurementError("Expected one positive stored byte count per transfer")
        if any(run["stored_bytes"] != n for run, n in zip(runs, expected_bytes)):
            raise MeasurementError("Stored bytes differ from the expected transfer size")
    if budget:
        for run in runs:
            run["budget_90_percent"] = _budget(run, median)
    return dict(bulk_bytes=bulk_bytes, reference=reference, runs=runs)


def _unique_keys(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise MeasurementError("Duplicate JSON field")
    return obj


class _Parser(argparse.ArgumentParser):
    def error(self, message):
        # argparse's default diagnostics can echo arbitrary arguments or paths.
        self.exit(2, "Invalid arguments. See --help for accepted inputs.\n")


def main(argv=None):
    parser = _Parser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter,
                     allow_abbrev=False)
    parser.add_argument("input", nargs="?", default="-", help="Local transfers.json or - for stdin")
    parser.add_argument("--counters", action="store_true", help="Read one numeric counter stream")
    parser.add_argument("--reference", type=int, nargs=2, action="append", default=[],
                        metavar=("BYTES", "MS"), help="Independent measured transfer, repeatable")
    parser.add_argument("--bulk-bytes", type=int, default=BULK_BYTES,
                        help=f"Minimum RX delta for a bulk boundary (default {BULK_BYTES})")
    parser.add_argument("--budget", action="store_true",
                        help="Report time needed to reach 90%% (requires --reference)")
    parser.add_argument("--expected-bytes", type=int, action="append", metavar="BYTES",
                        help="Require this stored byte count, once per transfer in order")
    parser.add_argument("--require-ready", action="store_true",
                        help="Require observed download availability for every transfer")
    args = parser.parse_args(argv)
    try:
        source = nullcontext(sys.stdin) if args.input == "-" else open(args.input, encoding="utf-8")
        with source as stream:
            if args.counters:
                transfers = counter_run(stream)
            else:
                transfers = json.load(stream, object_pairs_hook=_unique_keys)
        report = summarize(transfers, args.reference, bulk_bytes=args.bulk_bytes,
                           budget=args.budget, expected_bytes=args.expected_bytes,
                           require_ready=args.require_ready)
        print(json.dumps(report, indent=2, allow_nan=False))
    except MeasurementError as error:
        parser.exit(2, f"{error}\n")
    except (OSError, ValueError, OverflowError, RecursionError):
        parser.exit(2, "Cannot read or decode transfer measurements.\n")


if __name__ == "__main__":
    main()
