#!/usr/bin/env python3
"""Observe two cold starts of the installed Millie e-ink app over ADB."""
import argparse
import json
import re
import subprocess
import sys
import time
import uuid
from xml.etree import ElementTree

PACKAGE = "kr.co.millie.eink"


def screen_state(xml):
    """Only return recognized UI signals. Never retain raw screen text."""
    root = ElementTree.fromstring(xml)
    nodes = [n for n in root.iter("node") if n.get("package") in {PACKAGE, "android"}]
    labels = " ".join(n.get(key, "") for n in nodes for key in ("text", "content-desc"))
    if any(s in labels for s in ("정상적인 경로", "비정상적인 앱", "변조", "AppGuard")):
        return ["integrity_warning"] + sorted(set(re.findall(r"(?<!\d)40[12](?!\d)", labels)))
    if any(s in labels for s in ("통신 오류", "통신오류", "네트워크 연결 오류", "네트워크 상태를 확인")):
        return ["network_error"]
    if any(n.get("package") == PACKAGE and "로그인" in
           (n.get("text", "") + n.get("content-desc", "")) for n in nodes):
        return ["login"]
    return ["other_screen"]


def foreground_activity(dump):
    for line in dump.splitlines():
        if re.search(r'\b(mResumedActivity|topResumedActivity|ResumedActivity)\b', line):
            match = re.search(r" ([\w.]+)/([\w.$]+)", line)
            if match:
                return match.groups()
    return None


class Device:
    def __init__(self, adb, serial):
        self.command = [adb] + (["-s", serial] if serial else [])
        self.dump_path = "/data/local/tmp/millie-ui-" + uuid.uuid4().hex + ".xml"

    def shell(self, *args, timeout=25):
        result = subprocess.run(self.command + ["shell", *args], capture_output=True,
                                text=True, errors="replace", timeout=timeout, check=True)
        return result.stdout.strip()

    def launch(self):
        self.shell("am", "force-stop", PACKAGE)
        result = self.shell("am", "start", "-a", "android.intent.action.MAIN",
                            "-c", "android.intent.category.LAUNCHER", "-n",
                            PACKAGE + "/.SplashActivity", timeout=60)
        if "Error" in result or "Exception" in result or "Starting: Intent" not in result:
            raise RuntimeError("Launcher activity did not start")

    def observe(self):
        started = foreground_activity(self.shell("dumpsys", "activity", "activities"))
        if started is None:
            return None, ["unknown_activity"]
        if started[0] != PACKAGE:
            return None, ["outside_app"]
        # UIAutomator can fail without a nonzero shell exit code on old Android.
        self.shell("rm", "-f", self.dump_path)
        try:
            self.shell("uiautomator", "dump", self.dump_path, timeout=15)
            state = screen_state(self.shell("cat", self.dump_path))
        except (ElementTree.ParseError, subprocess.TimeoutExpired, subprocess.CalledProcessError):
            return started[1], ["ui_unavailable"]
        return started[1], state


def verdict(launches):
    if any("launch_error" in run for run in launches):
        return "launch_error"
    if all("integrity_warning" in run for run in launches):
        return "warning_on_both_launches"
    if any("network_error" in run for run in launches):
        return "network_error"
    if all(run and run[-1] == "login" for run in launches) and "integrity_warning" not in launches[-1]:
        return "login_visible_on_both_launches"
    return "inconclusive"


def collect(device, seconds):
    package_info = device.shell("dumpsys", "package", PACKAGE)
    version = re.search(r"\bversionName=([^\s]+)", package_info)
    if not version:
        raise RuntimeError("Millie e-ink package is unavailable")
    result = {"model": device.shell("getprop", "ro.product.model"),
              "sdk": device.shell("getprop", "ro.build.version.sdk"),
              "device_abi": device.shell("getprop", "ro.product.cpu.abi"),
              "app_version": version[1], "launches": [], "activities": []}
    abi = re.search(r"\bprimaryCpuAbi=([^\s]+)", package_info)
    result["app_abi"] = abi[1] if abi else None
    try:
        for i in range(2):
            sequence = []
            activities = []
            result["activities"].append(activities)
            result["launches"].append(sequence)
            print(f"Launch {i + 1}/2. Dismiss visible warnings to continue. Do not log in.", file=sys.stderr)
            try:
                device.launch()
            except (RuntimeError, subprocess.SubprocessError):
                sequence.append("launch_error")
                continue
            deadline = time.monotonic() + seconds
            while True:
                activity, state = device.observe()
                if activity and activities[-1:] != [activity]:
                    activities.append(activity)
                # Keep screen transitions in order, including a second warning after dismissal.
                if sequence[-len(state):] != state:
                    sequence.extend(state)
                if time.monotonic() >= deadline:
                    break
                time.sleep(1)
    finally:
        device.shell("rm", "-f", device.dump_path)
    result["result"] = verdict(result["launches"])
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", help="adb device serial (required with multiple devices)")
    parser.add_argument("--seconds", type=int, default=45, help="minimum observation time per launch")
    args = parser.parse_args()
    if args.seconds < 1:
        parser.error("--seconds must be positive")
    try:
        result = collect(Device(args.adb, args.serial), args.seconds)
    except (OSError, subprocess.SubprocessError, RuntimeError) as exc:
        print(f"ADB observation failed ({type(exc).__name__}). Check adb devices and the installed app.",
              file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result["result"] == "login_visible_on_both_launches" else 1


if __name__ == "__main__":
    sys.exit(main())
