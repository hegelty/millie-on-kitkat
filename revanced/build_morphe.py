#!/usr/bin/env python3
"""Build the Millie e-ink Morphe Desktop and Manager patch bundle from pinned inputs."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

import build

ROOT = Path(__file__).resolve().parent
VERSION = build.MORPHE_VERSION
READER = ROOT / "experimental/kitkat2143/bundles"
READER_DIGEST = "b236d5ca6a4ffea50382c454329594c6b84ae01c2e058712c31a70058d354125"
DESKTOP = build.TOOLS / "morphe-desktop-2.6.3-all.jar"
SOURCES = (
    READER / "Delta.kt", READER / "Stock.kt", READER / "Morphe.kt",
    ROOT / "src/main/kotlin/me/crema/patches/MillieCore.kt",
    ROOT / "morphe/src/main/kotlin/me/crema/patches/MorpheMillie.kt",
)


def java(*args):
    executable = os.environ.get("MILLIE_JAVA") or shutil.which("java")
    if not executable:
        raise RuntimeError("JDK 17+ is required. Add java to PATH or set MILLIE_JAVA to its executable.")
    subprocess.run([executable] + list(map(str, args)), check=True)


def reader_entries(bundle):
    # Reuse only pinned reader data and notices. Both patch entry points
    # and classes.dex are always compiled from this checkout.
    entries = {}
    digest = hashlib.sha256()
    with zipfile.ZipFile(bundle) as archive:
        for name in sorted(archive.namelist()):
            if name.startswith(("epub2143/", "META-INF/licenses/")):
                entries[name] = archive.read(name)
                digest.update(name.encode() + b"\0" + hashlib.sha256(entries[name]).digest())
    if digest.hexdigest() != READER_DIGEST:
        raise ValueError("Unexpected 2.14.3.0 reader payload or licenses")
    return entries


def payload_entries():
    payloads = ROOT / "payloads"
    entries = {}
    current = payloads / "2.4.0.0"
    for path in [payloads / "conscrypt.sha256", *current.iterdir()]:
        if path.is_file():
            entries["millie/" + path.relative_to(payloads).as_posix()] = path.read_bytes()
    with zipfile.ZipFile(build.TOOLS / "conscrypt-android-2.5.2.aar") as aar:
        native = aar.read("jni/armeabi-v7a/libconscrypt_jni.so")
    expected = (payloads / "conscrypt.sha256").read_text().strip()
    if hashlib.sha256(native).hexdigest() != expected:
        raise ValueError("Unexpected Conscrypt JNI payload")
    entries["millie/libconscrypt_jni.so"] = native
    for path in (ROOT / "licenses").iterdir():
        entries["META-INF/licenses/" + path.name] = path.read_bytes()
    return entries


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    output = ROOT / "dist" / f"millie-eink-patches-{VERSION}.mpp"
    parser.add_argument("--reader-bundle", type=Path, default=output,
                        help="Pinned reader-experiment MPP or existing combined bundle")
    args = parser.parse_args()
    entries = reader_entries(args.reader_bundle)
    build.download_tools()
    entries.update(payload_entries())
    if not DESKTOP.exists():
        raise RuntimeError(f"Missing pinned Morphe Desktop JAR: {DESKTOP}")
    metadata = json.loads((ROOT / "tools.lock.json").read_text())
    expected = metadata[DESKTOP.name]["sha256"]
    if hashlib.sha256(DESKTOP.read_bytes()).hexdigest() != expected:
        raise ValueError("Unexpected Morphe Desktop JAR")
    with tempfile.TemporaryDirectory(dir=build.WORK) as folder:
        classes = Path(folder) / "classes"
        java(
            "-cp", str(build.TOOLS / "*"),
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-no-reflect", "-language-version", "2.1", "-jvm-target", "17",
            "-classpath", str(DESKTOP), "-d", str(classes), *map(str, SOURCES),
        )
        entries.update({
            path.relative_to(classes).as_posix(): path.read_bytes()
            for path in classes.rglob("*") if path.is_file()
        })
        entries["META-INF/MANIFEST.MF"] = (
            "Manifest-Version: 1.0\r\nName: Millie e-ink patches\r\n"
            "Description: Millie e-ink 2.4.0.0 and experimental 2.14.3.0\r\n"
            f"Version: {VERSION}\r\nPatcher-Version: 2.8.2\r\n\r\n"
        ).encode()
        # Desktop loads the JVM classes. Android Manager loads the same
        # patch entry points from DEX, with the patcher supplied by the host.
        jvm = Path(folder) / "patches.jar"
        android = Path(folder) / "android.zip"
        build.write_zip(jvm, entries)
        java("-cp", build.TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8",
             "--release", "--min-api", "26", "--classpath", DESKTOP, "--output", android, jvm)
        with zipfile.ZipFile(android) as archive:
            entries.update({name: archive.read(name) for name in archive.namelist()
                            if name.endswith(".dex")})
        if not entries.get("classes.dex"):
            raise ValueError("Missing Android patch entry points")
        output.parent.mkdir(exist_ok=True)
        staged = Path(folder) / output.name
        build.write_zip(staged, entries)
        staged.replace(output)
    build.write_checksums(output.parent)
    print(f"{hashlib.sha256(output.read_bytes()).hexdigest()}  {output}")


if __name__ == "__main__":
    main()
