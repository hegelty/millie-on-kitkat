#!/usr/bin/env bash
# Run only on the API 19 disposable CI emulator, with the verified official 2.2 APK.
set -euo pipefail
original="${1:?Supply the 2.2.0.0 original APK}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cli=work/revanced/tools/revanced-cli-6.0.0-all.jar
bundle=work/revanced/millie-eink-dalvik-2.2-preview.1.rvp
python3 revanced/experimental/dalvik22/build_preview.py
java -jar "$cli" patch "$original" -p "$bundle" -b --exclusive -e "Millie e-ink 2.2 Dalvik" \
    --keystore "$work/ci.keystore" -t "$work/patch" -o "$work/test.apk"
python3 revanced/experimental/dalvik22/check_preview.py "$original" "$work/test.apk" "$work/dex.jar"
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
"$tools/apksigner" verify --min-sdk-version 19 "$work/test.apk"
javac --release 8 -d "$work" revanced/src/test/java/Dalvik22RuntimeTest.java
"$tools/d8" --min-api 19 --lib "$platform" --output "$work/test.jar" "$work/Dalvik22RuntimeTest.class"
remote=/data/local/tmp/millie-preview-ci
adb shell mkdir -p "$remote"
adb push "$work/test.jar" "$work/dex.jar" "$remote/"
adb shell "CLASSPATH=$remote/test.jar:$remote/dex.jar app_process /system/bin Dalvik22RuntimeTest" \
    | tr -d '\r' | grep -Fx 'Dalvik 2.2 helper checks passed'
