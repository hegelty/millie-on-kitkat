#!/usr/bin/env python3
"""Build the local ReVanced 2.3.0.0 KitKat TLS experiment with Android SDK 19."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT))
from build import CLI, COMPILER, TOOLS, WORK, download_tools, java, write_zip

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("android_jar", type=Path, help="SDK Platform 19 revision 4 android.jar")
    parser.add_argument("build_tools", type=Path, help="SDK Build Tools 35.0.0 directory")
    args = parser.parse_args()
    platform = args.android_jar.resolve()
    d8 = args.build_tools.resolve() / "d8"
    if hashlib.sha256(platform.read_bytes()).hexdigest() != "4032a201eeb1d0430c7d9f1075151dd280427de5ca9e36f734f464ab605cb690":
        parser.error("Expected the original SDK Platform 19 r4 android.jar")
    download_tools()
    archive = WORK / "millie-eink-2.3-kitkat-tls-experiment.1.rvp"
    with TemporaryDirectory(dir=WORK) as directory:
        temp = Path(directory)
        runtime, dex, host = (temp / sub for sub in ("runtime", "dex", "host"))
        for folder in (runtime, dex, host):
            folder.mkdir()
        with ZipFile(TOOLS / "conscrypt-android-2.5.2.aar") as aar:
            native = aar.read("jni/armeabi-v7a/libconscrypt_jni.so")
            conscrypt = temp / "conscrypt.jar"
            conscrypt.write_bytes(aar.read("classes.jar"))
        subprocess.run(["javac", "-source", "8", "-target", "8", "-bootclasspath", platform,
                        "-cp", conscrypt, "-d", runtime, HERE / "TlsProvider.java"], check=True)
        subprocess.run([d8, "--min-api", "19", "--lib", platform, "--output", dex,
                        runtime / "me/hegelty/kitkattls/TlsProvider.class", conscrypt], check=True)
        extension = (dex / "classes.dex").read_bytes()
        if hashlib.sha256(extension).hexdigest() != "f6926aac9b245e61c06c607a577ecea83548cf2b009785fc1e7c4d870a2a384c":
            parser.error("Unexpected runtime DEX. Use javac 11 and SDK Build Tools 35.0.0.")
        subprocess.run(["javac", "--release", "8", "-cp", CLI, "-d", host, HERE / "PrimaryDex.java"], check=True)
        java("-cp", COMPILER, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-Xskip-prerelease-check", "-no-stdlib", "-no-reflect", "-jvm-target", "17",
             "-cp", os.pathsep.join(map(str, [CLI, host])), "-d", host, HERE / "Tls23Patch.kt")
        entries = {p.relative_to(host).as_posix():p.read_bytes() for p in host.rglob("*") if p.is_file()}
        entries.update({
            "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\nName: Millie e-ink 2.3 KitKat TLS experiment\r\nVersion: 0.1.0\r\n\r\n",
            "tls23/provider.delta": (HERE / "provider.delta").read_bytes(),
            "tls23/provider.dex": extension,
            "tls23/libconscrypt_jni.so": native,
        })
        for p in (ROOT / "licenses").glob("Conscrypt-*"):
            entries[f"META-INF/licenses/{p.name}"] = p.read_bytes()
        jvm = temp / "patch.jar"
        write_zip(jvm, {name: data for name, data in entries.items() if name.endswith(".class")})
        android = temp / "patch-dex.zip"
        java("-cp", TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8", "--release", "--min-api", "26",
             "--classpath", CLI, "--output", android, jvm)
        with ZipFile(android) as dx:
            entries["classes.dex"] = dx.read("classes.dex")
        write_zip(archive, entries)
    java("-jar", CLI, "list-patches", "-p", archive, "-b")
    print(archive, hashlib.sha256(archive.read_bytes()).hexdigest())

if __name__ == "__main__":
    main()
