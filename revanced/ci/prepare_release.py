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
from time import sleep
from urllib.request import urlopen

from publish_feeds import stable_channel

REPO = Path(__file__).resolve().parents[2]
FEED = "https://millie.hegelty.me/patches.json"
CLI = "revanced-cli-6.0.0-all.jar"
SUPPORTED = ("2.4.0.0",)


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
    tag = os.environ.get("STABLE_TAG")
    if not tag:
        with urlopen("https://api.github.com/repos/hegelty/millie-on-kitkat/releases/latest", timeout=60) as r:
            tag = json.load(r)["tag_name"]
    checkout, _, checksums, _ = stable_channel(tag)
    # Pages deploys alongside this workflow. Never use the previous release.
    for attempt in range(7):
        if attempt:
            sleep(15)
        with urlopen(FEED, timeout=60) as response:
            public = json.load(response)
        if all(public[key] == checkout[key] for key in ("version", "download_url")):
            break
    else:
        raise ValueError("The public feed does not match the expected release")
    bundle = f"millie-eink-patches-{checkout['version']}.rvp"
    cli = json.loads((REPO / "revanced/tools.lock.json").read_text())[CLI]
    profile = json.loads((REPO / "revanced/compatibility.json").read_text())[args.release]
    with TemporaryDirectory(dir=output.parent) as folder:
        work = Path(folder)
        original = work / "original.apk"
        patched = work / "patched.apk"
        download(public["download_url"], work / bundle, checksums[bundle])
        download(cli["url"], work / CLI, cli["sha256"])
        url = f"https://apis.millie.co.kr/v1/download/apk/millie-app-{args.release}.apk"
        download(url, original, profile["sha256"])
        subprocess.run(["java", "-jar", work / CLI, "patch", original, "-p", work / bundle, "-b",
                        "--keystore", work / "run.keystore", "-t", work / "patch", "-o", patched], check=True)
        subprocess.run(["python3", REPO / "revanced/verify_apk.py", original, patched, "--touch"], check=True)
        signer = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/apksigner"
        subprocess.run([signer, "verify", "--min-sdk-version", "19", patched], check=True)
        patched.rename(output)


if __name__ == "__main__":
    main()
