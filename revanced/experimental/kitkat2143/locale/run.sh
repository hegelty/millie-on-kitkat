#!/usr/bin/env bash
# Compare the explicit ICU4J call on API 19 with the JDK platform implementation.
set -euo pipefail
serial=${1:?Supply the serial of an API 19 test device}
sdk=${ANDROID_HOME:?Set ANDROID_HOME to an SDK with android-35 and build-tools 35.0.0}
src=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d "${TMPDIR:-/tmp}/millie-locale.XXXXXXXX")
remote="/data/local/tmp/${work##*/}.jar"
adb=(adb -s "$serial")
cleanup() {
    "${adb[@]}" shell rm -f "$remote" >/dev/null 2>&1 || :
    rm -rf "$work"
}
trap cleanup EXIT

icu="$work/icu4j-4.8.1.1.jar"
if [[ -n ${ICU_JAR:-} ]]; then
    cp "$ICU_JAR" "$icu"
else
    curl -fLsS https://repo.maven.apache.org/maven2/com/ibm/icu/icu4j/4.8.1.1/icu4j-4.8.1.1.jar -o "$icu"
fi
echo "1f4dcf25208a27bdd4ad60bd0f64ec1f47b7980d240bdf3474c59c66dd9e1056  $icu" | sha256sum -c -
platform="$sdk/platforms/android-35/android.jar"
javac --release 8 -cp "$icu:$platform" -d "$work" "$src/LocaleCompatProbe.java"
java -cp "$work:$icu:$platform" LocaleCompatProbe reference
"$sdk/build-tools/35.0.0/d8" --min-api 19 --lib "$platform" --output "$work/probe.jar" \
    "$work/LocaleCompatProbe.class" "$icu"
# D8 emits only classes.dex. Android loads ICU data resources from the same JAR.
python3 - "$icu" "$work/probe.jar" <<'PY'
import sys
import zipfile
with zipfile.ZipFile(sys.argv[1]) as source, zipfile.ZipFile(sys.argv[2], "a", zipfile.ZIP_DEFLATED) as target:
    for name in source.namelist():
        if name.startswith("com/ibm/icu/") and not name.endswith(("/", ".class")):
            target.writestr(name, source.read(name))
PY
"${adb[@]}" push "$work/probe.jar" "$remote" >/dev/null
out=$("${adb[@]}" shell "CLASSPATH=$remote app_process /system/bin LocaleCompatProbe" | tr -d '\r')
echo "$out"
grep -Fxq 'Locale checks passed' <<< "$out"
