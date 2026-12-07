#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 ]]; then
    echo "Usage: bash revanced/ci/run_network_probe.sh DEVICE_SERIAL" >&2
    exit 64
fi
adb=(adb -s "$1")
platform="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/platforms/android-35/android.jar"
d8="$ANDROID_HOME/build-tools/35.0.0/d8"
src=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d "${TMPDIR:-/tmp}/millie-network.XXXXXXXX")
remote="/data/local/tmp/${work##*/}.zip"
cleanup() {
    "${adb[@]}" shell rm -f "$remote" >/dev/null 2>&1 || :
    rm -rf "$work"
}
trap cleanup EXIT
javac --release 8 -cp "$platform" -d "$work" "$src/NetworkProbe.java"
"$d8" --min-api 19 --lib "$platform" --output "$work/probe.zip" "$work/NetworkProbe.class"
"${adb[@]}" push "$work/probe.zip" "$remote" >/dev/null
"${adb[@]}" shell chmod 444 "$remote"

# Older adb shell versions do not forward the remote exit code. Accept only
# the probe's final status, leaving device logs and network details on device.
result=$("${adb[@]}" shell "CLASSPATH=$remote app_process /system/bin NetworkProbe" |
    tr -d '\r' | sed -n '/^dns=/p')
case "$result" in
    'dns=pass tcp=pass tls=pass') rc=0 ;;
    'dns=fail tcp=untested tls=untested') rc=10 ;;
    'dns=pass tcp=fail tls=untested') rc=11 ;;
    'dns=pass tcp=pass tls=fail') rc=12 ;;
    *) echo "Network probe did not report a valid result." >&2; exit 2 ;;
esac
echo "$result"
exit "$rc"
