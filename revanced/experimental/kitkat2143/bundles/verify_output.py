#!/usr/bin/env python3
"""Verify the patcher's output against just the input APK and pinned entry hashes."""
import argparse
from pathlib import Path
from zipfile import BadZipFile, ZipFile

from build_bundles import COLUMNS, ENTRIES, STEM, payload
import stock
from experimental.kitkat2143.verify_preview import digest

# Both profiles use the same JS. Only the existing trial has a different DEX.
UPDATE = {path: stock.EXPECTED[path] for path in ENTRIES}
UPDATE["classes2.dex"] = "ed17229ffe5ac78a44ecad13736f52ae1abccc495383bb7fa4b976898c7cc0d2"


def verify(source, result):
    with source.open("rb") as stream:
        fingerprint = digest(stream)
    if fingerprint == stock.ORIGINAL:
        profile, expected = stock.STEM, stock.EXPECTED
    elif fingerprint == COLUMNS:
        profile, expected = STEM, UPDATE
    else:
        raise ValueError("Expected the original 2.14.3.0 or columns APK")

    with ZipFile(source) as before, ZipFile(result) as after:
        old, new = payload(before), payload(after)
        required = old | expected.keys()
        if new != required:
            raise ValueError(f"Unexpected APK entry set: {sorted(new ^ required)}")
        changed = 0
        for name in sorted(new):
            original = None
            if name in old:
                with before.open(name) as entry:
                    original = digest(entry)
            with after.open(name) as entry:
                actual = digest(entry)
            if actual != expected.get(name, original):
                raise ValueError(f"Unexpected APK entry content: {name}")
            if original is not None and original != actual:
                changed += 1
    return profile, len(new), changed, len(new - old)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        name, total, changed, added = verify(args.input, args.output)
    except (OSError, ValueError, BadZipFile) as exc:
        parser.error(str(exc))
    print(f"{name}: verified {total} non-signature entries ({changed} changed, {added} added)")
