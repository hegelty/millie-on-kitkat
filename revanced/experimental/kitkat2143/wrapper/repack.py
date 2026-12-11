import copy
import re
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


args = sys.argv[1:]
sqlcipher = None
native_entries = []
asset_entries = []
plain = []
index = 0
while index < len(args):
    flag = args[index]
    if flag in ("--native", "--asset", "--sqlcipher"):
        path = Path(args[index + 1])
        if flag == "--native":
            native_entries.append((path.name, path))
        elif flag == "--asset":
            asset_entries.append((path.name, path))
        else:
            sqlcipher = path
        index += 2
    else:
        plain.append(args[index])
        index += 1

source, dest, manifest, dex, *positional = map(Path, plain)
if positional:
    native_entries.append(("libdexposed.so", positional[0]))
if len(positional) >= 2:
    asset_entries.append(("kitkat-androidx.dex", positional[1]))
if len(positional) >= 3:
    sqlcipher = positional[2]

signature = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)
with ZipFile(source) as src, ZipFile(dest, "w") as out:
    if "classes2.dex" in src.namelist():
        raise ValueError("secondary dex entry already present")
    for entry in src.infolist():
        if signature.fullmatch(entry.filename):
            continue
        data = manifest.read_bytes() if entry.filename == "AndroidManifest.xml" else src.read(entry)
        if sqlcipher is not None and entry.filename == "lib/armeabi-v7a/libsqlcipher.so":
            data = sqlcipher.read_bytes()
        out.writestr(copy.copy(entry), data)
    entry = ZipInfo("classes2.dex")
    entry.compress_type = ZIP_DEFLATED
    out.writestr(entry, dex.read_bytes())
    for name, path in native_entries:
        target = "lib/armeabi-v7a/" + name
        if target in src.namelist():
            raise ValueError(f"native entry already present: {target}")
        out.writestr(ZipInfo(target), path.read_bytes(), ZIP_DEFLATED)
    for name, path in asset_entries:
        target = "assets/" + name
        if target in src.namelist():
            raise ValueError(f"asset entry already present: {target}")
        out.writestr(ZipInfo(target), path.read_bytes(), ZIP_DEFLATED)
