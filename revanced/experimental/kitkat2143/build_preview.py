#!/usr/bin/env python3
"""Build the local 2.14.3.0 experiment from the output of native/build.sh."""
import argparse
import hashlib
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1]))
from build import CLI, COMPILER, TOOLS, WORK, download_tools, java, write_zip

NATIVE_FILES = {
    "libsqlcipher.so": ("kitkat2143/libsqlcipher.so", "76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f"),
    "SQLCipher-LICENSE.md": ("META-INF/licenses/SQLCipher-LICENSE.md", "09e4af560ce2e3c9c2aa6b564e35947b03db7d1ae345f22a32793ed46542cc14"),
    "OpenSSL-LICENSE": ("META-INF/licenses/OpenSSL-LICENSE", "c32913b33252e71190af2066f08115c69bc9fddadf3bf29296e20c835389841c"),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("native_dir", type=Path, help="Directory with the API 19 library and both license files")
    parser.add_argument("--appcompat-dex", type=Path, help="Build the separate primary DEX experiment with the pinned API 19 AppCompat DEX")
    args = parser.parse_args()
    entries = {}
    for filename, (entry, digest) in NATIVE_FILES.items():
        data = (args.native_dir / filename).read_bytes()
        if hashlib.sha256(data).hexdigest() != digest:
            parser.error(f"Unexpected file contents: {filename}. Use the output of native/build.sh.")
        entries[entry] = data
    entries["META-INF/licenses/NOTICE"] = (
        b"SQLCipher 4.6.1, Copyright (c) Zetetic LLC. See SQLCipher-LICENSE.md.\n"
        b"This product includes software developed by the OpenSSL Project for use in the OpenSSL Toolkit "
        b"(http://www.openssl.org/).\n"
        b"This product includes cryptographic software written by Eric Young (eay@cryptsoft.com).\n"
        b"This product includes software written by Tim Hudson (tjh@cryptsoft.com).\n"
        b"OpenSSL 1.1.1w. See OpenSSL-LICENSE.\n"
    )
    entries["META-INF/MANIFEST.MF"] = (
        b"Manifest-Version: 1.0\r\nName: Millie e-ink 2.14.3 KitKat experiment\r\nVersion: 0.1.0\r\n\r\n"
    )
    download_tools()
    bundle = WORK / "millie-eink-2.14.3-kitkat-experiment.1.rvp"
    sources = [HERE / "Millie2143KitKatPatch.kt"]
    if args.appcompat_dex:
        dex_bytes = args.appcompat_dex.read_bytes()
        if hashlib.sha256(dex_bytes).hexdigest() != "59d10db4423ef6b5cbc6ca338415699254a7af8827d510c415bbdba87fc439a4":
            parser.error("Expected the API 19 D8 build of the AppCompat 1.7.1 classes.jar")
        entries["kitkat2143/appcompat19.bin"] = dex_bytes
        entries["META-INF/licenses/AppCompat-LICENSE"] = (HERE.parents[1] / "licenses/Conscrypt-LICENSE").read_bytes()
        entries["META-INF/licenses/NOTICE"] += b"AndroidX AppCompat 1.7.1, The Android Open Source Project, Apache License 2.0.\n"
        sources.append(HERE / "PrimaryAppCompatPatch.kt")
        bundle = WORK / "millie-eink-2.14.3-primary-appcompat-experiment.1.rvp"
    with TemporaryDirectory(dir=WORK) as folder:
        tmp = Path(folder)
        classes = tmp / "classes"
        java("-cp", COMPILER, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-Xskip-prerelease-check", "-no-stdlib", "-no-reflect", "-jvm-target", "17",
             "-cp", CLI, "-d", classes, *sources)
        entries.update({p.relative_to(classes).as_posix(): p.read_bytes()
                        for p in classes.rglob("*") if p.is_file()})
        jvm = tmp / "patch.jar"
        write_zip(jvm, entries)
        android = tmp / "android.zip"
        java("-cp", TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8", "--release",
             "--min-api", "26", "--classpath", CLI, "--output", android, jvm)
        with ZipFile(android) as dex:
            entries["classes.dex"] = dex.read("classes.dex")
        write_zip(bundle, entries)
    java("-jar", CLI, "list-patches", "-p", bundle, "-b")
    print(bundle)


if __name__ == "__main__":
    main()
