#!/usr/bin/env bash
set -euo pipefail

sdk="${1:?Supply the expected emulator API level}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
platform="$ANDROID_HOME/platforms/android-35/android.jar"
javac --release 8 -cp "$platform" -d "$work" \
    revanced/runtime/EpubTouchCompat.java revanced/ci/TouchRuntimeTest.java
jar cf "$work/classes.jar" -C "$work" me -C "$work" TouchRuntimeTest.class
"$ANDROID_HOME/build-tools/35.0.0/d8" --lib "$platform" --min-api 19 \
    --output "$work/check.zip" "$work/classes.jar"

# app_process initializes framework natives used by Build.VERSION.
device_dir=/data/local/tmp/millie-touch-ci
adb shell mkdir -p "$device_dir"
adb push "$work/check.zip" "$device_dir/check.zip"
result=$(adb shell "CLASSPATH=$device_dir/check.zip app_process /system/bin TouchRuntimeTest $sdk")
echo "$result"
# Legacy adb shell does not reliably propagate guest command exit codes.
tr -d '\r' <<< "$result" | grep -Fx "Touch checks passed on API $sdk"
