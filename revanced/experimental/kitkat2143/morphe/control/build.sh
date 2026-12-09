#!/usr/bin/env bash
set -euo pipefail
if [ "$#" -ne 4 ]; then
    echo 'usage: build.sh APPCOMPAT_AAR PLATFORM_ANDROID_19_JAR BUILD_TOOLS OUTPUT_DIRECTORY' >&2
    exit 2
fi
src=$(cd "$(dirname "$0")/src" && pwd)
aar=$(realpath "$1")
platform=$(realpath "$2")
tools=$(realpath "$3")
mkdir -p "$4"
cd "$4"
echo "2ad334a323b28046e89b738c77d184cb3dcca32a551ab048851b2fda23a3ba26  $aar" | sha256sum -c -
echo "4032a201eeb1d0430c7d9f1075151dd280427de5ca9e36f734f464ab605cb690  $platform" | sha256sum -c -
mkdir -p build/classes/androidx/appcompat/app build/dex
unzip -p "$aar" classes.jar > build/appcompat.jar
javac -source 8 -target 8 -bootclasspath "$platform" -cp build/appcompat.jar -d build/classes \
    "$src/classes/androidx/appcompat/app/LocaleFixtureBridge.java" \
    "$src/classes/me/hegelty/fixtures/appcompatlocale/LocaleActivity.java"
target='androidx/appcompat/app/AppCompatDelegateImpl$Api21Impl.class'
unzip -p build/appcompat.jar "$target" > "build/classes/$target"
(cd build/classes && jar cf ../input.jar .)
"$tools/d8" --min-api 19 --lib "$platform" --output build/dex build/input.jar
"$tools/aapt2" link --manifest "$src/AndroidManifest.xml" -I "$platform" -o build/control.apk
TZ=UTC touch -t 202612071823.10 build/dex/classes.dex
(cd build/dex && TZ=UTC zip -X -q ../control.apk classes.dex)
"$tools/zipalign" -p -f 4 build/control.apk original.unsigned.apk
if [ ! -f control.p12 ]; then
    keytool -genkeypair -keystore control.p12 -storepass android -keypass android -storetype PKCS12 \
        -alias localtest -keysize 2048 -dname 'CN=Local AndroidX Fixture' -validity 365 -keyalg RSA
fi
"$tools/apksigner" sign --ks control.p12 --ks-pass pass:android --v4-signing-enabled false --out original.apk original.unsigned.apk
"$tools/apksigner" verify --min-sdk-version 19 original.apk
sha256sum original.apk original.unsigned.apk
