#!/usr/bin/env python3
"""Generate GitHub Pages JSON endpoints consumed by ReVanced Manager."""
import argparse
from datetime import datetime
import json
from pathlib import Path
import re
from urllib.parse import urljoin

REPO = Path(__file__).resolve().parent.parent
PROJECT = "github.com/hegelty/millie-on-kitkat"
BLOB_ROOT = f"https://{PROJECT}/blob/"


def parse_history(markdown, ref="dev"):
    headings = list(re.finditer(r"^## (\d+\.\d+\.\d+) \((\d{4}-\d{2}-\d{2})\)[ \t]*$", markdown, re.M))
    history = []
    for index, heading in enumerate(headings):
        version, date = heading.groups()
        created_at = datetime.strptime(date, "%Y-%m-%d").isoformat()
        end = headings[index + 1].start() if index + 1 < len(headings) else len(markdown)
        body = markdown[heading.end():end].strip()
        # Manager renders Markdown outside the repository, so relative links need a base URL.
        body = re.sub(r"\]\(([^)]+)\)", lambda match: "](" + urljoin(BLOB_ROOT + ref + "/", match[1]) + ")", body)
        if not body:
            raise ValueError(f"Empty changelog for {version}")
        history.append({"version": version, "created_at": created_at, "description": body})
    versions = [tuple(map(int, item["version"].split("."))) for item in history]
    if not history or versions != sorted(set(versions), reverse=True):
        raise ValueError("Changelog versions must be unique and newest first")
    return history


def channel(metadata, changelog, ref, version=None):
    history = parse_history(changelog, ref)
    latest = history[0]
    if latest["version"] != metadata["version"] or (version and version != metadata["version"]):
        raise ValueError("Bundle, feed and latest changelog versions must match")
    if latest["created_at"][:10] != metadata["created_at"][:10]:
        raise ValueError("Feed and latest changelog dates must match")
    bundle = f"millie-eink-patches-{latest['version']}.rvp"
    if ref == "dev":
        url = f"https://raw.githubusercontent.com/hegelty/millie-on-kitkat/dev/revanced/dist/{bundle}"
    elif ref == "v" + latest["version"]:
        url = f"https://{PROJECT}/releases/download/{ref}/{bundle}"
    else:
        raise ValueError("The release tag must match the bundle version")
    feed = dict(metadata, description=latest["description"], download_url=url)
    override = feed.pop("morphe", None)
    return feed, history, morphe_feed(feed, override)


def morphe_feed(feed, override=None):
    # Build the URL ourselves even when dev updates only the Morphe bundle.
    if override is None:
        return dict(feed, download_url=feed["download_url"].removesuffix(".rvp") + ".mpp")
    if (set(override) != {"version", "created_at", "description"}
            or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", override["version"])):
        raise ValueError("Invalid Morphe metadata")
    datetime.fromisoformat(override["created_at"])
    base = feed["download_url"].rsplit("/", 1)[0]
    return dict(override, download_url=f"{base}/millie-eink-patches-{override['version']}.mpp")


def generate(repo=REPO, version=None, check=False):
    # A local development build must never promote itself to stable.
    feed, history, morphe = channel(json.loads((repo / "patches.json").read_text(encoding="utf-8")),
                            (repo / "CHANGELOG.md").read_text(encoding="utf-8"), "dev", version)
    outputs = {"docs/dev/patches.json": feed, "docs/dev/patches-bundle.json": morphe,
               "docs/v5/patches/history": history}
    for name, data in outputs.items():
        path = repo / name
        content = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
        if check:
            if not path.exists() or path.read_text(encoding="utf-8") != content:
                raise ValueError(f"Stale site data: {name}. Run python3 revanced/generate_site.py")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
    print(f"{'Checked' if check else 'Generated'} Pages feed and {len(history)} changelog entries")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Fail if committed Pages data is stale")
    args = parser.parse_args()
    generate(check=args.check)
