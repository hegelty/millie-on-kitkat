#!/usr/bin/env bash
# Compare SQLCipher on two disposable ARMv7 Android devices, using only new test DBs.
set -euo pipefail
apk=${1:?usage: test.sh ORIGINAL_2.14.3_APK BUILD_DIRECTORY API19_SERIAL API23_SERIAL}
built=${2:?missing build directory}
kitkat=${3:?missing API19 serial}
control=${4:?missing API23 serial}
adb=${ADB:-adb}
test "$kitkat" != "$control"
echo "df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6  $apk" | sha256sum -c -
host=$(mktemp -d)
guest="/data/local/tmp/millie-sqlcipher-${host##*/}"
cleanup() {
    "$adb" -s "$kitkat" shell rm -rf "$guest" >/dev/null || :
    "$adb" -s "$control" shell rm -rf "$guest" >/dev/null || :
    rm -rf "$host"
}
trap cleanup EXIT

prepare() {
    local serial=$1 api=$2 lib=$3
    test "$("$adb" -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')" = "$api"
    test "$("$adb" -s "$serial" shell getprop ro.product.cpu.abi | tr -d '\r')" = armeabi-v7a
    "$adb" -s "$serial" shell mkdir "$guest"
    "$adb" -s "$serial" push "$lib" "$guest/libsqlcipher.so"
    "$adb" -s "$serial" push "$built/fixture" "$guest/fixture"
    "$adb" -s "$serial" shell chmod 755 "$guest/fixture"
}

probe() {
    local serial=$1 operation=$2 file=$3
    # ADB shell on KitKat does not reliably forward the remote exit code.
    "$adb" -s "$serial" shell "LD_LIBRARY_PATH=$guest $guest/fixture $operation $guest/$file" \
        | tr -d '\r' | grep -Fx 'SQLCipher fixture passed'
}

unzip -p "$apk" lib/armeabi-v7a/libsqlcipher.so > "$host/original.so"
prepare "$kitkat" 19 "$built/libsqlcipher.so"
prepare "$control" 23 "$host/original.so"
probe "$kitkat" create kitkat.db
probe "$control" create control.db
"$adb" -s "$kitkat" pull "$guest/kitkat.db" "$host/kitkat.db"
"$adb" -s "$control" push "$host/kitkat.db" "$guest/kitkat.db"
probe "$control" read kitkat.db
"$adb" -s "$control" pull "$guest/control.db" "$host/control.db"
"$adb" -s "$kitkat" push "$host/control.db" "$guest/control.db"
probe "$kitkat" read control.db
