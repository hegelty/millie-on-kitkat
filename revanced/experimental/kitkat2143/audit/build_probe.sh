#!/usr/bin/env bash
# Compile a separate instrumentation APK, signed with the test install's key.
set -euo pipefail
if [[ $# != 4 ]]; then
    echo "usage: build_probe.sh ANDROID_JAR TEST_KEYSTORE PASSWORD_FILE OUTPUT_APK" >&2
    exit 2
fi
src=$(cd "$(dirname "$0")" && pwd)
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
mkdir "$temp/classes"
javac --release 8 -cp "$1" -d "$temp/classes" "$src/Probe.java"
jar cf "$temp/test.jar" -C "$temp/classes" .
d8 --min-api 19 --lib "$1" --output "$temp" "$temp/test.jar"
aapt package -f -M "$src/AndroidManifest.xml" -I "$1" -F "$temp/raw.apk"
zip -qj "$temp/raw.apk" "$temp/classes.dex"
zipalign -f 4 "$temp/raw.apk" "$temp/aligned.apk"
apksigner sign --ks "$2" --ks-pass "file:$3" --min-sdk-version 19 --v1-signing-enabled true \
    --v4-signing-enabled false --out "$4" "$temp/aligned.apk"
