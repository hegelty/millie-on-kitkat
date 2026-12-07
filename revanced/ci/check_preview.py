#!/usr/bin/env python3
"""Verify that only the intended 2.2 DEX and the APK signature files changed."""
import argparse
from hashlib import sha256
from pathlib import Path
import re
from zipfile import ZipFile


def payload(archive):
    entries = archive.namelist()
    if len(set(entries)) != len(entries):
        raise ValueError("Duplicate ZIP member")
    return {name for name in entries
            if not re.fullmatch(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))", name)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("preview", type=Path)
    parser.add_argument("test_classpath", type=Path)
    args = parser.parse_args()
    with ZipFile(args.original) as original, ZipFile(args.preview) as preview:
        names = payload(original)
        if names != payload(preview):
            raise ValueError("Unexpected added or missing APK entries")
        for name in names - {"classes4.dex"}:
            if original.read(name) != preview.read(name):
                raise ValueError(f"Unexpected modification to {name}")
        dex = preview.read("classes4.dex")
        if sha256(dex).hexdigest() != "4a52020a2fdefa630745b017d76b96efa0f6631342a217810a4f4702b490ba33":
            raise ValueError("Unexpected classes4.dex result")
    with ZipFile(args.test_classpath, "w") as archive:
        archive.writestr("classes.dex", dex)
    print("2.2 preview APK contents verified")


if __name__ == "__main__":
    main()
