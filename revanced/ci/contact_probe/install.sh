#!/usr/bin/env bash
# Build and install the standalone UI observer on a disposable test emulator.
set -euo pipefail
serial="${1:?Supply the test emulator serial}"
adb=(adb -s "$serial")
if [[ "$("${adb[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]]; then
    echo "The login observer requires a test emulator" >&2
    exit 1
fi
src=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir "$work/classes" "$work/dex"
javac --release 8 -cp "$platform" -d "$work/classes" "$src/LoginProbe.java"
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$work/classes.jar"
"$tools/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -o "$work/observer.apk"
zip -q -j "$work/observer.apk" "$work/dex/classes.dex"
"$tools/zipalign" -f 4 "$work/observer.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/test.jks" -storetype JKS -storepass testing123 \
    -keypass testing123 -alias observer -keyalg RSA -keysize 2048 -validity 2 \
    -dname "CN=Disposable UI Observer" -noprompt
"$tools/apksigner" sign --ks "$work/test.jks" --ks-pass pass:testing123 \
    --key-pass pass:testing123 --out "$work/signed.apk" "$work/aligned.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$work/signed.apk"
# A rerun signs with a new disposable key. Clear only our observer package.
if "${adb[@]}" shell pm path me.crema.releaseprobe | grep -q '^package:'; then
    "${adb[@]}" uninstall me.crema.releaseprobe
fi
"${adb[@]}" install --no-streaming "$work/signed.apk"
