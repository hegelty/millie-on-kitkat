#!/usr/bin/env python3
"""Verify the patcher's output against just the input APK and pinned entry hashes."""
import argparse
import gzip
import re
from pathlib import Path
from zipfile import BadZipFile, ZipFile

from build_bundles import COLUMNS, ENTRIES, STEM, payload
import stock
from experimental.kitkat2143.verify_preview import digest

# Both profiles now produce the same integrated reader.
UPDATE = {path: stock.EXPECTED[path] for path in (*ENTRIES, stock.INLINE, stock.OPACITY)}


def published_hashes(bundle):
    """Read file digests from a verified RVP when stable and dev differ."""
    with ZipFile(bundle) as archive:
        names = payload(archive)
        expected = {}
        for row in archive.read("epub2143/payload.properties").decode("ascii").splitlines():
            if not row.startswith("after."):
                continue
            name, _, value = row[6:].partition("=")
            if name in expected or not re.fullmatch(r"[0-9a-f]{64}", value):
                raise ValueError(f"Invalid published entry: {name}")
            expected[name] = value
        # A delta header stores MDLT01, the source SHA-256 and the output SHA-256.
        for name, part in {**stock.DELTAS, stock.INLINE: "inline"}.items():
            entry = f"epub2143/{part}.delta.gz"
            if entry not in names and name in (stock.INLINE, stock.SEARCH):
                continue
            with archive.open(entry) as raw, gzip.GzipFile(fileobj=raw) as stream:
                header = stream.read(70)
            if len(header) != 70 or not header.startswith(b"MDLT01") or name in expected:
                raise ValueError(f"Invalid published delta: {part}")
            expected[name] = header[38:70].hex()
        # v0.3.8 predates the inline viewer, search changes and ARM frame helper.
        required = set(stock.EXPECTED)
        if "epub2143/inline.delta.gz" not in names:
            required -= {stock.INLINE, stock.SEARCH, stock.OPACITY}
        if set(expected) != required:
            raise ValueError("Unexpected published 2.14.3.0 entry set")
        return expected


def verify(source, result, published=None):
    with source.open("rb") as stream:
        fingerprint = digest(stream)
    if fingerprint == stock.ORIGINAL:
        profile = stock.STEM
        expected = stock.EXPECTED if published is None else published_hashes(published)
    elif published is None and fingerprint == COLUMNS:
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
    parser.add_argument("--published", type=Path, help="Use a checksum-verified published ReVanced bundle")
    args = parser.parse_args()
    try:
        name, total, changed, added = verify(args.input, args.output, args.published)
    except (OSError, ValueError, KeyError, EOFError, BadZipFile) as exc:
        parser.error(str(exc))
    print(f"{name}: verified {total} non-signature entries ({changed} changed, {added} added)")
