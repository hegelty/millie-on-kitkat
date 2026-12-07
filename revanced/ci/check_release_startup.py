#!/usr/bin/env python3
"""Check a released patch on a disposable ARM emulator, through one rejected test login."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
from xml.etree import ElementTree

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from device_smoke import Device, PACKAGE, foreground_activity, screen_state

PREFIX = PACKAGE + ":id/"
IDENTIFIER = "textField_login_identifier"
PASSWORD = "textField_login_password"
SUBMIT = "button_login"
LOGIN_ACTIVITY = (".user.LoginActivity", PACKAGE + ".user.LoginActivity")


def layout(device):
    device.shell("rm", "-f", device.dump_path)
    device.shell("uiautomator", "dump", device.dump_path, timeout=20)
    return ElementTree.fromstring(device.shell("cat", device.dump_path))


def control(tree, name):
    return tree.find(f".//node[@resource-id='{PREFIX}{name}']")


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.attrib["bounds"])))


def center(node, tree=None):
    if node is None or node.get("enabled") != "true":
        raise RuntimeError("The expected enabled control was unavailable")
    x, y, right, bottom = bounds(node)
    # Old e-ink layouts can overlay the middle of the submit button with the
    # viewer guide. Choose an interior point clear of other clickable controls.
    covered = []
    if tree is not None:
        for other in tree.iter("node"):
            if other is node or other.get("clickable") != "true":
                continue
            left, top, r, b = bounds(other)
            if left <= x and top <= y and r >= right and b >= bottom:
                continue  # A parent view rather than an overlapping control.
            covered.append((left, top, r, b))
    for fy in (0.25, 0.5, 0.75):
        for fx in (0.5, 0.2, 0.8):
            px, py = int(x + (right - x) * fx), int(y + (bottom - y) * fy)
            if (x <= px < right and y <= py < bottom
                    and not any(l <= px < r and t <= py < b for l, t, r, b in covered)):
                return str(px), str(py)
    raise RuntimeError("No visible point available on the control")


def process_id(device):
    for line in device.shell("ps").splitlines():
        fields = line.split()
        if len(fields) >= 2 and fields[-1] == PACKAGE and fields[1].isdigit():
            return fields[1]
    return None


def check_launch(device, number):
    device.shell("logcat", "-c")
    device.launch()
    deadline = time.monotonic() + 150
    dismissed = False
    last = "waiting for activity"
    while time.monotonic() < deadline:
        current = foreground_activity(device.shell("dumpsys", "activity", "activities"))
        if current and current[0] == PACKAGE:
            try:
                tree = layout(device)
            except (ElementTree.ParseError, subprocess.TimeoutExpired):
                last = "UI hierarchy unavailable"
                continue
            state = screen_state(ElementTree.tostring(tree))
            last = f"{current[1]} / {','.join(state)}"
            if "integrity_warning" in state:
                if dismissed or number == 2:
                    raise RuntimeError(f"Repeated integrity warning on launch {number}: {state}")
                # The released app can display an installation notice on its first start.
                ok = next((n for n in tree.iter("node") if n.get("text") in {"확인", "OK"}
                           and n.get("clickable") == "true"), None)
                device.shell("input", "tap", *center(ok))
                dismissed = True
            if current[1] in LOGIN_ACTIVITY and all(control(tree, k) is not None
                                                    for k in (IDENTIFIER, PASSWORD, SUBMIT)):
                pid = process_id(device)
                logs = device.shell("logcat", "-d", "-v", "brief", "MillieTls:I", "*:S")
                if pid and re.search(rf"MillieTls\(\s*{pid}\): TLS engine ready: .*insertedAt=1\b", logs):
                    print(f"Launch {number}: login form visible, TLS provider active in PID {pid}, "
                          f"first-run notice dismissed={dismissed}", flush=True)
                    return tree
        time.sleep(1)
    raise RuntimeError(f"Launch {number} did not reach a TLS-ready login form: {last}")


def enter(device, tree, name, value):
    device.shell("input", "tap", *center(control(tree, name)))
    device.shell("input", "text", value)
    if "mInputShown=true" in device.shell("dumpsys", "input_method"):
        device.shell("input", "keyevent", "4")
    return layout(device)


def tcp_counts(device, uid):
    rows = device.shell("cat", "/proc/net/xt_qtaguid/stats").splitlines()
    fields = rows[0].split()
    received, sent = 0, 0
    for line in rows[1:]:
        row = dict(zip(fields, line.split()))
        if row["iface"] != "lo" and row["uid_tag_int"] == uid and row["acct_tag_hex"] == "0x0":
            received += int(row["rx_tcp_bytes"])
            sent += int(row["tx_tcp_bytes"])
    return received, sent


def submit_once(device, tree, uid):
    # Both values are fixed synthetic fixtures. This test never takes account secrets.
    tree = enter(device, tree, IDENTIFIER, "compat-test@example.invalid")
    tree = enter(device, tree, PASSWORD, "CompatibilityOnly4821")
    position = center(control(tree, SUBMIT), tree)
    # A toast can disappear before a UI dump finishes. Observe button and response
    # events before submitting, and keep the synthetic form contents out of CI logs.
    with tempfile.TemporaryFile() as events:
        observer = subprocess.Popen(device.command + ["shell", "uiautomator", "events"],
                                    stdout=events, stderr=subprocess.DEVNULL)
        try:
            deadline = time.monotonic() + 20
            while time.monotonic() < deadline:
                if observer.poll() is not None:
                    raise RuntimeError("UI event observer exited before submission")
                if "accessibilityEnabled=true" in device.shell("dumpsys", "accessibility"):
                    break
                time.sleep(0.3)
            else:
                raise RuntimeError("UI event observer failed to start")
            rx_before, tx_before = tcp_counts(device, uid)
            device.shell("input", "tap", *position)
            deadline = time.monotonic() + 45
            while time.monotonic() < deadline:
                data = os.pread(events.fileno(), 128 * 1024, 0).decode(errors="replace")
                app_events = [line for line in data.splitlines() if "PackageName: " + PACKAGE + ";" in line]
                clicked = any("TYPE_VIEW_CLICKED" in line and "Text: [로그인]" in line for line in app_events)
                replies = [line for line in app_events if "TYPE_NOTIFICATION_STATE_CHANGED" in line]
                if any("통신 오류" in line or "네트워크" in line for line in replies):
                    raise RuntimeError("The login form reported a network error")
                rejected = any("비밀번호를 확인해주세요" in line for line in replies)
                if clicked and rejected:
                    rx, tx = tcp_counts(device, uid)
                    if rx > rx_before and tx > tx_before:
                        print(f"Login submission: observed button event, app UID TCP "
                              f"sent +{tx-tx_before} / received +{rx-rx_before} bytes, "
                              "and the invalid-credentials response", flush=True)
                        return
                time.sleep(0.5)
            raise RuntimeError("Could not confirm login submission, TCP exchange and rejection together")
        finally:
            observer.terminate()
            try:
                observer.wait(timeout=3)
            except subprocess.TimeoutExpired:
                observer.kill()
                observer.wait()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--api", type=int, required=True)
    parser.add_argument("--version", choices=("2.1.0.0", "2.4.0.0"), required=True)
    args = parser.parse_args()
    device = Device("adb", args.serial)
    if device.shell("getprop", "ro.kernel.qemu") != "1" or device.shell("getprop", "ro.build.version.sdk") != str(args.api):
        raise RuntimeError("Expected a dedicated emulator at the requested API level")
    package = device.shell("dumpsys", "package", PACKAGE)
    profile = json.loads((Path(__file__).resolve().parents[1] / "compatibility.json").read_text())[args.version]
    for key, value in {"versionName": args.version, "versionCode": profile["version_code"]}.items():
        if not re.search(rf"\b{key}={re.escape(str(value))}(?=\s|$)", package):
            raise RuntimeError(f"Unexpected installed {key}")
    uid = re.search(r"\buserId=(\d+)", package)
    if not uid:
        raise RuntimeError("Could not identify the installed app UID")
    device.shell("svc", "power", "stayon", "true")
    device.shell("settings", "put", "system", "screen_off_timeout", "1800000")
    device.shell("input", "keyevent", "KEYCODE_WAKEUP")
    device.shell("input", "keyevent", "82")
    try:
        check_launch(device, 1)
        tree = check_launch(device, 2)
        submit_once(device, tree, uid[1])
    finally:
        device.shell("rm", "-f", device.dump_path)


if __name__ == "__main__":
    main()
