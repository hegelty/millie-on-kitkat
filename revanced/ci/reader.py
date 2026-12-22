"""Apply the reader only. A signed output file alone does not imply patch success."""
from pathlib import Path
from tempfile import TemporaryDirectory
import hashlib
import json
import os
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
VERSION = "2.14.3.0"
VERIFY = ROOT / "experimental/kitkat2143/bundles/verify_output.py"
READER = "Millie KitKat reader experiment"
SUCCESS = f'"{READER}" succeeded'


def run_patch(cli, bundle, original, output, work):
    return subprocess.run([
        os.environ.get("MILLIE_JAVA", "java"), "-jar", cli, "patch", "-p", bundle,
        "--exclusive", "-e", READER, "-b", "--keystore", work / "run.keystore",
        "--purge", "-o", output, original,
    ], cwd=work, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def apply_reader(cli, bundle, original, output, *, published=False):
    if output.exists():
        raise ValueError(f"Refusing to replace {output}")
    expected = json.loads((ROOT / "compatibility.json").read_text())[VERSION]["sha256"]
    with original.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != expected:
            raise ValueError(f"Expected the official Millie {VERSION} APK")
    with TemporaryDirectory(dir=output.parent) as directory:
        work = Path(directory)
        candidate = work / "patched.apk"
        result = run_patch(cli, bundle, original, candidate, work)
        if result.returncode or SUCCESS not in result.stdout or not candidate.is_file():
            raise ValueError(f"2.14.3.0 reader application failed: {result.stdout}")
        # The local profile pins all expected files independently of the new RVP.
        # A previous release has its own hashes in its checksum-verified RVP.
        command = [sys.executable, VERIFY, original, candidate]
        if published:
            command.extend(["--published", bundle])
        subprocess.run(command, check=True)
        candidate.replace(output)


def check_rejection(cli, bundle, original):
    if not original.is_file():
        raise ValueError(f"Missing rejection fixture: {original}")
    with TemporaryDirectory() as directory:
        work = Path(directory)
        result = run_patch(cli, bundle, original, work / "rejected.apk", work)
        # CLI 6 can return zero even when the patch itself was rejected.
        errors = ("already updated", "incompatible with", "Unexpected DEX",
                  "Millie EPUB update failed", "Unexpected 2.14.3.0 primary DEX")
        if SUCCESS in result.stdout or not any(msg in result.stdout for msg in errors):
            raise ValueError(f"Expected reader rejection: {result.stdout}")
        print("Rejected unsupported or previously patched input", flush=True)
