#!/usr/bin/env python3
"""Apply the published default patch bundle and verify the signed output for a device test."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
from urllib.request import urlopen

REPO = Path(__file__).resolve().parents[2]
FEED = "https://millie.hegelty.me/patches.json"
BUNDLE = "millie-eink-patches-0.2.6.rvp"
CLI = "revanced-cli-6.0.0-all.jar"
SUPPORTED = ("2.1.0.0", "2.4.0.0")


def download(url, path, digest):
    with urlopen(url, timeout=120) as response, path.open("wb") as output:
        shutil.copyfileobj(response, output)
    with path.open("rb") as saved:
        actual = hashlib.file_digest(saved, "sha256").hexdigest()
    if actual != digest:
        raise ValueError(f"Unexpected SHA-256 for {path.name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release", choices=SUPPORTED)
    parser.add_argument("output", type=Path, help="New signed APK path on this runner")
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists():
        parser.error("Output APK already exists")
    with urlopen(FEED, timeout=60) as response:
        public = json.load(response)
    checkout = json.loads((REPO / "patches.json").read_text())
    if public["version"] != "0.2.6" or public["download_url"] != checkout["download_url"]:
        raise ValueError("The public feed does not match the expected release")
    dist = REPO / "revanced/dist"
    digest, name = (dist / "SHA256SUMS").read_text().split()
    if name != BUNDLE or hashlib.sha256((dist / BUNDLE).read_bytes()).hexdigest() != digest:
        raise ValueError("Distribution bundle does not match SHA256SUMS")
    cli = json.loads((REPO / "revanced/tools.lock.json").read_text())[CLI]
    profile = json.loads((REPO / "revanced/compatibility.json").read_text())[args.release]
    with TemporaryDirectory(dir=output.parent) as folder:
        work = Path(folder)
        original = work / "original.apk"
        patched = work / "patched.apk"
        download(public["download_url"], work / BUNDLE, digest)
        download(cli["url"], work / CLI, cli["sha256"])
        url = f"https://apis.millie.co.kr/v1/download/apk/millie-app-{args.release}.apk"
        download(url, original, profile["sha256"])
        subprocess.run(["java", "-jar", work / CLI, "patch", original, "-p", work / BUNDLE, "-b",
                        "--keystore", work / "run.keystore", "-t", work / "patch", "-o", patched], check=True)
        verify = ["python3", REPO / "revanced/verify_apk.py", original, patched]
        if args.release == "2.4.0.0":
            verify.append("--touch")
        subprocess.run(verify, check=True)
        signer = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/apksigner"
        subprocess.run([signer, "verify", "--min-sdk-version", "19", patched], check=True)
        patched.rename(output)


if __name__ == "__main__":
    main()
