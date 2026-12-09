#!/usr/bin/env python3
"""Build a local Morphe Desktop patch for the AppCompat helper or its caller."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

SOURCE = Path(__file__).resolve().parent
sys.path.insert(0, str(SOURCE.parents[2]))
from build import TOOLS, download_tools

DESKTOP_SHA256 = "21f8c7a3f92a809d1d0f1927e6cd132eb3c0b5cc044341f55a3892ae90254628"


def build(desktop, platform, output, caller=False):
    if hashlib.sha256(desktop.read_bytes()).hexdigest() != DESKTOP_SHA256:
        raise ValueError("Expected the Morphe Desktop 2.6.3 all-JAR")
    download_tools()
    java = os.environ.get("MILLIE_JAVA", "java")
    compiler = [java, "-cp", str(TOOLS / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                "-no-stdlib", "-no-reflect", "-language-version", "2.1"]
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        patch = work / "patch.jar"
        helper = work / "helper.jar"
        subprocess.run([*compiler, "-jvm-target", "17", "-classpath", desktop,
                        "-d", patch, SOURCE / ("ConfigurationLocalesPatch.kt" if caller else "LocaleCallPatch.kt")], check=True)
        files = {"META-INF/MANIFEST.MF": (
            "Manifest-Version: 1.0\r\nName: KitKat Locale compatibility\r\n"
            "Version: 0.1.0\r\nPatcher-Version: 2.8.2\r\n\r\n"
        ).encode()}
        if not caller:
            subprocess.run([*compiler, "-jvm-target", "1.8", "-Xno-call-assertions",
                            "-Xno-receiver-assertions", "-Xno-param-assertions", "-classpath",
                            os.pathsep.join((str(desktop), str(platform))), "-d", helper,
                            SOURCE / "LanguageTags.kt"], check=True)
            subprocess.run([java, "-cp", TOOLS / "r8-8.13.17.jar", "com.android.tools.r8.D8",
                            "--min-api", "19", "--lib", platform, "--output", work, helper], check=True)
            files["locale-extension.dex"] = (work / "classes.dex").read_bytes()
        with zipfile.ZipFile(patch) as classes:
            for name in classes.namelist():
                if name != "META-INF/MANIFEST.MF":
                    files[name] = classes.read(name)
        with zipfile.ZipFile(output, "w") as bundle:
            for name, data in files.items():
                bundle.writestr(zipfile.ZipInfo(name), data, zipfile.ZIP_DEFLATED)
    print(f"{hashlib.sha256(output.read_bytes()).hexdigest()}  {output}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("desktop", type=Path, help="Official Morphe Desktop 2.6.3 all-JAR")
    parser.add_argument("platform", type=Path, help="Path to Android 35 android.jar")
    parser.add_argument("output", type=Path, help="Output .mpp path for Morphe Desktop")
    parser.add_argument("--caller", action="store_true", help="Build the configuration-locale caller patch")
    args = parser.parse_args()
    build(args.desktop, args.platform, args.output, args.caller)
