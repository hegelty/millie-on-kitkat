"""Select the AndroidX implementations used by the API 19 UI experiment."""
from pathlib import Path
import json
import re
import sys
from zipfile import ZipFile

# Generate the runtime hook list and R8 keep rules from the same overload families.
METHODS = {
    "widget.CompoundButton": ("getButtonDrawable", "getButtonTintList", "getButtonTintMode",
        "setButtonTintList", "setButtonTintMode",),
    "widget.ImageView": ("getImageTintList", "getImageTintMode", "setImageTintList", "setImageTintMode",),
    "widget.TextView": ("setTextAppearance", "setCompoundDrawableTintList", "getCompoundDrawableTintList",
        "setCompoundDrawableTintMode", "getCompoundDrawableTintMode", "setTextMetricsParams",),
    "view.View": ("setBackgroundTintList", "setBackgroundTintMode", "getBackgroundTintList",
        "getBackgroundTintMode", "setElevation", "getElevation", "setTranslationZ", "getTranslationZ",
        "setZ", "getZ", "setTransitionName", "getTransitionName", "getRootWindowInsets",
        "requestApplyInsets", "getScrollIndicators", "setScrollIndicators", "isImportantForAccessibility",
        "onApplyWindowInsets", "dispatchApplyWindowInsets", "computeSystemWindowInsets",
        "startNestedScroll", "stopNestedScroll", "setNestedScrollingEnabled", "isNestedScrollingEnabled",
        "hasNestedScrollingParent", "dispatchNestedPreScroll", "dispatchNestedScroll",
        "dispatchNestedFling", "dispatchNestedPreFling",),
    "graphics.drawable.Drawable": ("applyTheme", "canApplyTheme", "getColorFilter", "getLayoutDirection",
        "inflate", "setHotspot", "setHotspotBounds", "setLayoutDirection", "setTint", "setTintList",
        "setTintMode", "wrap",),
    "content.Context": ("getCodeCacheDir", "getColor", "getColorStateList", "getNoBackupFilesDir",
        "getSystemService", "getSystemServiceName",),
    "content.res.Resources": ("getColor", "getColorStateList", "getDrawable", "getDrawableForDensity",),
    "widget.EdgeEffect": ("onPull",),
    "widget.PopupWindow": ("getOverlapAnchor", "setOverlapAnchor", "getWindowLayoutType",
        "setWindowLayoutType",),
    "widget.CheckedTextView": ("getCheckMarkTintList", "getCheckMarkTintMode", "setCheckMarkTintList",
        "setCheckMarkTintMode",),
    "view.ViewGroup": ("getNestedScrollAxes", "isTransitionGroup", "setTransitionGroup",),
    "view.animation.PathInterpolator": ("create",),
    "graphics.Paint": ("hasGlyph",),
    "os.Message": ("isAsynchronous", "setAsynchronous",),
    "app.Activity": ("finishAfterTransition", "getReferrer", "postponeEnterTransition",
        "startPostponedEnterTransition", "setEnterSharedElementCallback", "setExitSharedElementCallback",
        "shouldShowRequestPermissionRationale",),
    "app.AlarmManager": ("setAlarmClock", "setAndAllowWhileIdle", "setExactAndAllowWhileIdle",),
    "app.AppOpsManager": ("permissionToOp", "noteProxyOp", "noteProxyOpNoThrow",),
    "app.Notification": ("getGroup", "getSortKey", "isGroupSummary", "getLocalOnly", "getCategory",
        "getAction", "getActionCount",),
    "os.Environment": ("getStorageState",),
    "view.Display": ("getMode", "getSupportedModes", "isCurrentModeTheLargestMode",),
    "view.ViewParent": ("onNestedFling", "onNestedPreFling", "onNestedPreScroll", "onNestedScroll",
        "onNestedScrollAccepted", "onStartNestedScroll", "onStopNestedScroll",),
    "content.res.FontResourcesParser": ("getType",),
}


def write_viewer_config(directory):
    groups = ",\n".join("        {" + ", ".join(map(json.dumps, (cls, *names))) + "}"
                          for cls, names in METHODS.items())
    (directory / "Core19.java").write_text(
        "package me.hegelty.kitkatwrapper;\nfinal class Core19 {\n"
        "    static final String[][] METHODS = {\n" + groups + "\n    };\n}\n")
    # This DEX is loaded only on SDK 19. Do not apply these assumptions to
    # the launcher, the wrapper or the original application's AndroidX.
    rules = [
        "-dontobfuscate",
        "-dontwarn androidx.**",
        "-dontwarn org.jetbrains.**",
        "-dontwarn kotlin.**",
        "-dontwarn kotlinx.**",
        "-dontwarn org.intellij.**",
        "-assumevalues class android.os.Build$VERSION { public static final int SDK_INT return 19; }",
        "-keep,allowoptimization class androidx.core.content.ContextKitKat$LegacyServiceMapHolder { *; }",
        "-keep,allowoptimization class androidx.lifecycle.SavedStateHandle** { *; }",
        "-keep class com.google.android.material.** { *; }",
        "-keep class android.security.keystore.** { *; }",
        "-keep,allowoptimization class androidx.core.app.KitKatNotificationBuilder { "
        "<init>(androidx.core.app.NotificationCompat$Builder); android.app.Notification build(); }",
    ]
    for cls, names in METHODS.items():
        keep = " ".join(f"static *** {method}(...);" for method in names)
        rules.append(f"-keep,allowoptimization class androidx.core.{cls}KitKat {{ {keep} }}")
    (directory / "core19.pro").write_text("\n".join(rules) + "\n")


core_jar, savedstate_jar, dest = map(Path, sys.argv[1:4])
original = b"androidx/core/app/NotificationCompatBuilder"
adapter = b"androidx/core/app/KitKatNotificationBuilder"
# Equal UTF-8 lengths preserve the class file's constant pool offsets.
assert len(original) == len(adapter)
with ZipFile(dest, "w") as out, ZipFile(core_jar) as core, ZipFile(savedstate_jar) as lifecycle:
    data = core.read(original.decode() + ".class")
    # Leave the nested helper names intact while renaming the top-level builder.
    out.writestr(adapter.decode() + ".class", re.sub(original + rb"(?!\$)", adapter, data))
    for name in ("SavedStateHandle", "SavedStateHandle$Companion", "SavedStateHandle$SavingStateLiveData"):
        entry = "androidx/lifecycle/" + name + ".class"
        out.writestr(entry, lifecycle.read(entry))

    # Keep the preverified classes in the app. Only redirect selected methods
    # to Core 1.13.0's SDK-guarded implementations under distinct class names.
    if sys.argv[4:] == ["--dexposed-viewer"]:
        write_viewer_config(dest.parent)
        for name in METHODS:
            stem = ("androidx/core/" + name.replace(".", "/")).encode()
            src, dst = stem + b"Compat", stem + b"KitKat"
            # The app's service map initializes camera2, JobScheduler and
            # other missing classes even for WINDOW_SERVICE. Keep the API 19 map.
            suffixes = ("", "$LegacyServiceMapHolder") if name == "content.Context" else ("",)
            for suffix in suffixes:
                data = core.read(src.decode() + suffix + ".class")
                data = data.replace(src + b"$LegacyServiceMapHolder", dst + b"$LegacyServiceMapHolder")
                out.writestr(dst.decode() + suffix + ".class", re.sub(src + rb"(?![a-zA-Z0-9_$])", dst, data))
