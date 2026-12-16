"""Assemble both Manager feeds from Git data without checking out or running dev code."""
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
from generate_site import REPO, channel


def read_ref(ref, path):
    return subprocess.check_output(["git", "show", f"{ref}:{path}"], cwd=REPO)


def load_channel(name):
    if name == "dev":
        ref = "refs/remotes/origin/dev"
    elif re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", name):
        ref = "refs/tags/" + name
    else:
        raise ValueError(f"Unexpected channel or release tag: {name}")
    feed, history, morphe = channel(json.loads(read_ref(ref, "patches.json")),
                            read_ref(ref, "CHANGELOG.md").decode(), name)
    bundle = feed["download_url"].rsplit("/", 1)[1]
    checksums = {}
    entries = read_ref(ref, "revanced/dist/SHA256SUMS").decode().splitlines()
    for row in entries:
        digest, file = row.split()
        if file not in (bundle, morphe["download_url"].rsplit("/", 1)[1]) or file in checksums:
            raise ValueError(f"Unexpected or duplicate distribution entry: {file}")
        data = read_ref(ref, "revanced/dist/" + file)
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f"Mismatched checksum for {name}/{file}")
        if file.endswith(".mpp") and name == "dev":
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                if not archive.read("classes.dex").startswith(b"dex\n"):
                    raise ValueError("Morphe Manager requires Android DEX")
        checksums[file] = digest
    if bundle not in checksums or (name == "dev" and len(checksums) != 2):
        raise ValueError(f"Missing bundle checksum for {name}")
    return feed, history, checksums, morphe


def stable_channel(tag):
    if tag == "dev":
        raise ValueError("A release tag is required")
    return load_channel(tag)


def publish(release, target):
    if release["prerelease"] or release["draft"]:
        raise ValueError("Stable feeds require a published, non-prerelease release")
    tag = release["tag_name"]
    stable, releases, checksums, morphe = stable_channel(tag)
    assets = {asset["name"] for asset in release["assets"]}
    if stable["download_url"].split("/")[-1] not in assets:
        raise ValueError(f"Missing ReVanced release asset for {tag}")
    dev, changes, _, dev_morphe = load_channel("dev")
    # Manager uses the host's history endpoint for both source URLs.
    by_version = {row["version"]: row for row in releases}
    by_version.update({row["version"]: row for row in changes})
    versions = sorted(by_version, key=lambda v: tuple(map(int, v.split("."))), reverse=True)
    outputs = {
        "patches.json": stable,
        "dev/patches.json": dev,
        "dev/patches-bundle.json": dev_morphe,
        "v5/patches/history": [by_version[v] for v in versions],
    }
    mpp = morphe["download_url"].split("/")[-1]
    if mpp in assets and mpp in checksums:
        outputs["patches-bundle.json"] = morphe
    else:
        (target / "patches-bundle.json").unlink(missing_ok=True)
    index = target / "index.html"
    if index.exists():
        html = index.read_text(encoding="utf-8")
        link = ('<p id="morphe-stable">Morphe Manager<br><a href="/patches-bundle.json">'
                '<code>https://millie.hegelty.me/patches-bundle.json</code></a></p>')
        if "patches-bundle.json" not in outputs:
            link = '<p id="morphe-stable">Morphe 정식 소스는 정식 릴리즈에 .mpp 파일이 포함되면 제공됩니다.</p>'
        index.write_text(re.sub(r'<p id="morphe-stable">.*?</p>', link, html), encoding="utf-8")
    for path, data in outputs.items():
        dest = target / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Stable {tag}, dev ReVanced {dev['version']}, Morphe {dev_morphe['version']}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", type=Path, help="Pages staging directory")
    args = parser.parse_args()
    publish(json.load(sys.stdin), args.target)
