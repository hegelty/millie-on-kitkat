"""Time consecutive turns and the return trip on a dedicated X11 KitKat AVD."""
import argparse
import json
import os
import subprocess
import time

from measure_epub_layout import Device, measure, process_id, require_focus


def settle(before, samples, difference, *, sparse=False):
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
        if elapsed - changed >= 2.35 and small and elapsed >= 4.5:
            return frame, dict(first_ms=None, stable_ms=None, changed_pixels=pixels,
                               sparse_first_ms=round(first * 1000),
                               sparse_stable_ms=round(changed * 1000))
        if elapsed - changed >= 2.35 and not small:
            return frame, dict(first_ms=round(first * 1000), stable_ms=round(changed * 1000),
                               changed_pixels=pixels)
    raise RuntimeError("No stable page change. Check position before continuing.")


def turn_summary(rows, *, layout=None):
    """Summarize a completed trip using the same stability threshold in both directions."""
    # A larger diagnostic return limit lets us finish inspecting the trip,
    # but does not relax the 100-pixel match used to validate the benchmark.
    uncertain = sum(row["stable_ms"] is None or row.get("return_pixels", 0) > 100
                    for row in rows)
    if uncertain:
        return dict(valid=False, samples=len(rows), uncertain_samples=uncertain)
    times = [row["stable_ms"] for row in rows]
    steps = len(rows) // 2
    mean = sum(times) / len(times)
    summary = dict(valid=True, samples=len(times), mean_stable_ms=mean,
                   next_mean_stable_ms=sum(times[:steps]) / steps,
                   previous_mean_stable_ms=sum(times[steps:]) / steps,
                   max_stable_ms=max(times),
                   within_250_ms=sum(ms <= 250 for ms in times),
                   mean_within_250_ms=mean <= 250,
                   within_500_ms=sum(ms <= 500 for ms in times),
                   mean_within_500_ms=mean <= 500)
    if layout is not None:
        elapsed = layout["tap_to_log_ms"]
        summary.update(tap_to_log_ms=elapsed, shelf_within_30_s=elapsed <= 30000,
                       both_within_target=elapsed <= 30000 and mean <= 250)
    return summary


def trip(steps, check, capture, difference, tap, report, *, sparse=False, return_limit=100,
         summary=False, layout=None):
    # Hold only the comparison regions in memory. Never print the images,
    # coordinates, book metadata or accessibility tree.
    pages = []
    rows = []
    after = None
    for index in range(steps * 2):
        check()
        before = capture()
        if after is not None and difference(before, after) > 100:
            raise RuntimeError("Page changed between inputs")
        time.sleep(.1)
        if difference(before, capture()) > 100:
            raise RuntimeError("Unstable page before input")
        forward = index < steps
        if forward:
            pages.append(before)
        start = time.monotonic()
        tap(forward)

        def samples():
            while time.monotonic() - start < 45:
                image = capture()
                yield time.monotonic() - start, image
                time.sleep(.03)

        after, metrics = settle(before, samples(), difference, sparse=sparse)
        if not forward:
            metrics["return_pixels"] = difference(pages.pop(), after)
        if summary:
            rows.append(metrics)
        report(dict(direction="next" if forward else "previous", **metrics))
        if metrics.get("return_pixels", 0) > return_limit:
            raise RuntimeError("Return page differs. Check position before continuing.")
    check()
    if summary:
        report(dict(summary=turn_summary(rows, layout=layout)))


def open_from_shelf(device, tap, chapters):
    layout = measure(device, tap, 180, collect_gc=True)
    if chapters is not None and layout["chapters"] != chapters:
        raise RuntimeError("Unexpected chapter count. Check the book before turning pages.")
    return layout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--xdotool", default="xdotool")
    parser.add_argument("--box", nargs=4, type=int, required=True, metavar=("L", "T", "R", "B"))
    parser.add_argument("--next", nargs=2, type=int, required=True, metavar=("X", "Y"))
    parser.add_argument("--previous", nargs=2, type=int, required=True, metavar=("X", "Y"))
    parser.add_argument("--steps", type=int, choices=range(1, 13), default=6)
    parser.add_argument("--shelf-tap", nargs=2, type=int, metavar=("X", "Y"),
                        help="Open a downloaded EPUB using ADB screen coordinates before the first turn. "
                             "The turn targets and comparison box still use X11 coordinates.")
    parser.add_argument("--expected-chapters", type=int,
                        help="Stop before turning pages if the shelf tap opens a different chapter count.")
    parser.add_argument("--summary", action="store_true",
                        help="Append tap-to-stable averages and counts within 250 and 500 ms "
                             "as a JSONL summary after a complete trip. "
                             "Sparse changes or returns differing by over 100 pixels invalidate it.")
    parser.add_argument("--sparse", action="store_true",
                        help="Report changes of 1401–10000 pixels separately after 4.5 seconds")
    parser.add_argument("--return-limit", type=int, default=100,
                        help="Stop above this return difference (0–500 pixels, default 100)")
    parser.add_argument("--start-dark", type=int, required=True,
                        help="Expected pixel count below gray level 170 at the starting position")
    args = parser.parse_args()
    left, top, right, bottom = args.box
    if args.expected_chapters is not None and (args.shelf_tap is None or args.expected_chapters < 1):
        parser.error("--expected-chapters requires --shelf-tap and a positive chapter count")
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
    layout = None
    if args.shelf_tap is not None:
        layout = open_from_shelf(device, args.shelf_tap, args.expected_chapters)
        print(json.dumps(dict(layout=layout)), flush=True)

    def capture():
        return ImageGrab.grab(bbox=tuple(args.box), xdisplay=os.environ["DISPLAY"]).convert("L")

    def difference(a, b):
        return sum(ImageChops.difference(a, b).histogram()[50:])

    def check():
        if not pid or process_id(device) != pid:
            raise RuntimeError("App process changed")
        require_focus(device, "EPubViewActivity")

    def tap(forward):
        x, y = args.next if forward else args.previous
        subprocess.run([args.xdotool, "mousemove", str(x), str(y), "mousedown", "1",
                        "sleep", "0.045", "mouseup", "1"], check=True)

    check()
    if sum(capture().histogram()[:170]) != args.start_dark:
        raise RuntimeError("Unexpected starting page or window geometry")
    trip(args.steps, check, capture, difference, tap, lambda row: print(json.dumps(row), flush=True),
         sparse=args.sparse, return_limit=args.return_limit, summary=args.summary, layout=layout)


if __name__ == "__main__":
    main()
