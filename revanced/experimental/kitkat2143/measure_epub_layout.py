"""Measure one saved EPUB open from the foreground shelf on a dedicated KitKat AVD."""
import argparse
import json
import os
from pathlib import Path
import re
import secrets
import select
import subprocess
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "ci"))
from check_release_startup import Device, PACKAGE, process_id


def require_focus(device, activity):
    for line in device.shell("dumpsys", "window", "windows").splitlines():
        if "mCurrentFocus=" in line and f"{PACKAGE}/" in line and activity in line:
            return
    raise RuntimeError(f"Expected foreground {activity}")


def lines(stream, deadline):
    tail = b""
    while time.monotonic() < deadline:
        if not select.select([stream], [], [], max(0, deadline - time.monotonic()))[0]:
            break
        chunk = os.read(stream.fileno(), 65536)
        if not chunk:
            raise RuntimeError("Log stream closed")
        entries = (tail + chunk).split(b"\n")
        tail = entries.pop()
        yield from entries
    raise RuntimeError("Timed out waiting for EPUB layout")


def result(entries, marker, pid, *, collect_gc=False):
    # The same process may have opened several books. Do not clear the device
    # log or report a stale load, an incomplete spine or a different process.
    current = re.compile(rb"^./(?:chromium|MillieUiCompat|AndroidRuntime) *\( *" + pid.encode() + rb"\):")
    collection = re.compile(rb"^D/dalvikvm *\( *" + pid.encode() +
                            rb"\): GC_(FOR_ALLOC|CONCURRENT) freed .*?, paused (\d+)ms(?:\+(\d+)ms)?, total \d+ms\b")
    gc = dict(gc_alloc=0, gc_concurrent=0, gc_pause_ms=0) if collect_gc else {}
    started = False
    chapters = None
    batch = {}
    for line in entries:
        if not started:
            started = line.startswith(b"I/EpubBench") and line.rstrip().endswith(b": " + marker)
            continue
        if collect_gc and line.startswith(b"D/dalvikvm"):
            pause = collection.match(line)
            if pause:
                gc["gc_alloc" if pause[1] == b"FOR_ALLOC" else "gc_concurrent"] += 1
                # Concurrent work overlaps rendering. Count the two stops, never the full GC.
                gc["gc_pause_ms"] += int(pause[2]) + int(pause[3] or 0)
            continue
        if not current.match(line):
            continue
        if b"EPUB load incomplete" in line or b"FATAL EXCEPTION" in line:
            raise RuntimeError("Reader failed during load")
        match = re.search(rb"KitKat EPUB batch (\d+) (\d+) (\d+)\b", line)
        if match:
            skipped, columns, flush = map(int, match.groups())
            batch = dict(timers_skipped=skipped, columns_batched=columns, flush_ms=flush)
        match = re.search(rb"KitKat EPUB chapters (\d+) (\d+) (\d+)\b", line)
        if match:
            total, rendered, rules = map(int, match.groups())
            if not total or total != rendered or chapters is not None:
                raise RuntimeError("Incomplete or ambiguous chapter count")
            chapters = total
        match = re.search(rb"KitKat EPUB layout (\d+) (\d+) (\d+) (\d+)\b", line)
        if match:
            first, elapsed, reports, bridge = map(int, match.groups())
            if chapters is None or first > elapsed:
                raise RuntimeError("Missing chapter count or inconsistent times")
            return dict(chapters=chapters, scoped_rules=rules, viewer_started_ms=first,
                        layout_ms=elapsed, reports=reports, bridge_ms=bridge, **batch, **gc)
    raise RuntimeError("Missing layout record")


def measure(device, tap, timeout, *, collect_gc=False, pointer=None, on_log=None):
    pid = process_id(device)
    if not pid:
        raise RuntimeError("App is not running")
    require_focus(device, "BookshelfActivity")
    marker = secrets.token_hex(12)
    device.shell("log", "-p", "i", "-t", "EpubBench", marker)
    # Read one filtered stream. Repeated full logcat dumps compete with the
    # viewer for the single emulated core. Never save raw records or screens.
    tags = "EpubBench:I chromium:I MillieUiCompat:I AndroidRuntime:E"
    if collect_gc:
        tags += " dalvikvm:D"
    command = device.command + ["shell", f"logcat -v brief {tags} '*:S'"]
    with subprocess.Popen(command, stdout=subprocess.PIPE, bufsize=0) as proc:
        try:
            start = time.monotonic()
            if pointer is None:
                device.shell("input", "tap", *map(str, tap))
            else:
                pointer(*tap)
            # Delivery can precede the input tool's return. Include the
            # whole command for both ADB and the dedicated X11 display.
            tap_command = time.monotonic() - start
            metrics = result(lines(proc.stdout, start + timeout), marker.encode(), pid, collect_gc=collect_gc)
            received = time.monotonic()
            if on_log is not None:
                on_log(received)
            if pointer is not None:
                metrics["cover"] = "pointer"
            metrics["tap_command_ms"] = round(tap_command * 1000)
            metrics["tap_to_log_ms"] = round((received - start) * 1000)
        finally:
            proc.terminate()
    require_focus(device, "EPubViewActivity")
    if process_id(device) != pid:
        raise RuntimeError("App process changed")
    return metrics


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--tap", required=True, type=int, nargs=2, metavar=("X", "Y"))
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--gc", action="store_true", help="Count logged Dalvik allocation and concurrent GC pauses from the open marker through layout")
    args = parser.parse_args()
    print(json.dumps(measure(Device(args.adb, args.serial), args.tap, args.timeout, collect_gc=args.gc)))
