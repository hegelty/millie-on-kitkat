#!/usr/bin/env python3
"""Build local 2.14.3.0 reader or EPUB update bundles."""
import argparse
import gzip
from hashlib import sha256
from io import BytesIO
import os
from pathlib import Path
import secrets
import struct
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[2]))
from build import CLI, TOOLS, WORK, download_tools, java, write_zip
from experimental.kitkat2143.compare_signing_payload import compare, payload
from experimental.kitkat2143.morphe.build_bundle import DESKTOP_SHA256

if __package__:
    from . import stock
else:
    import stock

PATCH = "Millie KitKat EPUB update"
STEM = "millie-eink-2.14.3-epub-update"
ENTRIES = {
    **stock.DELTAS,
    "classes2.dex": "runtime",
    "assets/kitkat-androidx.dex": "widgets",
    "res/3K.xml": "download",
    "res/VS.xml": "foldmark",
    "res/yA.xml": "close",
}
COLUMNS = "bd7eb54d8563eea3460aba4fa4289d40d5f9e3f9c27f972c630b697b1e3809f0"


def check_file(path, expected):
    with path.open("rb") as stream:
        digest = sha256()
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise ValueError(f"Unexpected input {path.name} (expected SHA-256 {expected})")


def make_delta(before, after, block=4):
    """Encode MDLT01 with unaligned matches so shifted JS and DEX stay in the input."""
    if not before or not after or max(len(before), len(after)) > stock.ENTRY_LIMIT:
        raise ValueError("Unexpected entry size")
    offsets = {before[i:i + block]: i for i in range(len(before) - block + 1)}
    data = bytearray(b"MDLT01") + sha256(before).digest() + sha256(after).digest()
    data += struct.pack(">II", len(before), len(after))
    cursor = start = literals = 0
    while cursor < len(after):
        offset = offsets.get(after[cursor:cursor + block])
        if offset is None:
            cursor += 1
            continue
        if start < cursor:
            data += struct.pack(">BI", 1, cursor - start) + after[start:cursor]
            literals += cursor - start
        end = cursor + block
        bound = min(len(after), cursor + len(before) - offset)
        while end < bound and before[offset + end - cursor] == after[end]:
            end += 1
        data += struct.pack(">BII", 0, offset, end - cursor)
        cursor = start = end
    if start < cursor:
        data += struct.pack(">BI", 1, cursor - start) + after[start:cursor]
        literals += cursor - start
    # Only the pinned, independently built AndroidX adapter can be mostly new.
    if literals > len(after) // 3 and sha256(after).hexdigest() != stock.EXPECTED.get("assets/kitkat-androidx.dex"):
        raise ValueError("Refusing a bulk replacement")
    print(f"{literals}/{len(after)} literal bytes")
    return gzip.compress(data + b"\xff", mtime=0)


def apply_delta(source, delta):
    """Replay a regular MDLT01 entry with the same bounds and hashes as Delta.kt."""
    if not source or len(source) > stock.ENTRY_LIMIT:
        raise ValueError("Unexpected entry size")
    with gzip.GzipFile(fileobj=BytesIO(delta)) as stream:
        def read(size):
            data = stream.read(size)
            if len(data) != size:
                raise ValueError("Truncated delta")
            return data

        if read(6) != b"MDLT01" or read(32) != sha256(source).digest():
            raise ValueError("Unexpected delta or already updated input")
        expected = read(32)
        before, after = struct.unpack(">II", read(8))
        if before != len(source) or not 1 <= after <= stock.ENTRY_LIMIT:
            raise ValueError("Unexpected delta sizes")
        result = bytearray()
        while (op := read(1)[0]) != 255:
            if op not in (0, 1):
                raise ValueError("Invalid delta operation")
            offset = int.from_bytes(read(4), "big") if op == 0 else 0
            size = int.from_bytes(read(4), "big")
            if not 0 < size <= after - len(result) or (op == 0 and offset + size > before):
                raise ValueError("Invalid delta range")
            result += source[offset:offset + size] if op == 0 else read(size)
        if stream.read(1) or len(result) != after or sha256(result).digest() != expected:
            raise ValueError("Invalid delta output")
        return bytes(result)


