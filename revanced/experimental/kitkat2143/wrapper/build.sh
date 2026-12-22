#!/bin/bash
set -euo pipefail
usage() {
  echo "usage: build.sh INPUT_APK ANDROID_JAR BUILD_TOOLS PATCH_TOOLS_DIR WORK_DIR OUTPUT_APK [LAUNCH_ACTIVITY_JAVA | MODE DEXPOSED_AAR [CORE_AAR SAVEDSTATE_AAR [SQLCIPHER_SO]]]" >&2
  echo "--policy-reference and --agent-reference take the official 2.14.3 APK and no AAR (API 24)." >&2
  echo "modes: --dexposed, --dexposed-startup, --dexposed-upper, --dexposed-ui, --dexposed-viewer, --dexposed-room, --dexposed-legacy, --dexposed-key-contract, --dexposed-key-request" >&2
  echo "--dexposed-viewer requires the 2.14.3 API 19 preview, UI AARs, ANDROID_NDK_HOME (r25c) and MILLIE_CONSCRYPT_AAR. Its output is unsigned." >&2
  echo "--dexposed-legacy takes DEXPOSED_AAR for 2.6/2.7, plus SQLCIPHER_SO for 2.8/2.9." >&2
  echo "UI and Room modes require Core 1.13.0 and lifecycle-viewmodel-savedstate 2.8.1 AARs." >&2
  echo "Room mode: supply the verified API 19 SQLCIPHER_SO for 2.10, 2.12 or 2.13. For the 2.10 baseline omit it." >&2
  echo "For a locally signed 2.14.3 API 19 input, set MILLIE_2143_ORIGINAL_APK to the official APK." >&2
  echo "Set MILLIE_CONSCRYPT_AAR to add the API 19 Conscrypt provider and native library." >&2
  exit 2
}
case "${7:-}" in
  --policy-reference|--agent-reference) [[ $# == 7 ]] || usage ;;
  --dexposed-legacy) [[ $# == 8 || $# == 9 ]] || usage ;;
  --dexposed-room) [[ $# == 10 || $# == 11 ]] || usage ;;
  --dexposed-ui|--dexposed-viewer|--dexposed-key-contract|--dexposed-key-request) [[ $# == 10 ]] || usage ;;
  --dexposed|--dexposed-startup|--dexposed-upper) [[ $# == 8 ]] || usage ;;
  *) (( $# == 6 || $# == 7 )) || usage ;;
esac
if [[ ${7:-} == --dexposed-viewer && -z ${MILLIE_CONSCRYPT_AAR:-} ]]; then
  echo "The reader bundle requires MILLIE_CONSCRYPT_AAR pointing to conscrypt-android-2.5.2.aar." >&2
  exit 2
fi
src=$(cd "$(dirname "$0")" && pwd)
apk=$(realpath "$1")
platform=$(realpath "$2")
tools=$(realpath "$3")
arsc=$(python3 "$src/../require_tool.py" arsc "$4/ARSCLib-1.4.0.jar")
cli=$(python3 "$src/../require_tool.py" cli "$4/revanced-cli-6.0.0-all.jar")
mkdir -p "$5"
work=$(realpath "$5")
dest=$(realpath -m "$6")
if [ "$dest" = "$apk" ]; then
  echo "Choose a separate APK output path" >&2
  exit 2
fi
sqlcipher=
if [[ ${7:-} == --dexposed-legacy || ${7:-} == --dexposed-room ]]; then
  profile=$(python3 "$src/../../../compatibility.py" "$apk") || { echo "Unknown official APK" >&2; exit 2; }
  release=$(python3 -c 'import json, sys; print(json.load(sys.stdin)["release"])' <<< "$profile")
  if [[ $7 == --dexposed-legacy ]]; then
    case "$release" in
      2.6.0.0|2.7.0.0) [[ $# == 8 ]] || usage ;;
      2.8.0.0|2.9.0.0)
        [[ $# == 9 ]] || usage
        sqlcipher=$(realpath "$9")
        echo "76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f  $sqlcipher" | sha256sum -c -
        ;;
      *) usage ;;
    esac
  else
    case "$release" in
      2.10.0.0) ;; # Also allow the Room-only baseline.
      2.12.0.0|2.13.0.0) [[ $# == 11 ]] || usage ;;
      *) echo "Expected official 2.10, 2.12 or 2.13 APK" >&2; exit 2 ;;
    esac
    if [[ $# == 11 ]]; then
      sqlcipher=$(realpath "${11}")
      digest=$(sha256sum "$sqlcipher")
      case "$release:${digest%% *}" in
        *:76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f) ;;
        2.10.0.0:09f9a7925c1b515b701b6a2e02d0574171a2e4a426c709c7d05573c89fb2536d) ;;
        2.10.0.0:3015da4cff7e0075096ed86ce09b11143a66c17f41b19a352de558ab9ea51c93) ;;
        2.10.0.0:0a17acdbf85c6814d66b1029eb2c387415020235dfcd679d21c6269a3d91fdfa) ;;
        *) echo "Unrecognized SQLCipher build for $release" >&2; exit 2 ;;
      esac
    fi
  fi
elif [[ ${7:-} == --policy-reference || ${7:-} == --agent-reference ]]; then
  echo "df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6  $apk" | sha256sum -c -
elif [[ -n ${MILLIE_2143_ORIGINAL_APK:-} ]]; then
  python3 "$src/../verify_preview.py" "$MILLIE_2143_ORIGINAL_APK" "$apk" --apksigner "$tools/apksigner"
else
  echo "91ff79db47300926c8e6c3777e24912d38c655f449867a4963941f5f22899400  $apk" | sha256sum -c - || {
    echo "Set MILLIE_2143_ORIGINAL_APK to verify a locally built API 19 input against the official APK." >&2
    exit 2
  }
fi
mkdir -p "$work"/{host,android,dex}
javac --release 11 -cp "$arsc" -d "$work/host" "$src/MoveLauncher.java"
unzip -p "$apk" AndroidManifest.xml > "$work/original.xml"
if [ "$#" -ge 8 ]; then
  aar=$(realpath "$8")
  echo "ac7e01a50d2963edb5d2b992f437dd0d8989a40fb8bc108cce008f8bc5ee9028  $aar" | sha256sum -c -
  hook=$(mktemp -d "$work/dexposed.XXXXXXXX")
  unzip -p "$aar" classes.jar > "$hook/bridge.jar"
  unzip -p "$aar" jni/armeabi/libdexposed.so > "$hook/libdexposed.so"
  use_viewer=false
  if [[ $7 == --dexposed-viewer || $7 == --dexposed-key-request ]]; then use_viewer=true; fi
  use_ui_adapters=false
  if [[ $7 == --dexposed-ui || $7 == --dexposed-room || $7 == --dexposed-key-contract || $use_viewer == true ]]; then use_ui_adapters=true; fi
  providers="$src/membership"
  sources=()
  if [[ $7 == --dexposed-viewer ]]; then
    providers="$hook/viewer"
    python3 "$src/prepare_viewer.py" "$providers"
    unzip -p "$apk" res/1b.xml > "$hook/login.xml"
    javac --release 11 -cp "$arsc:$platform" -d "$work/host" "$src/LoginLayout.java"
    java -cp "$arsc:$work/host" LoginLayout "$hook/login.xml" "$hook/login19.xml"
  else
    sources+=("$src/membership/LocaleHook.java")
  fi
  if [ "$7" != --dexposed ]; then
    javac --release 11 -cp "$arsc" -d "$work/host" "$src/AddLocaleProvider.java"
    java -cp "$arsc:$work/host" AddLocaleProvider "$work/original.xml" "$work/wrapper.xml" "$7"
    sources+=("$providers/LocaleProvider.java")
    if [[ $7 == --dexposed-upper || $7 == --dexposed-legacy || $use_ui_adapters == true ]]; then
      sources+=("$src/membership/UpperLocaleProvider.java")
    fi
  else
    java -cp "$arsc:$work/host" MoveLauncher "$work/original.xml" "$work/wrapper.xml" me.hegelty.kitkatwrapper.DexposedLaunchActivity
    sources+=("$src/membership/LaunchActivity.java" "$src/membership/DexposedLaunchActivity.java")
  fi
  if [[ $7 == --dexposed-legacy || $use_ui_adapters == true ]]; then sources+=("$src/membership/LegacyAppCompatProvider.java"); fi
  if [[ $use_ui_adapters == true ]]; then sources+=("$providers/UiCompatProvider.java" "$src/membership/KitKatAdapters.java" "$src/membership/ReaderLayout.java" "$src/membership/KitKatNetworkWatcher.java"); fi
  if [[ $7 == --dexposed-key-contract ]]; then sources+=("$src/membership/KeyContractProvider.java" "$src/platformprobe/"*.java); fi
  if [[ $7 == --dexposed-viewer ]]; then sources+=("$src/membership/ViewerCompatProvider.java" "$src/membership/KitKatWidgets.java" "$src/membership/KitKatCalls.java" "$src/membership/ReaderKeyCompat.java"); fi
  if [[ $use_viewer == true ]]; then
    sources+=("$src/membership/KitKatDecorContent.java" "$src/membership/EpubLoadingView.java"
              "$src/membership/EpubCleanup.java" "$src/membership/ShelfLoadingImage.java"
              "$src/membership/EpubPagePreview.java" "$src/membership/FrameOpacity.java"
              "$src/membership/EpubLayoutBatch.java" "$src/membership/EpubMapper.java"
              "$src/../../../runtime/ApkResourceInstaller.java" "$src/../../../runtime/EpubTouchCompat.java"
              "$src/membership/KitKatTransport.java"
              "$src/membership/KitKatFileCache.java"
              "$src/membership/KitKatGlideResources.java" "$src/membership/KitKatHangul.java")
  fi
  if [[ $7 == --dexposed-key-request ]]; then
    sources+=("$src/membership/KeyRequestProvider.java" "$src/membership/KeyFailureActivity.java"
              "$src/keyrequest/UserIdStorageProbe.java"
              "$src/keyrequest/KitKatIdCandidate.java" "$src/../keystore/control/KeyStoreCompat.java")
  fi
  if [[ $7 == --dexposed-room || $use_viewer == true ]]; then sources+=("$src/membership/RoomCompatProvider.java"); fi
  sources+=("$src/../../../runtime/TlsInstaller.java")
  conscrypt_inputs=()
  if [[ -n ${MILLIE_CONSCRYPT_AAR:-} ]]; then
    conscrypt=$(realpath "$MILLIE_CONSCRYPT_AAR")
    if [[ $7 == --dexposed-viewer ]]; then
      echo "42d18979caf53f5ef68548c76d4c98b41adb910a32ad9448133f9c5b20bd65a3  $conscrypt" | sha256sum -c -
    fi
    unzip -p "$conscrypt" classes.jar > "$hook/conscrypt.jar"
    unzip -p "$conscrypt" jni/armeabi-v7a/libconscrypt_jni.so > "$hook/libconscrypt_jni.so"
    conscrypt_inputs=("$hook/conscrypt.jar")
  fi
  if [[ $use_ui_adapters == true ]]; then
    core=$(realpath "$9")
    echo "1b96c8eb10c4b40283fdd6e9aa74ffff05fae4f15d54f61ba69d517fcd144695  $core" | sha256sum -c -
    savedstate=$(realpath "${10}")
    echo "9dd54a05fabc8029fbfbbc4a6b74f946d70523e84ee246f7098669423e426708  $savedstate" | sha256sum -c -
    unzip -p "$core" classes.jar > "$hook/core.jar"
    unzip -p "$savedstate" classes.jar > "$hook/savedstate.jar"
    python3 "$src/ui_adapters.py" "$hook/core.jar" "$hook/savedstate.jar" "$hook/adapters.jar" "$7"
    if [[ $7 == --dexposed-viewer ]]; then sources+=("$hook/Core19.java"); fi
  fi
  wrapper_cp="$platform:$hook/bridge.jar"
  file_api=()
  if [[ $7 == --dexposed-viewer ]]; then
    javac --release 8 -d "$hook/file-api" "$src/compileonly/fileclient/"*/*.java
    wrapper_cp="$wrapper_cp:$hook/file-api"
    sources+=("$src/membership/FileReadWindow.java")
    file_api=(--classpath "$hook/file-api")
  fi
  javac --release 8 -cp "$wrapper_cp" -d "$hook/classes" "${sources[@]}"
  jar cf "$hook/wrapper.jar" -C "$hook/classes" .
  "$tools/d8" --min-api 19 --lib "$platform" "${file_api[@]}" --output "$work/dex" "$hook/wrapper.jar" "$hook/bridge.jar" "${conscrypt_inputs[@]}"
  additions=("--native" "$hook/libdexposed.so")
  if [[ $7 == --dexposed-viewer ]]; then
    bash "$src/build_frame_opacity.sh" "$hook/libframeopacity.so"
    additions+=("--login-layout" "$hook/login19.xml" "--native" "$hook/libframeopacity.so")
  fi
  if [[ ${#conscrypt_inputs[@]} -gt 0 ]]; then additions+=("--native" "$hook/libconscrypt_jni.so"); fi
  if [[ $use_ui_adapters == true ]]; then
    if [[ $use_viewer == true ]]; then
      # Framework AbsSeekBar inflates its thumb before AppCompat can handle vectors.
      echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="me.hegelty.kitkatwrapper"/>' > "$hook/res-manifest.xml"
      "$tools/aapt2" compile "$src"/drawable/*.xml -o "$hook"
      "$tools/aapt2" link -I "$platform" --min-sdk-version 19 --manifest "$hook/res-manifest.xml" \
        -o "$hook/viewer.apk" "$hook"/drawable_*.xml.flat
      additions+=("--epub-drawables" "$hook/viewer.apk")
      if [[ $7 == --dexposed-viewer || ${MILLIE_EPUB_ES5:-0} == 1 ]]; then
        unzip -p "$apk" assets/epubViewer/dist/app_eink.js | node "$src/epub-es5.cjs" > "$hook/app_eink.js"
        if [[ $7 == --dexposed-viewer ]]; then
          unzip -p "$apk" assets/epubViewer/dist/eink_epubjs.js > "$hook/eink_epubjs.js"
          javac --release 8 -cp "$hook/classes" -d "$work/host" "$src/PrecompileViewer.java"
          java -cp "$work/host:$hook/classes" me.hegelty.kitkatwrapper.PrecompileViewer \
            "$hook/eink_epubjs.js" "$hook/app_eink.js" "$hook/app_eink_inline.js"
          node -e 'for (const path of process.argv.slice(1)) require("acorn").parse(require("fs").readFileSync(path, "utf8"), {ecmaVersion: 5})' \
            "$hook/app_eink.js" "$hook/app_eink_inline.js"
          additions+=("--epub-marker" "$hook/eink_epubjs.js" "--epub-inline" "$hook/app_eink_inline.js" --kitkat-search)
        fi
        additions+=("--epub-js" "$hook/app_eink.js")
      fi
    fi
    if [[ $7 == --dexposed-viewer ]]; then
      javac --release 8 -cp "$platform" -d "$hook/spec" "$src/licenses/"*.java
    fi
    if [[ $7 == --dexposed-key-request || $7 == --dexposed-viewer ]]; then
      javac --release 8 -cp "$platform" -d "$hook/spec" "$src/keyrequest/KeyGenParameterSpec.java"
      jar uf "$hook/adapters.jar" -C "$hook/spec" .
    fi
    mkdir "$hook/adapters"
    compiler=("$tools/d8")
    if [[ $7 == --dexposed-viewer ]]; then
      # The host app supplies this interface. Without it R8 deletes
      # saveState() from the desugared lambda and Dalvik throws AbstractMethodError.
      javac --release 8 -cp "$platform" -d "$hook/compileonly" "$src/compileonly/SavedStateRegistry.java"
      jar cf "$hook/compileonly.jar" -C "$hook/compileonly" .
      compiler=(java -cp "$tools/lib/d8.jar" com.android.tools.r8.R8 --pg-conf "$hook/core19.pro"
        --lib "$hook/compileonly.jar")
    fi
    "${compiler[@]}" --min-api 19 --lib "$platform" --classpath "$hook/core.jar" --classpath "$hook/savedstate.jar" --output "$hook/adapters" "$hook/adapters.jar"
    if [[ $7 == --dexposed-viewer && -f "${platform%/*}/data/api-versions.xml" ]]; then
      javac --release 11 -cp "$cli" -d "$work/host" "$src/../audit/Api19Audit.java"
      java -cp "$work/host:$cli" Api19Audit --require-19 "${platform%/*}/data/api-versions.xml" \
        "$hook/adapters/classes.dex"
    fi
    cp "$hook/adapters/classes.dex" "$hook/kitkat-androidx.dex"
    additions+=("--asset" "$hook/kitkat-androidx.dex")
  fi
else
  java -cp "$arsc:$work/host" MoveLauncher "$work/original.xml" "$work/wrapper.xml"
  activity=${7:-$src/LaunchActivity.java}
  if [[ $activity == --policy-reference ]]; then activity="$src/platformprobe/reference/LaunchActivity.java"; fi
  if [[ $activity == --agent-reference ]]; then
    ref=$(mktemp -d "$work/reference.XXXXXXXX")
    javac --release 8 -cp "$platform" -d "$ref/classes" "$src/keyrequest/reference/"*.java "$src/keyrequest/UserIdStorageProbe.java"
    jar cf "$ref/activity.jar" -C "$ref/classes" .
    activity_input="$ref/activity.jar"
  else
    javac --release 8 -cp "$platform" -d "$work/android" "$activity"
    activity_input="$work/android/me/hegelty/kitkatwrapper/LaunchActivity.class"
  fi
  "$tools/d8" --min-api 19 --lib "$platform" --output "$work/dex" "$activity_input"
  additions=()
fi
if [[ -n ${sqlcipher:-} ]]; then additions+=(--sqlcipher "$sqlcipher"); fi
python3 "$src/repack.py" "$apk" "$work/unsigned.apk" "$work/wrapper.xml" "$work/dex/classes.dex" "${additions[@]}"
if [[ ${7:-} == --dexposed-viewer ]]; then
  "$tools/zipalign" -f 4 "$work/unsigned.apk" "$dest"
  "$tools/zipalign" -c 4 "$dest"
  sha256sum "$dest"
  exit 0
fi
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
if [ ! -f "$work/debug.p12" ]; then
  keytool -genkeypair -storetype PKCS12 -keystore "$work/debug.p12" -alias localtest -keyalg RSA -keysize 2048 -validity 365 -dname "CN=Local test" -storepass android -keypass android
fi
"$tools/apksigner" sign --ks "$work/debug.p12" --ks-pass pass:android --v4-signing-enabled false --out "$dest" "$work/aligned.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$dest"
sha256sum "$dest"
