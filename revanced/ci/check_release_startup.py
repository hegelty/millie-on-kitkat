#!/usr/bin/env python3
"""Check a released patch on a disposable ARM emulator, through one rejected test login."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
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


def center(node):
    if node is None or node.get("enabled") != "true":
        raise RuntimeError("The expected enabled control was unavailable")
    x, y, right, bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    if x >= right or y >= bottom:
        raise RuntimeError("Control has empty bounds")
    return str((x + right) // 2), str((y + bottom) // 2)


def process_id(device):
    for line in device.shell("ps").splitlines():
        fields = line.split()
        if len(fields) >= 2 and fields[-1] == PACKAGE and fields[1].isdigit():
            return fields[1]
    return None


def check_launch(device, number):
    device.shell("logcat", "-c")
    device.launch()
    launched = time.monotonic()
    deadline = launched + 150
    dismissed = False
    last = "waiting for activity"
    while time.monotonic() < deadline:
        current = foreground_activity(device.shell("dumpsys", "activity", "activities"))
        if current and current[0] == PACKAGE:
            try:
                tree = layout(device)
            except (ElementTree.ParseError, subprocess.TimeoutExpired, subprocess.CalledProcessError):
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
                continue
            # Some readers report a delayed integrity dialog after the form appears.
            if (time.monotonic() - launched >= 45 and current[1] in LOGIN_ACTIVITY
                    and all(control(tree, k) is not None for k in (IDENTIFIER, PASSWORD, SUBMIT))):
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
    # Only fixed synthetic inputs on the disposable emulator. The observer runs
    # in its own package and uses Android's public UI testing interface.
    tree = enter(device, tree, IDENTIFIER, "compat-test@example.invalid")
    tree = enter(device, tree, PASSWORD, "CompatibilityOnly4821")
    if control(tree, IDENTIFIER).get("text") != "compat-test@example.invalid":
        raise RuntimeError("Synthetic identifier was not entered correctly")
    rx_before, tx_before = tcp_counts(device, uid)
    output = device.shell("am", "instrument", "-w",
                          "me.crema.releaseprobe/.LoginProbe", timeout=90)
    rx, tx = tcp_counts(device, uid)
    expected = "invalid-credentials-toast"
    if (f"INSTRUMENTATION_RESULT: observed={expected}" not in output
            or "INSTRUMENTATION_CODE: -1" not in output or rx <= rx_before or tx <= tx_before):
        raise RuntimeError(f"Login exchange unconfirmed: {output}, "
                           f"app UID TCP sent +{tx-tx_before} / received +{rx-rx_before}")
    print(f"Login submission: {expected}, app UID TCP sent +{tx-tx_before} / "
          f"received +{rx-rx_before} bytes", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--api", type=int, required=True)
    parser.add_argument("--version", choices=("2.4.0.0",), required=True)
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