def apply_deltas(read, files, entries):
    """Stage the regular deltas in stock.DELTAS or ENTRIES before any writes."""
    inputs = stock.delta_inputs(read, entries)
    changes = {path: apply_delta(inputs[path], files[f"epub2143/{key}.delta.gz"])
               for path, key in entries.items()}
    try:
        existing = read(stock.INLINE)
    except KeyError:  # ZipFile.read, unlike a nullable patcher lookup.
        existing = None
    if existing is not None:
        raise ValueError("Unexpected inline viewer bridge in input")
    changes[stock.INLINE] = apply_delta(changes[stock.VIEWER], files["epub2143/inline.delta.gz"])
    return changes


def updates(base, target):
    check_file(base, COLUMNS)
    with ZipFile(base) as a, ZipFile(target) as b:
        names = payload(a)
        if len(names) != 1363 or stock.INLINE in names or stock.OPACITY in names or names | {stock.INLINE, stock.OPACITY} != payload(b):
            raise ValueError("Unexpected input layout")
        changed = {name for name in names if a.read(name) != b.read(name)}
        if changed != ENTRIES.keys() or any(sha256(b.read(name)).hexdigest() != stock.EXPECTED[name] for name in changed):
            raise ValueError(f"Unexpected change set: {sorted(changed)}")
        inputs = stock.delta_inputs(a.read, ENTRIES)
        files = {f"epub2143/{key}.delta.gz": make_delta(inputs[name], b.read(name), 12 if key == "viewer" else 4)
                 for name, key in ENTRIES.items()}
        files["epub2143/inline.delta.gz"] = stock.inline_delta(b, make_delta)
        opacity = b.read(stock.OPACITY)
        if sha256(opacity).hexdigest() != stock.EXPECTED[stock.OPACITY]:
            raise ValueError("Unexpected frame opacity library")
        files[f"epub2143/files/{stock.OPACITY}.bin"] = opacity
        return files


