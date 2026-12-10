"""Compare uncompressed APK entries independently of APK/JAR signatures."""

import argparse
import re
from pathlib import Path
from zipfile import ZipFile


JAR_SIGNATURE = re.compile(
    r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)", re.I
)


def payload(archive):
    names = archive.namelist()
    if len(names) != len(set(names)):
        raise ValueError(f"Duplicate ZIP entry in {archive.filename}")
    return {name for name in names if not JAR_SIGNATURE.fullmatch(name)}


def compare(original, resigned):
    with ZipFile(original) as left, ZipFile(resigned) as right:
        names = payload(left)
        other = payload(right)
        if names != other:
            raise ValueError(f"ZIP entry names differ: {sorted(names ^ other)}")
        for name in sorted(names):
            with left.open(name) as a, right.open(name) as b:
                while True:
                    chunk = a.read(1024 * 1024)
                    if chunk != b.read(1024 * 1024):
                        raise ValueError(f"ZIP entry content differs: {name}")
                    if not chunk:
                        break
    return len(names)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("resigned", type=Path)
    args = parser.parse_args()
    print(f"{compare(args.original, args.resigned)} identical non-signature entries")
