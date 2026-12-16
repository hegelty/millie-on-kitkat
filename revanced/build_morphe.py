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
VERSION = "0.3.0"
DESKTOP = build.TOOLS / "morphe-desktop-2.6.3-all.jar"
SOURCES = (
    ROOT / "src/main/kotlin/me/crema/patches/MillieCore.kt",
    ROOT / "morphe/src/main/kotlin/me/crema/patches/MorpheMillie.kt",
)


def java(*args):
    executable = os.environ.get("MILLIE_JAVA") or shutil.which("java")
    if not executable:
        raise RuntimeError("JDK 17+ is required. Add java to PATH or set MILLIE_JAVA to its executable.")
    subprocess.run([executable] + list(map(str, args)), check=True)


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
    parser.parse_args()
    build.download_tools()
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
        entries = payload_entries()
        entries.update({
            path.relative_to(classes).as_posix(): path.read_bytes()
            for path in classes.rglob("*") if path.is_file()
        })
        entries["META-INF/MANIFEST.MF"] = (
            "Manifest-Version: 1.0\\r\\nName: Millie e-ink patches\\r\\n"
            "Description: KitKat TLS and EPUB touch for Millie e-ink 2.4.0.0\\r\\n"
            f"Version: {VERSION}\\r\\nPatcher-Version: 2.8.2\\r\\n\\r\\n"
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
        output = ROOT / "dist" / f"millie-eink-patches-{VERSION}.mpp"
        output.parent.mkdir(exist_ok=True)
        build.write_zip(output, entries)
    revanced = output.parent / f"millie-eink-patches-{VERSION}.rvp"
    outputs = [revanced, output] if revanced.exists() else [output]
    (output.parent / "SHA256SUMS").write_text("".join(
        f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n"
        for path in outputs
    ))
    print(f"{hashlib.sha256(output.read_bytes()).hexdigest()}  {output}")


if __name__ == "__main__":
    main()
