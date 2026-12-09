#!/usr/bin/env python3
"""Verify the signed Millie 2.14.3.0 native compatibility experiment."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
from zipfile import ZipFile

ORIGINAL = "df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6"
# Measured independently from the official binary XML after changing only minSdkVersion.
EXPECTED = {
    "AndroidManifest.xml": "19bebce20020df81e2fdf75ef3b4ac35d701934529f8ccda0a9c8a20735c3a51",
    "lib/armeabi-v7a/libsqlcipher.so": "76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f",
}


def digest(stream):
    return hashlib.file_digest(stream, "sha256").hexdigest()


def entries(archive):
    names = archive.namelist()
    if len(names) != len(set(names)):
        raise ValueError("Duplicate ZIP entry")
    return {name for name in names
            if not re.fullmatch(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))", name)}


def verify(original, patched, signer):
    with original.open("rb") as source:
        if digest(source) != ORIGINAL:
            raise ValueError("Expected the official 2.14.3.0 APK, version code 232")
    with ZipFile(original) as before, ZipFile(patched) as after:
        names = entries(before)
        if entries(after) != names:
            raise ValueError("Unexpected added or removed APK entries")
        for name in sorted(names):
            if name in EXPECTED:
                expected = EXPECTED[name]
            else:
                with before.open(name) as stream:
                    expected = digest(stream)
            with after.open(name) as stream:
                if digest(stream) != expected:
                    raise ValueError(f"Unexpected content in {name}")
    subprocess.run([signer, "verify", "--min-sdk-version", "19", str(patched)], check=True,
                   stdout=subprocess.DEVNULL)
    print(f"Verified the API 19 signature and {len(names)} APK entries. "
          "Expected changes: minSdkVersion and the ARMv7 SQLCipher library.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("patched", type=Path)
    parser.add_argument("--apksigner", help="Path to the Android SDK apksigner")
    args = parser.parse_args()
    signer = args.apksigner or shutil.which("apksigner")
    if not signer and "ANDROID_HOME" in os.environ:
        signer = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/apksigner"
    if not signer:
        parser.error("Supply --apksigner or set ANDROID_HOME")
    verify(args.original, args.patched, signer)
