#!/usr/bin/env python3
"""Apply the official 2.14.3.0 reader from the published release or this checkout."""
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

from publish_feeds import REPO, stable_channel
from reader import VERSION, apply_reader, check_rejection

FEED = "https://millie.hegelty.me/patches.json"
CLI = "revanced-cli-6.0.0-all.jar"


def verify_digest(path, digest):
    with path.open("rb") as saved:
        actual = hashlib.file_digest(saved, "sha256").hexdigest()
    if actual != digest:
        raise ValueError(f"Unexpected SHA-256 for {path.name}")


def download(url, path, digest):
    with urlopen(url, timeout=120) as response, path.open("wb") as output:
        shutil.copyfileobj(response, output)
    verify_digest(path, digest)


def published_bundle(work):
    tag = os.environ.get("STABLE_TAG")
    if not tag:
        with urlopen("https://api.github.com/repos/hegelty/millie-on-kitkat/releases/latest", timeout=60) as r:
            tag = json.load(r)["tag_name"]
    checkout, _, checksum = stable_channel(tag)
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
    bundle = work / f"millie-eink-patches-{checkout['version']}.rvp"
    download(public["download_url"], bundle, checksum)
    return bundle


def checkout_bundle():
    from build import ROOT, VERSION as bundle_version
    from generate_site import ARCHIVE_ROW, generate

    generate(REPO, bundle_version, check=True)
    bundle = ROOT / "dist" / f"millie-eink-patches-{bundle_version}.rvp"
    active, *other = (bundle.parent / "SHA256SUMS").read_text().splitlines()
    if other and other != [ARCHIVE_ROW]:
        raise ValueError("Unexpected extra distribution")
    checksum, name = active.split()
    if name != bundle.name:
        raise ValueError("Bundle checksum name does not match this checkout")
    verify_digest(bundle, checksum)
    return bundle


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release", choices=(VERSION,))
    parser.add_argument("output", type=Path, help="New signed APK path on this runner")
    parser.add_argument("--checkout", action="store_true", help="Test the local development RVP")
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists():
        parser.error("Output APK already exists")
    cli = json.loads((REPO / "revanced/tools.lock.json").read_text())[CLI]
    profile = json.loads((REPO / "revanced/compatibility.json").read_text())[args.release]
    with TemporaryDirectory(dir=output.parent) as folder:
        work = Path(folder)
        original = work / "original.apk"
        patched = work / "patched.apk"
        bundle = checkout_bundle() if args.checkout else published_bundle(work)
        download(cli["url"], work / CLI, cli["sha256"])
        url = f"https://apis.millie.co.kr/v1/download/apk/millie-app-{args.release}.apk"
        download(url, original, profile["sha256"])
        apply_reader(work / CLI, bundle, original, patched, published=not args.checkout)
        if args.checkout:
            check_rejection(work / CLI, bundle, patched)
        tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
        subprocess.run([tools / "zipalign", "-c", "4", patched], check=True)
        subprocess.run([tools / "apksigner", "verify", "--min-sdk-version", "19", patched], check=True)
        patched.rename(output)


if __name__ == "__main__":
    main()
