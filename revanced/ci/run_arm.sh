#!/usr/bin/env bash
# Boot an ARMv7 system image, then test the installed stock app and our own viewer helper.
set -euo pipefail

api="${1:?Supply Android API level 19, 22 or 23}"
case "$api" in
    19)
        image=armeabi-v7a-19_r05.zip
        image_sha=ca7440cade53d829a8cace857cfad9afaa174c286d1b7a5d139e73cfcfde45d7
        release=2.2.0.0 ;;
    22)
        image=armeabi-v7a-22_r02.zip
        image_sha=5d8fd19b18ae70859b9c826b7c642ffe4f728ce253e5f91c883bdb912f3582d4
        release=2.4.0.0 ;;
    23)
        image=armeabi-v7a-23_r06.zip
        image_sha=93b1bf35cecc3dee3a8ff21982f231e725f4a957681b2023898715adc851a04e
        release=2.14.3.0 ;;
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
curl --fail --silent --show-error --location --retry 3 \
    "https://apis.millie.co.kr/v1/download/apk/millie-app-$release.apk" -o "$work/original.apk"
python3 revanced/compatibility.py "$work/original.apk" --expect-release "$release" --api "$api" --abi armeabi-v7a

sysdir="system-images/android-$api/default"
mkdir -p "$work/sdk/$sysdir" "$work/avds/test.avd" "$work/prefs"
unzip -q "$work/tools.zip" -d "$work/sdk"
unzip -q "$work/image.zip" -d "$work/sdk/$sysdir"
ln -s "$ANDROID_HOME/platform-tools" "$work/sdk/platform-tools"
printf 'path=%s\ntarget=android-%s\n' "$work/avds/test.avd" "$api" > "$work/avds/test.ini"
cat > "$work/avds/test.avd/config.ini" <<EOF
abi.type=armeabi-v7a
hw.cpu.arch=arm
hw.cpu.model=cortex-a8
hw.lcd.width=480
hw.lcd.height=800
hw.lcd.density=160
hw.ramSize=1024
vm.heapSize=128
disk.dataPartition.size=1200M
image.sysdir.1=$sysdir/armeabi-v7a/
tag.id=default
EOF
# A CI runner owns one emulator. Keep Android 35 available to javac/d8 in run_touch.sh.
export PATH="$ANDROID_HOME/platform-tools:$PATH"
port=${MILLIE_EMULATOR_PORT:-5554}
export ANDROID_SERIAL="emulator-$port"
if adb devices | cut -f1 | grep -Fxq "$ANDROID_SERIAL"; then
    echo "Emulator $ANDROID_SERIAL is already in use" >&2
    exit 1
fi
ANDROID_SDK_ROOT="$work/sdk" ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avds" \
ANDROID_SDK_HOME="$work/prefs" "$work/sdk/tools/emulator" -avd test -port "$port" \
    -engine classic -no-window -no-audio -no-snapshot -no-boot-anim -gpu off > "$work/emulator.log" 2>&1 &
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
[[ "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" == armeabi-v7a ]]
bash revanced/ci/run_touch.sh "$api"

# Check PackageManager itself on pre-Marshmallow Android, using the intact new APK.
if [[ "$api" -lt 23 ]]; then
    latest=2.14.3.0
    curl --fail --silent --show-error --location --retry 3 \
        "https://apis.millie.co.kr/v1/download/apk/millie-app-$latest.apk" -o "$work/latest.apk"
    python3 revanced/compatibility.py "$work/latest.apk" --expect-release "$latest"
    if adb install --no-streaming "$work/latest.apk" > "$work/install-latest.log" 2>&1; then
        echo "Unexpectedly installed $latest on API $api" >&2
        exit 1
    fi
    cat "$work/install-latest.log"
    grep -Eq 'Failure \[INSTALL_FAILED_OLDER_SDK(:|])' "$work/install-latest.log"
    echo "PackageManager rejected official $latest on API $api as expected"
fi

adb install --no-streaming "$work/original.apk"
python3 revanced/ci/check_stock_startup.py "$ANDROID_SERIAL" "$api" "$release"
if [[ "$api" == 19 ]]; then
    bash revanced/ci/run_preview.sh "$work/original.apk"
fi
