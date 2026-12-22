#!/usr/bin/env bash
# Test local control flow, superclass lookup and the strict DEX build check.
set -euo pipefail
if [[ $# != 2 ]]; then
    echo "usage: test_audit.sh ANDROID_PLATFORM_DIR REVANCED_CLI_JAR" >&2
    exit 2
fi
src=$(cd "$(dirname "$0")" && pwd)
cli=$(python3 "$src/../require_tool.py" cli "$2")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work"/{clean,modern}
cat >"$work/Control.java" <<'JAVA'
import android.os.Build;
import android.widget.TextView;

class Control {
    static int compatible(TextView view) {
        return view.getWidth();
    }
}

class Modern {
    // View.getElevation() and Context.getColor(int) arrived at different API levels.
    static int mixed(TextView view, int color) {
        if (Build.VERSION.SDK_INT >= 21) return (int) view.getElevation();
        return view.getContext().getColor(color);
    }

    static boolean reverse(TextView view) {
        if (Build.VERSION.SDK_INT < 21) return view.isEnabled();
        return view.getZ() != 0;
    }

    static void unknown(TextView view, boolean flag) {
        if (flag) view.setTranslationZ(1);
    }

    static android.view.WindowInsets descriptor;
}
JAVA
javac --release 8 -cp "$1/android.jar" -d "$work" "$work/Control.java"
javac --release 11 -cp "$cli" -d "$work" "$src/Api19Audit.java" "$src/Api19Graph.java"
d8 --min-api 19 --lib "$1/android.jar" --output "$work/clean" "$work/Control.class"
d8 --min-api 19 --lib "$1/android.jar" --output "$work/modern" "$work/Modern.class"
audit=(java -cp "$cli:$work" Api19Audit --require-19 "$1/data/api-versions.xml")
"${audit[@]}" "$work/clean/classes.dex" > "$work/clean.tsv"
if "${audit[@]}" "$work/modern/classes.dex" > "$work/report.tsv" 2> "$work/diagnostic"; then
    echo "Strict check missed newer APIs" >&2
    exit 1
fi
grep -q 'Post-19 SDK references:' "$work/diagnostic"
grep -Eq '21[[:space:]].*getElevation.*branch-skipped' "$work/report.tsv"
grep -Eq '21[[:space:]].*getZ.*branch-skipped' "$work/report.tsv"
grep -Eq '23[[:space:]].*getColor.*review' "$work/report.tsv"
grep -Eq '21[[:space:]].*setTranslationZ.*review' "$work/report.tsv"
grep -Eq '20[[:space:]].*WindowInsets;[[:space:]]table-only' "$work/report.tsv"
echo "PASS API 19 SDK audit"