def compile_bundle(out, desktop, entries, *, profile, title, stem):
    patcher = desktop or CLI
    suffix = "mpp" if desktop else "rvp"
    bundle = out / f"{stem}.{suffix}"
    manifest = f"Manifest-Version: 1.0\r\nName: {title}\r\nVersion: 0.3.0\r\n"
    if desktop:
        manifest += "Patcher-Version: 2.8.2\r\n"
    files = {**entries, "META-INF/MANIFEST.MF": (manifest + "\r\n").encode()}
    with TemporaryDirectory(dir=out) as folder:
        tmp = Path(folder)
        classes = tmp / "classes"
        java("-cp", TOOLS / "*", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-no-reflect", "-jvm-target", "17",
             *(["-language-version", "2.1"] if desktop else ["-Xskip-prerelease-check"]),
             "-cp", patcher, "-d", classes, HERE / "Delta.kt", HERE / f"{profile}.kt",
             *([HERE.parents[2] / "src/main/kotlin/me/crema/patches/MillieCore.kt"] if profile == "Stock" else []),
             HERE / ("Morphe.kt" if desktop else "ReVanced.kt"))
        files.update({p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*") if p.is_file()})
        if not desktop:
            jvm = tmp / "patch.jar"
            write_zip(jvm, files)
            android = tmp / "android.zip"
            java("-cp", TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8", "--release",
                 "--min-api", "26", "--classpath", CLI, "--output", android, jvm)
            with ZipFile(android) as dex:
                files["classes.dex"] = dex.read("classes.dex")
        write_zip(bundle, files)
    return bundle


def verify_android(tools, apk, unsigned):
    """Morphe 2.6.3's default signature lacks the JAR signature needed on API 19."""
    if unsigned:
        tmp = apk.parent
        keystore = tmp / "ephemeral.p12"
        aligned = tmp / "aligned.apk"
        env = dict(os.environ, MILLIE_TEST_PASSWORD=secrets.token_hex(24))
        subprocess.run(["keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", keystore,
                        "-alias", "test", "-keyalg", "RSA", "-keysize", "2048", "-validity", "1",
                        "-dname", "CN=Local test", "-storepass:env", "MILLIE_TEST_PASSWORD"],
                       check=True, env=env, stdin=subprocess.DEVNULL)
        subprocess.run([tools / "zipalign", "4", apk, aligned], check=True)
        apk = tmp / "signed.apk"
        subprocess.run([tools / "apksigner", "sign", "--ks", keystore, "--ks-pass", "env:MILLIE_TEST_PASSWORD",
                        "--min-sdk-version", "19", "--v1-signing-enabled", "true", "--v4-signing-enabled", "false",
                        "--out", apk, aligned], check=True, env=env)
    subprocess.run([tools / "zipalign", "-c", "4", apk], check=True)
    subprocess.run([tools / "apksigner", "verify", "--min-sdk-version", "19", apk],
                   check=True, stdout=subprocess.DEVNULL)
    print("API 19 signature and ZIP alignment verified", flush=True)
    return apk


def test_bundle(bundle, desktop, base, target, title, tools):
    with TemporaryDirectory(dir=bundle.parent) as folder:
        tmp = Path(folder)
        result = tmp / "patched.apk"
        command = [os.environ.get("MILLIE_JAVA", "java"), "-jar", desktop or CLI,
                   "patch", "-p", bundle, "--exclusive", "-e", title]
        command.extend(["--unsigned", "--save-original=OFF"] if desktop else
                       ["-b", "--keystore", tmp / "test.keystore", "--purge"])
        applied = subprocess.run([*command, "-o", result, base], cwd=tmp,
                                 stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        success = (f"Applied: {title}" if desktop else f'"{title}" succeeded').encode()
        if applied.returncode or success not in applied.stdout:
            raise ValueError(f"Application failed: {applied.stdout.decode(errors='replace')}")
        if tools:
            result = verify_android(tools, result, bool(desktop))
        print(f"{bundle.suffix}: {compare(target, result)} identical non-signature entries", flush=True)
        retry = tmp / "reapplied.apk"
        rejected = subprocess.run([*command, "-o", retry, result], cwd=tmp,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        # CLI 6 can sign and save an APK after a patch failure. Never publish
        # temporary outputs, even when its process returns a success status.
        if success in rejected.stdout or b"already updated" not in rejected.stdout or (desktop and retry.exists()):
            raise ValueError(f"Reapplication check failed: {rejected.stdout.decode(errors='replace')}")
        print(f"{bundle.suffix}: reapplication rejected", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path, help="Local columns APK or, with --stock, the official APK")
    parser.add_argument("target", type=Path, help="Integrated reader build")
    parser.add_argument("--stock", action="store_true", help="Build the standalone reader profile for the official APK")
    parser.add_argument("--out", type=Path, default=WORK / "epub-bundle")
    parser.add_argument("--morphe", type=Path, help="Also build MPP using the Morphe Desktop 2.6.3 JAR")
    parser.add_argument("--test", action="store_true", help="Patch, compare every entry, and reject reapplication")
    parser.add_argument("--android-tools", type=Path, help="Run --test including zipalign and API 19 signature checks")
    args = parser.parse_args()
    os.umask(0o077)
    out = args.out.resolve()
    base, target = args.base.resolve(), args.target.resolve()
    if args.stock:
        check_file(base, stock.ORIGINAL)
        entries = stock.entries(base, target, make_delta)
        profile, title, stem = "Stock", stock.TITLE, stock.STEM
    else:
        entries = updates(base, target)
        profile, title, stem = "EpubUpdate", PATCH, STEM
    patchers = [None]
    if args.morphe:
        check_file(args.morphe, DESKTOP_SHA256)
        patchers.append(args.morphe.resolve())
    download_tools()
    out.mkdir(exist_ok=True, parents=True)
    with TemporaryDirectory(dir=out) as folder:
        staged = []
        for desktop in patchers:
            bundle = compile_bundle(Path(folder), desktop, entries, profile=profile, title=title, stem=stem)
            if args.test or args.android_tools:
                test_bundle(bundle, desktop, base, target, title, args.android_tools)
            staged.append(bundle)
        for candidate in staged:
            bundle = candidate.replace(out / candidate.name)
            print(f"{sha256(bundle.read_bytes()).hexdigest()}  {bundle}", flush=True)


if __name__ == "__main__":
    main()
