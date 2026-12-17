"""Select the AndroidX implementations used by the API 19 UI experiment."""
from pathlib import Path
import re
import sys
from zipfile import ZipFile

core_jar, savedstate_jar, dest = map(Path, sys.argv[1:4])
original = b"androidx/core/app/NotificationCompatBuilder"
adapter = b"androidx/core/app/KitKatNotificationBuilder"
# Equal UTF-8 lengths preserve the class file's constant pool offsets.
assert len(original) == len(adapter)
with ZipFile(dest, "w") as out, ZipFile(core_jar) as core, ZipFile(savedstate_jar) as lifecycle:
    data = core.read(original.decode() + ".class")
    # Keep the references to the original API 20+ nested helpers. On API 19
    # those branches are never entered.
    out.writestr(adapter.decode() + ".class", re.sub(original + rb"(?!\$)", adapter, data))
    for name in ("SavedStateHandle", "SavedStateHandle$Companion", "SavedStateHandle$SavingStateLiveData"):
        entry = "androidx/lifecycle/" + name + ".class"
        out.writestr(entry, lifecycle.read(entry))

    # Keep the preverified classes in the app. Only redirect selected methods
    # to Core 1.13.0's SDK-guarded implementations under distinct class names.
    if sys.argv[4:] == ["--dexposed-viewer"]:
        for name in ("widget/CompoundButton", "widget/ImageView", "widget/TextView", "view/View",
                     "graphics/drawable/Drawable", "content/Context", "content/res/Resources",
                     "widget/EdgeEffect", "widget/PopupWindow", "widget/CheckedTextView", "view/ViewGroup",
                     "view/animation/PathInterpolator", "graphics/Paint", "os/Message"):
            stem = ("androidx/core/" + name).encode()
            src, dst = stem + b"Compat", stem + b"KitKat"
            data = core.read(src.decode() + ".class")
            out.writestr(dst.decode() + ".class", re.sub(src + rb"(?![a-zA-Z0-9_$])", dst, data))
