#!/usr/bin/env python3
"""Compare all non-signature APK entries with the 2.3.0.0 control and verified outputs."""
import argparse
import hashlib
from pathlib import Path
import re
from zipfile import ZipFile

SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)
CHANGES = {
    "AndroidManifest.xml": "c4e7d99cb91ef93d6001b63ac9591db96474a3134641a736ebf1c30b9677bf5a",
    "classes.dex": "958a36e0fd53321ef7c3cc97a99488ace13b911d3195861801a0ef5b5aab4fd9",
    "lib/armeabi-v7a/libconscrypt_jni.so": "ea54515c67cd123fd33d398c036849de9a57e0c148052348e828aed6381d72d0",
}

def contents(apk):
    with ZipFile(apk) as z:
        names = z.namelist()
        if len(set(names)) != len(names):
            raise ValueError("Duplicate APK entry")
        return {n: hashlib.sha256(z.read(n)).hexdigest() for n in names if not SIGNATURE.fullmatch(n)}

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("result", type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.original.read_bytes()).hexdigest() != "7661f8e7d3c42e60f9d0581dafafb86906f0ce23921fd20453bf2eec74ca8baa":
        parser.error("Original APK SHA-256 mismatch")
    expected = contents(args.original)
    expected.update(CHANGES)
    if expected != contents(args.result):
        parser.error("Patched APK entries differ from the verified outputs")
    print(f"Verified {len(expected)} non-signature entries")
