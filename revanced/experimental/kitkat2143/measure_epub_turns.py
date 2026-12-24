"""Time consecutive turns and the return trip on a dedicated X11 KitKat AVD."""
import argparse
import json
import os
import statistics
import subprocess
import time

from measure_epub_layout import Device, measure, process_id, require_focus


def settle(before, samples, difference, *, sparse=False, continuous=False, observe_ms=0):
    """Keep first change separate from the last frame that needed settling."""
    first = changed = None
    was_small = False
    candidate = before
    for elapsed, frame in samples:
        pixels = difference(before, frame)
        small = sparse and 1400 < pixels <= 10000
        if pixels <= 10000 and not small:
            # A transient repaint that returned to the old page is not a turn.
            first = changed = None
            continue
        if first is None or small != was_small:
            first = elapsed
            changed = None
            was_small = small
        if changed is None or difference(candidate, frame) > 100:
            changed, candidate = elapsed, frame
        # The first paint can still revert after several seconds if the
        # reader is busy. Keep sampling rather than sleeping after a pass.
        if elapsed * 1000 < observe_ms:
            continue
        if elapsed - changed >= 2.35 and small and elapsed >= 4.5:
            return frame, dict(first_ms=None, stable_ms=None, changed_pixels=pixels,
                               sparse_first_ms=round(first * 1000),
                               sparse_stable_ms=round(changed * 1000))
        ready = (elapsed >= 1.25 and elapsed - changed >= .28 if continuous
                 else elapsed - changed >= 2.35)
        if ready and not small:
            metrics = dict(first_ms=round(first * 1000), stable_ms=round(changed * 1000),
                           changed_pixels=pixels)
            if continuous:
                metrics["interval_ms"] = round(elapsed * 1000)
            return frame, metrics
    raise RuntimeError("No stable page change. Check position before continuing.")


