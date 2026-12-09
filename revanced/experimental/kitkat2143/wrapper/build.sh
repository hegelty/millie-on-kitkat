#!/bin/bash
set -euo pipefail
if [ "$#" -ne 6 ] && [ "$#" -ne 7 ]; then
  echo "usage: build.sh INPUT_APK ANDROID_JAR BUILD_TOOLS MORPHE_JAR WORK_DIR OUTPUT_APK [LAUNCH_ACTIVITY_JAVA]" >&2
  exit 2
fi
src=$(cd "$(dirname "$0")" && pwd)
apk=$(realpath "$1")
platform=$(realpath "$2")
tools=$(realpath "$3")
morphe=$(realpath "$4")
mkdir -p "$5"
work=$(realpath "$5")
dest=$(realpath -m "$6")
if [ "$dest" = "$apk" ]; then
  echo "Choose a separate APK output path" >&2
  exit 2
fi
echo "91ff79db47300926c8e6c3777e24912d38c655f449867a4963941f5f22899400  $apk" | sha256sum -c -
echo "21f8c7a3f92a809d1d0f1927e6cd132eb3c0b5cc044341f55a3892ae90254628  $morphe" | sha256sum -c -
mkdir -p "$work"/{host,android,dex}
javac --release 11 -cp "$morphe" -d "$work/host" "$src/MoveLauncher.java"
unzip -p "$apk" AndroidManifest.xml > "$work/original.xml"
java -cp "$morphe:$work/host" MoveLauncher "$work/original.xml" "$work/wrapper.xml"
javac --release 8 -cp "$platform" -d "$work/android" "${7:-$src/LaunchActivity.java}"
"$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$work/android/me/hegelty/kitkatwrapper/LaunchActivity.class"
python3 "$src/repack.py" "$apk" "$work/unsigned.apk" "$work/wrapper.xml" "$work/dex/classes.dex"
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
if [ ! -f "$work/debug.p12" ]; then
  keytool -genkeypair -storetype PKCS12 -keystore "$work/debug.p12" -alias localtest -keyalg RSA -keysize 2048 -validity 365 -dname "CN=Local test" -storepass android -keypass android
fi
"$tools/apksigner" sign --ks "$work/debug.p12" --ks-pass pass:android --v4-signing-enabled false --out "$dest" "$work/aligned.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$dest"
sha256sum "$dest"
