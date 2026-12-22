#!/usr/bin/env bash
# Boot a dedicated ARMv7 image and exercise the signed APK produced by prepare_release.py.
set -euo pipefail

api="${1:?Supply Android API level 19}"
release="${2:?Supply a supported official APK version}"
apk="${3:?Supply a verified signed release APK}"
case "$release" in
    2.14.3.0) ;;
    *) echo "Unsupported release $release" >&2; exit 2 ;;
esac
case "$api" in
    19)
        image=armeabi-v7a-19_r05.zip
        image_sha=ca7440cade53d829a8cace857cfad9afaa174c286d1b7a5d139e73cfcfde45d7 ;;
    *) echo "Unsupported API $api" >&2; exit 2 ;;
esac

work=$(mktemp -d)
emulator_pid=
cleanup() {
    if [[ -n "$emulator_pid" ]] && kill -0 "$emulator_pid" 2>/dev/null; then
        timeout 5 adb emu kill >/dev/null 2>&1 || true
        for ((second=0; second<5; second++)); do
            kill -0 "$emulator_pid" 2>/dev/null || break
            sleep 1
        done
        kill -KILL "$emulator_pid" 2>/dev/null || true
        wait "$emulator_pid" 2>/dev/null || true
    fi
    rm -rf "$work"
}
trap cleanup EXIT

google=https://dl.google.com/android/repository
curl --fail --silent --show-error --location --retry 3 "$google/tools_r25.2.5-linux.zip" -o "$work/tools.zip"
curl --fail --silent --show-error --location --retry 3 "$google/sys-img/android/$image" -o "$work/image.zip"
echo "577516819c8b5fae680f049d39014ff1ba4af870b687cab10595783e6f22d33e  $work/tools.zip" | sha256sum -c -
echo "$image_sha  $work/image.zip" | sha256sum -c -
sysdir="system-images/android-$api/default"
mkdir -p "$work/sdk/$sysdir" "$work/avds/test.avd" "$work/prefs"
unzip -q "$work/tools.zip" -d "$work/sdk"
unzip -q "$work/image.zip" -d "$work/sdk/$sysdir"
ln -s "$ANDROID_HOME/platform-tools" "$work/sdk/platform-tools"
printf 'path=%s\ntarget=android-%s\n' "$work/avds/test.avd" "$api" > "$work/avds/test.ini"
width=800
height=1080
density=240
cat > "$work/avds/test.avd/config.ini" <<EOF
abi.type=armeabi-v7a
hw.cpu.arch=arm
hw.cpu.model=cortex-a8
hw.lcd.width=$width
hw.lcd.height=$height
hw.lcd.density=$density
hw.keyboard=no
hw.ramSize=1024
vm.heapSize=128
disk.dataPartition.size=1900M
image.sysdir.1=$sysdir/armeabi-v7a/
tag.id=default
EOF
# A CI runner owns one emulator. Use the host SDK for ADB and the pinned SDK to boot the guest.
export PATH="$ANDROID_HOME/platform-tools:$PATH"
port=${MILLIE_EMULATOR_PORT:-5554}
export ANDROID_SERIAL="emulator-$port"
if adb devices | cut -f1 | grep -Fxq "$ANDROID_SERIAL"; then
    echo "Emulator $ANDROID_SERIAL is already in use" >&2
    exit 1
fi
# The classic engine otherwise silently boots a 320x480 skin even when
# hw.lcd.width and hw.lcd.height are present in the AVD configuration.
ANDROID_SDK_ROOT="$work/sdk" ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avds" \
ANDROID_SDK_HOME="$work/prefs" "$work/sdk/tools/emulator" -avd test -port "$port" \
    -engine classic -skin "${width}x${height}" -dpi-device "$density" \
    -no-window -no-audio -no-snapshot -no-boot-anim -gpu off \
    -qemu -net nic -net user,restrict=on > "$work/emulator.log" 2>&1 &
emulator_pid=$!
for ((attempt=0; attempt<120; attempt++)); do
    if ! kill -0 "$emulator_pid" 2>/dev/null; then
        cat "$work/emulator.log" >&2
        exit 1
    fi
    if [[ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
        break
    fi
    sleep 2
done
if [[ "$(timeout 5 adb shell getprop sys.boot_completed | tr -d '\r')" != 1 ]]; then
    cat "$work/emulator.log" >&2
    exit 1
fi
[[ "$(timeout 20 adb shell getprop ro.product.cpu.abi | tr -d '\r')" == armeabi-v7a ]]
[[ "$(timeout 20 adb shell getprop ro.build.version.sdk | tr -d '\r')" == "$api" ]]
size=$(timeout 20 adb shell wm size | tr -d '\r')
dpi=$(timeout 20 adb shell wm density | tr -d '\r')
printf '%s\n' "$size" "$dpi"
[[ "$size" == "Physical size: ${width}x${height}" && "$dpi" == "Physical density: $density" ]]
# QEMU restricts the guest throughout the test. Turning off mobile data on
# KitKat can invalidate an existing ADB connection. Wait for a bounded probe
# on the new connection before copying anything or launching the app.
if ! timeout -k 2 10 adb shell svc data disable; then
    echo "Lost the ADB response while disabling mobile data. Checking the device setting." >&2
fi
for attempt in {1..6}; do
    sleep 2
    if data=$(timeout -k 2 8 adb shell settings get global mobile_data | tr -d '\r') && [[ "$data" == 0 ]]; then
        echo "KitKat mobile data off, ADB ready"
        break
    fi
    if ((attempt == 6)); then
        echo "No working offline ADB connection after disabling mobile data" >&2
        exit 1
    fi
    timeout 30 adb wait-for-device
done
# Even after a small command succeeds, old adbd can close the first sync
# stream. Retry the copy independently of the single package installation.
remote=/data/local/tmp/reader.apk
for attempt in 1 2 3; do
    if timeout -k 5 150 adb push "$apk" "$remote" > "$work/push.log" 2>&1; then
        cat "$work/push.log"
        break
    else
        rc=$?
    fi
    cat "$work/push.log" >&2
    if ((attempt == 3)); then exit "$rc"; fi
    if ((rc != 124)) && ! grep -Eiq 'failed to read copy response: EOF|device offline|connection reset|closed' "$work/push.log"; then
        exit "$rc"
    fi
    timeout 60 adb wait-for-device
    sleep 3
done
timeout -k 5 180 adb shell pm install "$remote" | tr -d '\r' | tee "$work/install.log"
grep -Fxq Success "$work/install.log"
installed=$(timeout 20 adb shell pm path kr.co.millie.eink | tr -d '\r')
if [[ "$installed" != package:/* || "$installed" == *$'\n'* ]]; then
    echo "Expected one installed Millie APK path" >&2
    exit 1
fi
python3 -u revanced/ci/check_release_startup.py --serial "$ANDROID_SERIAL" --api "$api" --version "$release"
python3 -u revanced/experimental/kitkat2143/check_login_stability.py --serial "$ANDROID_SERIAL" \
    --keyboard --resume-keyboard
