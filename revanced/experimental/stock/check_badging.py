#!/usr/bin/env python3
"""Cross-check the release catalog against Android Build Tools' independent APK reader."""
import argparse
import json
from pathlib import Path
import shlex
import subprocess
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("release")
    parser.add_argument("--aapt2", default="aapt2")
    args = parser.parse_args()
    catalog = Path(__file__).resolve().parents[2] / "compatibility.json"
    expected = json.loads(catalog.read_text())[args.release]
    output = subprocess.check_output([args.aapt2, "dump", "badging", args.apk], text=True)
    rows = dict(line.split(":", 1) for line in output.splitlines() if ":" in line)
    package = dict(token.split("=", 1) for token in shlex.split(rows["package"]))
    observed = {
        "package": package["name"],
        "version_name": package["versionName"],
        "version_code": int(package["versionCode"]),
        "min_sdk": int(rows["minSdkVersion"].strip("'")),
        "target_sdk": int(rows["targetSdkVersion"].strip("'")),
        "abis": sorted(shlex.split(rows["native-code"])),
    }
    for key, value in observed.items():
        want = sorted(expected[key]) if key == "abis" else expected[key]
        if value != want:
            raise SystemExit(f"{args.release} {key}: catalog={want!r}, aapt2={value!r}")
    print(json.dumps(observed))
    # Android 10 ARM64 covers the Galaxy S8 report at the manifest level.
    # x86 without 32-bit ARM translation and an unshipped ABI exercise selection.
    devices = [(19, "armeabi-v7a"), (22, "armeabi-v7a"), (23, "armeabi-v7a"),
               (29, "arm64-v8a"), (29, "x86_64"), (19, "armeabi")]
    for api, abi in devices:
        command = [sys.executable, str(catalog.with_suffix(".py")), str(args.apk),
                   "--expect-release", args.release, "--api", str(api), "--abi", abi]
        result = subprocess.run(command, stdout=subprocess.PIPE, text=True)
        installable = api >= observed["min_sdk"] and abi in observed["abis"]
        if result.returncode != (0 if installable else 1):
            raise SystemExit(f"{args.release} API {api}: unexpected status {result.returncode}")
        print(f"API {api}, {abi}: meets manifest/ABI requirements = {installable}")


if __name__ == "__main__":
    main()
