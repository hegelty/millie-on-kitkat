#!/bin/bash
set -euo pipefail
usage() {
  echo "usage: build.sh INPUT_APK ANDROID_JAR BUILD_TOOLS MORPHE_JAR WORK_DIR OUTPUT_APK [LAUNCH_ACTIVITY_JAVA | MODE DEXPOSED_AAR [CORE_AAR SAVEDSTATE_AAR]]" >&2
  echo "modes: --dexposed, --dexposed-startup, --dexposed-upper, --dexposed-ui (requires Core 1.13.0 and lifecycle-viewmodel-savedstate 2.8.1 AARs)" >&2
  exit 2
}
case "${7:-}" in
  --dexposed-ui) [[ $# == 10 ]] || usage ;;
  --dexposed|--dexposed-startup|--dexposed-upper) [[ $# == 8 ]] || usage ;;
  *) (( $# == 6 || $# == 7 )) || usage ;;
esac
src=$(cd "$(dirname "$0")" && pwd)
apk=$(realpath "$1")
platform=$(realpath "$2")
tools=$(realpath "$3")
morphe=$(realpath "$4")
mkdir -p "$5"
work=$(realpath "$5")
dest=$(realpath -m "$6")
if [ "$dest" = "$apk" ]; then
  echo "Choose a separate APK output path" >&2
  exit 2
fi
echo "91ff79db47300926c8e6c3777e24912d38c655f449867a4963941f5f22899400  $apk" | sha256sum -c -
echo "21f8c7a3f92a809d1d0f1927e6cd132eb3c0b5cc044341f55a3892ae90254628  $morphe" | sha256sum -c -
mkdir -p "$work"/{host,android,dex}
javac --release 11 -cp "$morphe" -d "$work/host" "$src/MoveLauncher.java"
unzip -p "$apk" AndroidManifest.xml > "$work/original.xml"
if [ "$#" -ge 8 ]; then
  aar=$(realpath "$8")
  echo "ac7e01a50d2963edb5d2b992f437dd0d8989a40fb8bc108cce008f8bc5ee9028  $aar" | sha256sum -c -
  hook=$(mktemp -d "$work/dexposed.XXXXXXXX")
  unzip -p "$aar" classes.jar > "$hook/bridge.jar"
  unzip -p "$aar" jni/armeabi/libdexposed.so > "$hook/libdexposed.so"
  if [ "$7" != --dexposed ]; then
    javac --release 11 -cp "$morphe" -d "$work/host" "$src/AddLocaleProvider.java"
    java -cp "$morphe:$work/host" AddLocaleProvider "$work/original.xml" "$work/wrapper.xml" "$7"
    sources=("$src/membership/LocaleProvider.java")
    if [[ $7 == --dexposed-upper || $7 == --dexposed-ui ]]; then
      sources+=("$src/membership/UpperLocaleProvider.java")
    fi
  else
    java -cp "$morphe:$work/host" MoveLauncher "$work/original.xml" "$work/wrapper.xml" me.hegelty.kitkatwrapper.DexposedLaunchActivity
    sources=("$src/membership/LaunchActivity.java" "$src/membership/DexposedLaunchActivity.java")
  fi
  if [ "$7" = --dexposed-ui ]; then sources+=("$src/membership/UiCompatProvider.java" "$src/membership/KitKatNetworkWatcher.java"); fi
  javac --release 8 -cp "$platform:$hook/bridge.jar" -d "$hook/classes" "$src/membership/LocaleHook.java" "${sources[@]}"
  jar cf "$hook/wrapper.jar" -C "$hook/classes" .
  "$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$hook/wrapper.jar" "$hook/bridge.jar"
  additions=("$hook/libdexposed.so")
  if [ "$7" = --dexposed-ui ]; then
    core=$(realpath "$9")
    echo "1b96c8eb10c4b40283fdd6e9aa74ffff05fae4f15d54f61ba69d517fcd144695  $core" | sha256sum -c -
    savedstate=$(realpath "${10}")
    echo "9dd54a05fabc8029fbfbbc4a6b74f946d70523e84ee246f7098669423e426708  $savedstate" | sha256sum -c -
    unzip -p "$core" classes.jar > "$hook/core.jar"
    unzip -p "$savedstate" classes.jar > "$hook/savedstate.jar"
    python3 "$src/ui_adapters.py" "$hook/core.jar" "$hook/savedstate.jar" "$hook/adapters.jar"
    mkdir "$hook/adapters"
    "$tools/d8" --min-api 19 --lib "$platform" --classpath "$hook/core.jar" --classpath "$hook/savedstate.jar" --output "$hook/adapters" "$hook/adapters.jar"
    additions+=("$hook/adapters/classes.dex")
  fi
else
  java -cp "$morphe:$work/host" MoveLauncher "$work/original.xml" "$work/wrapper.xml"
  javac --release 8 -cp "$platform" -d "$work/android" "${7:-$src/LaunchActivity.java}"
  "$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$work/android/me/hegelty/kitkatwrapper/LaunchActivity.class"
  additions=()
fi
python3 "$src/repack.py" "$apk" "$work/unsigned.apk" "$work/wrapper.xml" "$work/dex/classes.dex" "${additions[@]}"
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
if [ ! -f "$work/debug.p12" ]; then
  keytool -genkeypair -storetype PKCS12 -keystore "$work/debug.p12" -alias localtest -keyalg RSA -keysize 2048 -validity 365 -dname "CN=Local test" -storepass android -keypass android
fi
"$tools/apksigner" sign --ks "$work/debug.p12" --ks-pass pass:android --v4-signing-enabled false --out "$dest" "$work/aligned.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$dest"
sha256sum "$dest"
