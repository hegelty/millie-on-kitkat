#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK root}"
serial=${1:?Supply the API 19 or API 24 emulator serial}
adb=(adb -s "$serial")
src=$(cd "$(dirname "$0")" && pwd)
platform="$ANDROID_HOME/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/35.0.0"
pkg=me.hegelty.fixtures.keystore
[[ "$("${adb[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
api=$("${adb[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
[[ $api == 19 || $api == 24 ]]
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/classes" "$work/dex"
javac --release 8 -cp "$platform" -d "$work/classes" "$src/"*.java
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$work/classes.jar"
"$tools/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -o "$work/raw.apk"
zip -q -j "$work/raw.apk" "$work/dex/classes.dex"
"$tools/zipalign" -f 4 "$work/raw.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/control.p12" -storepass android -alias fixture \
    -keyalg RSA -keysize 2048 -validity 30 -dname "CN=KitKat RSA control" -noprompt
"$tools/apksigner" sign --ks "$work/control.p12" --ks-pass pass:android \
    --out "$work/control.apk" "$work/aligned.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$work/control.apk"
if [[ "$("${adb[@]}" shell pm path "$pkg")" == *package:* ]]; then
    "${adb[@]}" uninstall "$pkg"
fi
"${adb[@]}" install --no-streaming "$work/control.apk"
phases=(lazy)
if [[ $api == 19 ]]; then phases=(create reopen lazy); fi
for phase in "${phases[@]}"; do
    probe=KeyStoreProbe
    if [[ $phase == lazy ]]; then probe=LazyKeyProbe; fi
    if [[ $phase == reopen ]]; then "${adb[@]}" shell am force-stop "$pkg"; fi
    result=$("${adb[@]}" shell am instrument -w -e phase "$phase" "$pkg/.$probe" | tr -d '\r')
    printf '%s\n' "$result"
    grep -Fxq "INSTRUMENTATION_RESULT: phase=$phase" <<< "$result"
    grep -Fxq 'INSTRUMENTATION_CODE: -1' <<< "$result"
done
