import copy
import re
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

args = sys.argv[1:]
sqlcipher = None
if len(args) >= 2 and args[-2] == "--sqlcipher":
    sqlcipher = Path(args[-1])
    args = args[:-2]
source, dest, manifest, dex, *additions = map(Path, args)
if len(additions) == 3:  # Original positional interface.
    sqlcipher = additions.pop()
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
    if additions:
        lib = "lib/armeabi-v7a/libdexposed.so"
        if lib in src.namelist():
            raise ValueError(f"native entry already present: {lib}")
        out.writestr(ZipInfo(lib), additions[0].read_bytes(), ZIP_DEFLATED)
    if len(additions) >= 2:
        asset = "assets/kitkat-androidx.dex"
        if asset in src.namelist():
            raise ValueError(f"AndroidX adapter already present: {asset}")
        out.writestr(ZipInfo(asset), additions[1].read_bytes(), ZIP_DEFLATED)
