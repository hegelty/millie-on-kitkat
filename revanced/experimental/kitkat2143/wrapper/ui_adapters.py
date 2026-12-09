"""Select the AndroidX implementations used by the API 19 UI experiment."""
from pathlib import Path
import re
import sys
from zipfile import ZipFile

core_jar, savedstate_jar, dest = map(Path, sys.argv[1:])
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
