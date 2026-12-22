#!/usr/bin/env python3
"""Build only the experimental Millie 2.2 coroutine backport for CLI and Manager."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1]))
from build import CLI, COMPILER, TOOLS, WORK, download_tools, java, write_zip


def main():
    download_tools()
    bundle = WORK / "millie-eink-dalvik-2.2-preview.1.rvp"
    with TemporaryDirectory(dir=WORK) as folder:
        tmp = Path(folder)
        classes = tmp / "classes"
        java("-cp", COMPILER, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-Xskip-prerelease-check", "-no-stdlib", "-no-reflect", "-jvm-target", "17",
             "-cp", CLI, "-d", classes, HERE / "Millie22DalvikPatch.kt")
        entries = {p.relative_to(classes).as_posix(): p.read_bytes()
                   for p in classes.rglob("*") if p.is_file()}
        entries["META-INF/MANIFEST.MF"] = (
            b"Manifest-Version: 1.0\r\nName: Millie e-ink Dalvik preview\r\n"
            b"Version: 0.1.0\r\n\r\n"
        )
        jvm = tmp / "patch.jar"
        write_zip(jvm, entries)
        android = tmp / "android.zip"
        java("-cp", TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8", "--release",
             "--min-api", "26", "--classpath", CLI, "--output", android, jvm)
        with ZipFile(android) as archive:
            entries["classes.dex"] = archive.read("classes.dex")
        write_zip(bundle, entries)
    java("-jar", CLI, "list-patches", "-p", bundle, "-b")
    print(bundle)


if __name__ == "__main__":
    main()
