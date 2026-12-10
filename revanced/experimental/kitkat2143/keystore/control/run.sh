#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK root}"
serial=${1:?Supply the API 19 or API 24 emulator serial}
if [[ $# != 1 && ! ( $# == 3 && $2 == --constructors ) ]]; then
    echo "usage: run.sh SERIAL [--constructors DEXPOSED_AAR]" >&2
    exit 2
fi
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
manifest="$src/AndroidManifest.xml"
sources=("$src/"*.java)
classpath="$platform"
dex_inputs=("$work/classes.jar")
entries=(classes.dex)
if [[ ${2:-} == --constructors ]]; then
    [[ $api == 19 && $("${adb[@]}" shell getprop ro.product.cpu.abi | tr -d '\r') == armeabi-v7a ]]
    aar=$(realpath "$3")
    echo "ac7e01a50d2963edb5d2b992f437dd0d8989a40fb8bc108cce008f8bc5ee9028  $aar" | sha256sum -c -
    pkg=me.hegelty.fixtures.keycontract
    manifest="$src/../constructor/AndroidManifest.xml"
    sources=("$src/../constructor/"*.java "$src/LazyKeyAgent.java" "$src/DecryptOnlyKey.java")
    unzip -p "$aar" classes.jar > "$work/bridge.jar"
    classpath+=":$work/bridge.jar"
    dex_inputs+=("$work/bridge.jar")
    lib=lib/armeabi-v7a/libdexposed.so
    mkdir -p "$work/dex/${lib%/*}"
    unzip -p "$aar" jni/armeabi/libdexposed.so > "$work/dex/$lib"
    entries+=("$lib")
fi
javac --release 8 -cp "$classpath" -d "$work/classes" "${sources[@]}"
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "${dex_inputs[@]}"
"$tools/aapt2" link -I "$platform" --manifest "$manifest" -o "$work/raw.apk"
(cd "$work/dex" && zip -q "$work/raw.apk" "${entries[@]}")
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
if [[ ${2:-} == --constructors ]]; then
    result=$("${adb[@]}" shell am instrument -w "$pkg/me.hegelty.fixtures.keystore.ConstructorProbe" | tr -d '\r')
    printf '%s\n' "$result"
    grep -Fxq 'INSTRUMENTATION_RESULT: verified=constructor=3 companion=3 policy-rejections=3 alias=absent' <<< "$result"
    grep -Fxq 'INSTRUMENTATION_CODE: -1' <<< "$result"
    exit
fi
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
