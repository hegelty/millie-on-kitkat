"""Cold-start the installed app and observe its login form on an API 19 test device."""
import argparse
from pathlib import Path
import re
import subprocess
import sys
import threading
import time
from xml.etree import ElementTree

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "ci"))
from check_release_startup import (
    Device, IDENTIFIER, LOGIN_ACTIVITY, PACKAGE, PASSWORD, SUBMIT, center, control, enter,
    foreground_activity, layout, process_id, screen_state, tcp_counts,
)


def login_foreground(device):
    activity = foreground_activity(device.shell("dumpsys", "activity", "activities"))
    return activity is not None and activity[0] == PACKAGE and activity[1] in LOGIN_ACTIVITY


def visible(tree, name):
    node = control(tree, name)
    if node is None or node.get("visible-to-user") == "false":
        return False
    bounds = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    if bounds is None:
        return False
    left, top, right, bottom = map(int, bounds.groups())
    return right > max(0, left) and bottom > max(0, top)


def check(device):
    device.launch()
    deadline = time.monotonic() + 240
    initial_pid = None
    first_form = None
    last_state = None
    while time.monotonic() < deadline:
        pid = process_id(device)
        if initial_pid is None and pid is not None:
            initial_pid = pid
            print(f"Launcher PID {pid}", flush=True)
        if initial_pid is not None and pid != initial_pid:
            raise RuntimeError(f"Launcher PID {initial_pid} exited or changed to {pid}")

        state = "waiting for login activity"
        if pid and login_foreground(device):
            sample_start = time.monotonic()
            try:
                tree = layout(device)
            except (ElementTree.ParseError, subprocess.SubprocessError):
                state = "UI hierarchy unavailable"
            else:
                states = screen_state(ElementTree.tostring(tree))
                if any(s in states for s in ("integrity_warning", "network_error")):
                    raise RuntimeError("App reported " + ", ".join(states))
                if (all(visible(tree, name) for name in (IDENTIFIER, PASSWORD, SUBMIT))
                        and login_foreground(device) and process_id(device) == pid):
                    state = "login form visible"
                    if first_form is None:
                        first_form = time.monotonic()
                    elif sample_start - first_form >= 60:
                        print(f"Login form observed for {sample_start - first_form:.1f}s in PID {pid}")
                        return pid
                else:
                    state = "login form unconfirmed"
        if state != "login form visible":
            first_form = None
        if state != last_state:
            print(state, flush=True)
            last_state = state
        time.sleep(1)
    raise RuntimeError("No uninterrupted 60-second series of login form observations")


def resume_login(device, pid):
    """Exercise activity restoration without starting a new app process."""
    if not login_foreground(device) or process_id(device) != pid:
        raise RuntimeError("Expected the original login activity")
    device.shell("am", "start", "-W", "-a", "android.settings.SETTINGS", timeout=60)
    top = foreground_activity(device.shell("dumpsys", "activity", "activities"))
    if top is None or top[0] != "com.android.settings":
        raise RuntimeError("Test device did not open Settings")
    device.shell("input", "keyevent", "4")
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        if login_foreground(device) and process_id(device) == pid:
            # The resumed activity can precede the new accessibility window.
            try:
                tree = layout(device)
            except (ElementTree.ParseError, subprocess.SubprocessError):
                pass
            else:
                if all(visible(tree, name) for name in (IDENTIFIER, PASSWORD, SUBMIT)):
                    print("Returned to login in the same process", flush=True)
                    return
        time.sleep(0.5)
    raise RuntimeError("Login did not resume in the same process")


def check_keyboard(device, pid):
    """Check touch focus and the IME separately. Injected text works even with no keyboard."""
    def wait_for_keyboard(shown):
        deadline = time.monotonic() + 12
        while time.monotonic() < deadline:
            state = device.shell("dumpsys", "input_method")
            if f"mInputShown={str(shown).lower()}" in state:
                return
            time.sleep(0.4)
        raise RuntimeError(f"Expected mInputShown={shown}")

    for name in (IDENTIFIER, PASSWORD):
        for attempt in ("first tap", "reopen"):
            if process_id(device) != pid or not login_foreground(device):
                raise RuntimeError("Login activity changed during keyboard test")
            field = control(layout(device), name)
            device.shell("input", "tap", *center(field))
            wait_for_keyboard(True)
            active = control(layout(device), name)
            if active is None or active.get("focused") != "true":
                raise RuntimeError(f"{name} did not receive touch focus")
            if name == PASSWORD and active.get("password") != "true":
                raise RuntimeError("Password field lost masking")
            print(f"{name} {attempt}: focused and keyboard shown", flush=True)
            device.shell("input", "keyevent", "4")
            wait_for_keyboard(False)