def latency_summary(trips):
    """Pool complete trips, keeping one opening press per book out of the tail."""
    first, subsequent, elapsed = [], [], []
    for layout, rows in trips:
        if len(rows) < 2 or len(rows) % 2:
            raise ValueError("Expected an outward and a return trip")
        if any(row["stable_ms"] is None or row.get("return_pixels", 0) > 100 for row in rows):
            raise ValueError("Unverified page change")
        if layout is not None:
            elapsed.append(layout["tap_to_log_ms"])
        first.append(rows[0]["stable_ms"])
        subsequent.extend(row["stable_ms"] for row in rows[1:])
    if not first:
        raise ValueError("Expected at least one trip")
    # Nearest rank. Below 100 samples this reports the actual maximum.
    subsequent.sort()
    p99 = subsequent[(99 * len(subsequent) - 1) // 100]
    p50 = statistics.median(subsequent)
    overall = statistics.median(first + subsequent)
    result = dict(openings=len(first), first_max_ms=max(first),
                  subsequent_samples=len(subsequent), subsequent_p99_ms=p99,
                  subsequent_p50_ms=p50, overall_p50_ms=overall)
    if len(elapsed) == len(first):
        result.update(layout_max_ms=max(elapsed),
                      latency_target_met=max(elapsed) <= 12000 and max(first) <= 400 and
                      p99 <= 400 and p50 <= 100 and overall <= 100)
    return result


def turn_summary(rows, *, layout=None, exclude_first=False):
    """Summarize a completed trip using the same stability threshold in both directions."""
    # A larger diagnostic return limit lets us finish inspecting the trip,
    # but does not relax the 100-pixel match used to validate the benchmark.
    uncertain = sum(row["stable_ms"] is None or row.get("return_pixels", 0) > 100
                    for row in rows)
    if uncertain:
        return dict(valid=False, samples=len(rows), uncertain_samples=uncertain)
    times = [row["stable_ms"] for row in rows]
    steps = len(rows) // 2
    # The opening touch must still produce the right page on the way back.
    # Drop its latency only, keeping the direction boundary of the full trip.
    if exclude_first:
        first, times = times[0], times[1:]
        steps -= 1
    mean = sum(times) / len(times)
    summary = dict(valid=True, samples=len(times), mean_stable_ms=mean,
                   next_mean_stable_ms=sum(times[:steps]) / steps if steps else None,
                   previous_mean_stable_ms=sum(times[steps:]) / (len(times) - steps),
                   max_stable_ms=max(times),
                   within_250_ms=sum(ms <= 250 for ms in times),
                   mean_within_250_ms=mean <= 250,
                   within_500_ms=sum(ms <= 500 for ms in times),
                   mean_within_500_ms=mean <= 500)
    if exclude_first:
        summary["excluded_first_ms"] = first
    summary.update(latency_summary([(layout, rows)]))
    if layout is not None:
        elapsed = layout["tap_to_log_ms"]
        summary.update(tap_to_log_ms=elapsed, shelf_within_30_s=elapsed <= 30000,
                       both_within_target=elapsed <= 30000 and mean <= 250)
    return summary


def trip(steps, check, capture, difference, tap, report, *, sparse=False, return_limit=100,
         summary=False, layout=None, exclude_first=False, continuous=False, wait_for_paint=None,
         observe_first_ms=0, layout_received=None):
    # Hold only the comparison regions in memory. Never print the images,
    # coordinates, book metadata or accessibility tree.
    pages = []
    rows = []
    after = None
    previous_start = None
    for index in range(steps * 2):
        check()
        before = capture()
        if after is not None and difference(before, after) > 100:
            raise RuntimeError("Page changed between inputs")
        if not continuous or not index:
            time.sleep(.1)
            if difference(before, capture()) > 100:
                raise RuntimeError("Unstable page before input")
        forward = index < steps
        if forward:
            pages.append(before)
        if wait_for_paint:
            wait_for_paint(0)
        start = time.monotonic()
        tap(forward)

        def samples():
            while time.monotonic() - start < 45:
                if wait_for_paint:
                    wait_for_paint(.08)
                image = capture()
                yield time.monotonic() - start, image
                if not wait_for_paint:
                    time.sleep(.01 if continuous else .03)

        after, metrics = settle(before, samples(), difference, sparse=sparse, continuous=continuous,
                                observe_ms=observe_first_ms if index == 0 else 0)
        if index == 0 and layout_received is not None:
            # Include focus, process and image checks, even with zero explicit wait.
            metrics["layout_to_input_ms"] = round((start - layout_received) * 1000)
        if index == 0 and observe_first_ms:
            metrics["observe_first_ms"] = observe_first_ms
        if continuous:
            # Include process/focus validation and frame capture between taps.
            if previous_start is not None:
                metrics["input_gap_ms"] = round((start - previous_start) * 1000)
            previous_start = start
        if not forward:
            metrics["return_pixels"] = difference(pages.pop(), after)
        if summary:
            rows.append(metrics)
        report(dict(direction="next" if forward else "previous", **metrics))
        if metrics.get("return_pixels", 0) > return_limit:
            raise RuntimeError("Return page differs. Check position before continuing.")
    if continuous:
        time.sleep(2.35)
        if difference(after, capture()) > 100:
            raise RuntimeError("Page changed after the return trip")
    check()
    if summary:
        report(dict(summary=turn_summary(rows, layout=layout, exclude_first=exclude_first)))


def open_from_shelf(device, tap, chapters, *, pointer=None, on_log=None):
    layout = measure(device, tap, 180, collect_gc=True, pointer=pointer, on_log=on_log)
    if chapters is not None and layout["chapters"] != chapters:
        raise RuntimeError("Unexpected chapter count. Check the book before turning pages.")
    return layout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--xdotool", default="xdotool")
    parser.add_argument("--xdamage", action="store_true",
                        help="Use XDamage notifications and a region-only capture on a local "
                             "24-bit X11 display. Verify the initial pixels against ImageGrab.")
    parser.add_argument("--box", nargs=4, type=int, required=True, metavar=("L", "T", "R", "B"))
    parser.add_argument("--next", nargs=2, type=int, required=True, metavar=("X", "Y"))
    parser.add_argument("--previous", nargs=2, type=int, required=True, metavar=("X", "Y"))
    parser.add_argument("--steps", type=int, choices=range(1, 13), default=6)
    shelf = parser.add_mutually_exclusive_group()
    shelf.add_argument("--shelf-tap", nargs=2, type=int, metavar=("X", "Y"),
                       help="Open the EPUB using ADB screen coordinates. Other targets use X11.")
    shelf.add_argument("--shelf-pointer", nargs=2, type=int, metavar=("X", "Y"),
                       help="Open the EPUB with the same 45 ms X11 press used to turn pages.")
    parser.add_argument("--continuous", action="store_true",
                        help="Allow another press after 1.25 s and at least 280 ms of stability. "
                             "Check the final page again after 2.35 s.")
    parser.add_argument("--shelf-wait-ms", type=int,
                        help="Extra delay after opening from the shelf, before validation. "
                             "Defaults to 4000 with --continuous and 0 otherwise.")
    parser.add_argument("--observe-first-ms", type=int, default=0,
                        help="Minimum time to monitor the first turn for a late reversal. "
                             "Does not delay the first press or change later intervals.")
    parser.add_argument("--expected-chapters", type=int,
                        help="Stop before turning pages if the shelf tap opens a different chapter count.")
    parser.add_argument("--summary", action="store_true",
                        help="Append first press, P50, subsequent P99, averages and threshold counts "
                             "as a JSONL summary after a complete trip. "
                             "Sparse changes or returns differing by over 100 pixels invalidate it.")
    parser.add_argument("--exclude-first", action="store_true",
                        help="Report the first touch separately and average all subsequent turns. "
                             "The entire round trip must still be valid. Implies --summary.")
    parser.add_argument("--sparse", action="store_true",
                        help="Report changes of 1401–10000 pixels separately after 4.5 seconds")
    parser.add_argument("--return-limit", type=int, default=100,
                        help="Stop above this return difference (0–500 pixels, default 100)")
    parser.add_argument("--start-dark", type=int, required=True,
                        help="Expected pixel count below gray level 170 at the starting position")
    args = parser.parse_args()
    left, top, right, bottom = args.box
    cover = args.shelf_tap or args.shelf_pointer
    if args.shelf_wait_ms is not None and (cover is None or args.shelf_wait_ms < 0):
        parser.error("--shelf-wait-ms requires a shelf target and a nonnegative delay")
    if not 0 <= args.observe_first_ms <= 40000:
        parser.error("--observe-first-ms must be between 0 and 40000")
    if args.expected_chapters is not None and (cover is None or args.expected_chapters < 1):
        parser.error("--expected-chapters requires a shelf target and a positive chapter count")
    if not 0 <= args.return_limit <= 500:
        parser.error("Return difference limit must be between 0 and 500 pixels")
    if not args.serial.startswith("emulator-") or not os.getenv("DISPLAY"):
        parser.error("Specify the emulator on a dedicated X display")
    if any(not (left <= x < right and top <= y < bottom) for x, y in (args.next, args.previous)):
        parser.error("Both tap targets must be inside the comparison region")

    from PIL import ImageGrab, ImageChops
    device = Device(args.adb, args.serial)
    pid = process_id(device)
    if not pid:
        raise RuntimeError("App is not running")
    def press(x, y):
        subprocess.run([args.xdotool, "mousemove", str(x), str(y), "mousedown", "1",
                        "sleep", "0.045", "mouseup", "1"], check=True)

    layout = None
    received = []
    if cover is not None:
        layout = open_from_shelf(device, cover, args.expected_chapters,
                                 pointer=press if args.shelf_pointer else None, on_log=received.append)
        wait_ms = args.shelf_wait_ms
        if wait_ms is None:
            wait_ms = 4000 if args.continuous else 0
        layout["shelf_wait_ms"] = wait_ms
        print(json.dumps(dict(layout=layout)), flush=True)
        if wait_ms:
            time.sleep(wait_ms / 1000)

    def capture():
        return ImageGrab.grab(bbox=tuple(args.box), xdisplay=os.environ["DISPLAY"]).convert("L")

    def difference(a, b):
        return sum(ImageChops.difference(a, b).histogram()[50:])

    def check():
        if not pid or process_id(device) != pid:
            raise RuntimeError("App process changed")
        require_focus(device, "EPubViewActivity")

    def tap(forward):
        press(*(args.next if forward else args.previous))

    check()
    initial = capture()
    if sum(initial.histogram()[:170]) != args.start_dark:
        raise RuntimeError("Unexpected starting page or window geometry")

    def run(read, wait=None):
        def report(row):
            if wait:
                row["capture"] = "xdamage"
            print(json.dumps(row), flush=True)
        trip(args.steps, check, read, difference, tap, report,
             sparse=args.sparse, return_limit=args.return_limit, summary=args.summary or args.exclude_first,
             layout=layout, exclude_first=args.exclude_first, continuous=args.continuous, wait_for_paint=wait,
             observe_first_ms=args.observe_first_ms, layout_received=received[0] if received else None)

    if args.xdamage:
        from epub_xdamage import watch
        with watch(args.box) as (read, wait):
            if initial.tobytes() != read().tobytes():
                raise RuntimeError("Initial XDamage and ImageGrab pixels differ")
            run(read, wait)
    else:
        run(capture)


if __name__ == "__main__":
    main()
