"""Check the exact local JAR before using it as the classpath for a host tool."""
import argparse
import hashlib
import json
from pathlib import Path


JARS = {"arsc": "ARSCLib-1.4.0.jar", "cli": "revanced-cli-6.0.0-all.jar"}


def verify(name, path):
    path = path.resolve(strict=True)
    if any(c in str(path) for c in ":*\r\n") or not path.is_file():
        raise ValueError("Expected one JAR on the Java classpath")
    lock = Path(__file__).resolve().parents[2] / "tools.lock.json"
    expected = json.loads(lock.read_text(encoding="utf-8"))[JARS[name]]["sha256"]
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise ValueError(f"Tool checksum mismatch: {JARS[name]}")
    return path


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tool", choices=JARS)
    parser.add_argument("path", type=Path)
    args = parser.parse_args()
    print(verify(args.tool, args.path))