def submit(device, pid):
    def require_login():
        windows = device.shell("dumpsys", "window", "windows")
        focus = re.search(r"mCurrentFocus=Window\{[^\n}]*? ([\w.]+)/([\w.$]+)\}", windows)
        if (not focus or focus[1] != PACKAGE or focus[2] not in LOGIN_ACTIVITY
                or process_id(device) != pid or not login_foreground(device)):
            raise RuntimeError("The measured login session ended")

    require_login()
    tree = layout(device)
    for name, hint in ((IDENTIFIER, "아이디"), (PASSWORD, "비밀번호")):
        field = control(tree, name)
        if field is None or field.get("text") not in ("", hint):
            raise RuntimeError("Expected an empty test login form")
    uid = re.search(r"\buserId=(\d+)", device.shell("dumpsys", "package", PACKAGE))
    if not uid:
        raise RuntimeError("Cannot identify the app UID")
    identifier = "compat-test@example.invalid"
    tree = enter(device, tree, IDENTIFIER, identifier)
    require_login()
    tree = enter(device, tree, PASSWORD, "CompatibilityOnly4821")
    field, button = control(tree, IDENTIFIER), control(tree, SUBMIT)
    if field is None or field.get("text") != identifier or button is None or button.get("clickable") != "true":
        raise RuntimeError("Synthetic form is not ready")
    button_xy, password_xy = center(button), center(control(tree, PASSWORD))
    ready, submitted = threading.Event(), threading.Event()
    rejected, network_error = threading.Event(), threading.Event()

    def observe(lines):
        # Discard the event stream. Only recognize feedback from this package.
        for line in lines:
            if f"PackageName: {PACKAGE};" not in line:
                continue
            if "TYPE_VIEW_CLICKED" in line or "TYPE_VIEW_FOCUSED" in line:
                ready.set()
            if submitted.is_set() and "TYPE_NOTIFICATION_STATE_CHANGED" in line:
                if "비밀번호를 확인해주세요" in line:
                    rejected.set()
                if "통신 오류" in line or "네트워크" in line:
                    network_error.set()

    with subprocess.Popen(device.command + ["shell", "uiautomator", "events"],
                          stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                          text=True, errors="replace") as observer:
        reader = threading.Thread(target=observe, args=(observer.stdout,), daemon=True)
        reader.start()
        try:
            for _ in range(8):
                require_login()
                if "mInputShown=true" in device.shell("dumpsys", "input_method"):
                    device.shell("input", "keyevent", "4")
                    time.sleep(1)
                device.shell("input", "tap", *password_xy)
                if ready.wait(1):
                    break
            if not ready.is_set():
                raise RuntimeError("No live app UI event before submission")
            if "mInputShown=true" in device.shell("dumpsys", "input_method"):
                device.shell("input", "keyevent", "4")
                time.sleep(1)
            require_login()
            rx, tx = tcp_counts(device, uid[1])
            submitted.set()
            device.shell("input", "tap", *button_xy)
            print("Synthetic submissions: 1", flush=True)
            rejected.wait(45)
            end_rx, end_tx = tcp_counts(device, uid[1])
            if not rejected.is_set() or network_error.is_set() or end_rx <= rx or end_tx <= tx:
                raise RuntimeError("App rejection and UID TCP exchange were not confirmed")
            print(f"App rejected the synthetic login. UID TCP sent +{end_tx-tx}, received +{end_rx-rx}")
        finally:
            observer.terminate()
            observer.wait(timeout=5)
            reader.join(timeout=5)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--keyboard", action="store_true",
                        help="Tap each login field twice, dismissing the on-screen keyboard between taps")
    parser.add_argument("--resume-keyboard", action="store_true",
                        help="Open Settings, return to login, then test both inputs on a dedicated device")
    parser.add_argument("--submit", action="store_true",
                        help="Submit one synthetic login after the stability check on a dedicated test device")
    args = parser.parse_args()
    device = Device(args.adb, args.serial)
    if device.shell("getprop", "ro.build.version.sdk") != "19":
        parser.error("Expected an API 19 device")
    try:
        pid = check(device)
        if args.keyboard:
            check_keyboard(device, pid)
        if args.resume_keyboard:
            resume_login(device, pid)
            check_keyboard(device, pid)
        if args.submit:
            submit(device, pid)
    except RuntimeError as error:
        sys.exit(str(error))
    finally:
        device.shell("rm", "-f", device.dump_path)
