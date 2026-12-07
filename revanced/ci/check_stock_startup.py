#!/usr/bin/env python3
"""Check the measured stock startup outcome on a dedicated, freshly installed CI emulator."""
import argparse
from pathlib import Path
import re
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from device_smoke import Device, PACKAGE, foreground_activity


def stock_22_crash_pids(device):
    lines = device.shell("logcat", "-d", "-v", "brief", "AndroidRuntime:E", "*:S")
    # Match all three records in the same process, even when logcat interleaves other PIDs.
    records = {}
    for pid, message in re.findall(r"^E/AndroidRuntime\(\s*(\d+)\): (.+)$", lines, re.MULTILINE):
        records.setdefault(pid, set()).add(message.rstrip())
    return {pid for pid, messages in records.items() if {
        "FATAL EXCEPTION: main", f"Process: {PACKAGE}, PID: {pid}",
        "java.lang.VerifyError: kotlinx/coroutines/CoroutineId$$ExternalSyntheticBackport0",
    } <= messages}


def check_launch(device, api):
    before = stock_22_crash_pids(device) if api == 19 else set()
    device.launch()
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        if api == 19:
            if stock_22_crash_pids(device) - before:
                return "Known stock 2.2 startup failure reproduced (CoroutineId VerifyError)"
        else:
            activity = foreground_activity(device.shell("dumpsys", "activity", "activities"))
            if activity in ((PACKAGE, ".user.LoginActivity"), (PACKAGE, PACKAGE + ".user.LoginActivity")):
                return f"Stock 2.4 login activity resumed: {PACKAGE}/.user.LoginActivity"
        time.sleep(2)
    expected = "a new stock 2.2 VerifyError" if api == 19 else "the stock 2.4 login activity"
    raise SystemExit(f"Did not observe {expected} within 90 seconds")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("api", type=int, choices=(19, 22))
    args = parser.parse_args()
    device = Device("adb", args.serial)
    if not device.shell("pm", "path", PACKAGE).startswith("package:"):
        raise SystemExit("Android package manager could not find the installed package")
    for launch in (1, 2):
        print(f"Launch {launch}: {check_launch(device, args.api)}", flush=True)


if __name__ == "__main__":
    main()
