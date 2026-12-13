#!/usr/bin/env python3
"""Assemble or check a local bundle ZIP against a specific Git commit."""
import argparse
from hashlib import sha256
from io import BytesIO
import os
from pathlib import Path
import posixpath
import re
import subprocess
from zipfile import BadZipFile, ZIP_STORED, ZipFile, ZipInfo

from build_bundles import HERE, STEM, WORK
import stock

ROOT = HERE.parents[3]
DOC = (HERE / "README.md").relative_to(ROOT).as_posix()
NAMES = sorted(f"{stem}.{ext}" for stem in (STEM, stock.STEM) for ext in ("mpp", "rvp"))
LIMIT = 32 * 1024 * 1024


def release_readme(revision):
    if not re.fullmatch(r"[0-9a-fA-F]{7,40}", revision):
        raise ValueError("Supply a full or abbreviated commit SHA")

    def git(*args):
        return subprocess.check_output(["git", *args], cwd=ROOT).decode("utf-8")

    commit = git("rev-parse", "--verify", f"{revision}^{{commit}}").strip()
    readme = git("show", f"{commit}:{DOC}").replace("revision=$(git rev-parse HEAD)", f"revision={commit}")

    def link(match):
        path = posixpath.normpath(posixpath.join(posixpath.dirname(DOC), match[1]))
        return f"](https://github.com/hegelty/millie-on-kitkat/blob/{commit}/{path})"

    return re.sub(r"\]\((?!https?://|#)([^)]+)\)", link, readme)


def shared_entries(bundle):
    """Compare actual patch data, excluding the two patchers' compiled adapters."""
    with ZipFile(BytesIO(bundle)) as archive:
        members = [info for info in archive.infolist()
                   if info.filename.startswith(("epub2143/", "META-INF/licenses/"))]
        names = {info.filename for info in members}
        if len(names) != len(members) or "epub2143/viewer.delta.gz" not in names:
            raise ValueError("Missing viewer or duplicate shared bundle entries")
        if sum(info.file_size for info in members) > LIMIT:
            raise ValueError("Oversized shared bundle entries")
        return {info.filename: sha256(archive.read(info)).digest() for info in members}


def contents(readme, read):
    # Trust the selected commit, never the bundled SHA256SUMS by itself.
    rows = re.findall(r"^\| `([^`]+\.(?:rvp|mpp))` \| `([a-f0-9]{64})` \|$", readme, re.M)
    if sorted(name for name, _ in rows) != NAMES:
        raise ValueError("Expected the four bundle checksums in the selected commit's README")
    expected = dict(rows)
    files = {}
    for name in NAMES:
        data = read(name)
        if sha256(data).hexdigest() != expected[name]:
            raise ValueError(f"Bundle differs from the selected commit: {name}")
        files[name] = data
    for stem in (STEM, stock.STEM):
        if shared_entries(files[f"{stem}.rvp"]) != shared_entries(files[f"{stem}.mpp"]):
            raise ValueError(f"Inconsistent ReVanced and Morphe patch data: {stem}")
    files["README.md"] = readme.encode("utf-8")
    files["SHA256SUMS"] = "".join(
        f"{sha256(data).hexdigest()}  {name}\n" for name, data in files.items()
    ).encode("ascii")
    return files


def encode(files):
    output = BytesIO()
    with ZipFile(output, "w") as archive:
        for name, data in files.items():
            info = ZipInfo(name)  # Fixed epoch, no compression or host timestamps.
            info.create_system = 3
            info.external_attr = 0o600 << 16
            archive.writestr(info, data)
    return output.getvalue()


def create(path, readme, bundles):
    data = encode(contents(readme, lambda name: (bundles / name).read_bytes()))
    with path.open("xb") as output:
        output.write(data)
    return sha256(data).hexdigest()


def verify(path, readme, extract=None):
    if path.stat().st_size > LIMIT:
        raise ValueError("Oversized bundle archive")
    data = path.read_bytes()
    with ZipFile(BytesIO(data)) as archive:
        if archive.namelist() != [*NAMES, "README.md", "SHA256SUMS"]:
            raise ValueError("Unexpected ZIP entries or order")
        if any(item.compress_type != ZIP_STORED or item.flag_bits or item.file_size != item.compress_size
               for item in archive.infolist()):
            raise ValueError("Expected plain uncompressed ZIP entries")
        if sum(item.file_size for item in archive.infolist()) > LIMIT:
            raise ValueError("Oversized ZIP entries")
        files = contents(readme, archive.read)
    # Also check the README, checksums, ZIP metadata and any trailing data.
    if encode(files) != data:
        raise ValueError("ZIP differs from the canonical archive for the selected commit")
    if extract:
        extract.mkdir(mode=0o700)
        for name, content in files.items():
            with (extract / name).open("xb") as dest:
                dest.write(content)
    return sha256(data).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["build", "verify"])
    parser.add_argument("archive", type=Path)
    parser.add_argument("--commit", required=True, help="Local Git commit SHA containing the bundle README")
    parser.add_argument("--bundles", type=Path, help="Input directory for build, default work/revanced/epub-bundle")
    parser.add_argument("--extract", type=Path, help="Extract to a new directory after successful verification")
    args = parser.parse_args()
    if args.action == "build" and args.extract or args.action == "verify" and args.bundles:
        parser.error("--bundles is for build and --extract is for verify")
    os.umask(0o077)
    try:
        readme = release_readme(args.commit)
        if args.action == "build":
            digest = create(args.archive, readme, args.bundles or WORK / "epub-bundle")
        else:
            digest = verify(args.archive, readme, args.extract)
    except (OSError, ValueError, BadZipFile, subprocess.CalledProcessError) as exc:
        parser.error(str(exc))
    print(f"{digest}  {args.archive}")


if __name__ == "__main__":
    main()
