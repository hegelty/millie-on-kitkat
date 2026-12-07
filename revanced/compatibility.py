#!/usr/bin/env python3
"""Identify an official Millie e-ink APK and compare its declared API/ABI requirements."""
import argparse
import hashlib
import json
from pathlib import Path
import sys


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def main():
    catalog = json.loads(Path(__file__).with_suffix(".json").read_text(encoding="utf-8"))
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="Local, unmodified official APK")
    parser.add_argument("--expect-release", choices=catalog, help="Expected official download version")
    parser.add_argument("--api", type=int, help="Device Android API level (e.g. 19 or 22)")
    parser.add_argument("--abi", action="append", help="Device-supported ABI (repeat in preference order)")
    args = parser.parse_args()
    if (args.api is None) != (args.abi is None):
        parser.error("supply --api and --abi together to check device requirements")
    if args.api is not None and args.api < 1:
        parser.error("--api must be a positive Android API level")

    try:
        digest = sha256(args.apk)
    except OSError as exc:
        parser.exit(2, f"{exc}\n")
    for release, profile in catalog.items():
        if profile["sha256"] == digest:
            break
    else:
        print(json.dumps({"sha256": digest, "error": "unknown_original"}))
        return 2

    result = {"release": release, **profile}
    if args.expect_release and args.expect_release != release:
        result.update(error="unexpected_release", expected_release=args.expect_release)
        print(json.dumps(result, indent=2))
        return 2
    if args.api is not None:
        abi = next((name for name in args.abi if name in profile["abis"]), None)
        api_ok = args.api >= profile["min_sdk"]
        result["device"] = {"api": args.api, "abis": args.abi, "meets_min_sdk": api_ok,
                            "matching_abi": abi, "meets_api_and_abi": api_ok and abi is not None}
    print(json.dumps(result, indent=2))
    return int(args.api is not None and not result["device"]["meets_api_and_abi"])


if __name__ == "__main__":
    sys.exit(main())
