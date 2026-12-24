"""Assemble stable and development ReVanced feeds from Git data without checking out or running dev code."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from generate_site import REPO, channel, remove_retired_feeds


ARCHIVE_ROW = (
    "7c05c9a32e122c412aba553bb22f23834927d4151458508f91bc454af93ffd60"
    "  millie-eink-patches-0.3.9.mpp"
)


def read_ref(ref, path):
    return subprocess.check_output(["git", "show", f"{ref}:{path}"], cwd=REPO)


def load_channel(name):
    if name == "dev":
        ref = "refs/remotes/origin/dev"
    elif re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", name):
        ref = "refs/tags/" + name
    else:
        raise ValueError(f"Unexpected channel or release tag: {name}")
    feed, history = channel(json.loads(read_ref(ref, "patches.json")),
                            read_ref(ref, "CHANGELOG.md").decode(), name)
    bundle = feed["download_url"].rsplit("/", 1)[1]
    digest = None
    legacy = False
    for row in read_ref(ref, "revanced/dist/SHA256SUMS").decode().splitlines():
        checksum, file = row.split()
        # Only these historical tags list an extra file. Never read or serve it.
        if not legacy and (
            (name == "v0.3.12" and row == ARCHIVE_ROW)
            or (name in {"v0.3.0", "v0.3.8"} and file == bundle.removesuffix(".rvp") + ".mpp")
        ):
            legacy = True
            continue
        if file != bundle or digest is not None:
            raise ValueError(f"Unexpected or duplicate distribution entry: {file}")
        digest = checksum
    if digest is None:
        raise ValueError(f"Missing bundle checksum for {name}")
    data = read_ref(ref, "revanced/dist/" + bundle)
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError(f"Mismatched checksum for {name}/{bundle}")
    if name == "dev":
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            if "classes.dex" not in archive.namelist() or not archive.read("classes.dex").startswith(b"dex\n"):
                raise ValueError("ReVanced Manager requires Android DEX")
    return feed, history, digest


def stable_channel(tag):
    if tag == "dev":
        raise ValueError("A release tag is required")
    return load_channel(tag)


def publish(release, target):
    if release["prerelease"] or release["draft"]:
        raise ValueError("Stable feeds require a published, non-prerelease release")
    tag = release["tag_name"]
    stable, releases, _ = stable_channel(tag)
    assets = {asset["name"] for asset in release["assets"]}
    if stable["download_url"].split("/")[-1] not in assets:
        raise ValueError(f"Missing ReVanced release asset for {tag}")
    dev, changes, _ = load_channel("dev")
    # Manager uses the host's history endpoint for both source URLs.
    by_version = {row["version"]: row for row in releases}
    by_version.update({row["version"]: row for row in changes})
    versions = sorted(by_version, key=lambda v: tuple(map(int, v.split("."))), reverse=True)
    outputs = {
        "patches.json": stable,
        "dev/patches.json": dev,
        "v5/patches/history": [by_version[v] for v in versions],
    }
    remove_retired_feeds(target)
    for path, data in outputs.items():
        dest = target / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"ReVanced stable {tag}, dev {dev['version']}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", type=Path, help="Pages staging directory")
    args = parser.parse_args()
    publish(json.load(sys.stdin), args.target)
