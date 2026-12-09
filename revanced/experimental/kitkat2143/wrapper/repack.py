import copy
import re
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

source, dest, manifest, dex = map(Path, sys.argv[1:])
signature = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)
with ZipFile(source) as src, ZipFile(dest, "w") as out:
    if "classes2.dex" in src.namelist():
        raise ValueError("secondary dex entry already present")
    for entry in src.infolist():
        if signature.fullmatch(entry.filename):
            continue
        data = manifest.read_bytes() if entry.filename == "AndroidManifest.xml" else src.read(entry)
        out.writestr(copy.copy(entry), data)
    entry = ZipInfo("classes2.dex")
    entry.compress_type = ZIP_DEFLATED
    out.writestr(entry, dex.read_bytes())
