import copy
import hashlib
import re
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


args = sys.argv[1:]
sqlcipher = None
resources = {}
viewer_script = None
viewer_marker = None
viewer_inline = None
kitkat_search = False
native_entries = []
asset_entries = []
plain = []
index = 0
while index < len(args):
    flag = args[index]
    if flag == "--kitkat-search":
        kitkat_search = True
        index += 1
    elif flag in ("--native", "--asset", "--sqlcipher", "--epub-drawables", "--epub-js",
                  "--epub-marker", "--epub-inline", "--login-layout"):
        path = Path(args[index + 1])
        if flag == "--native":
            native_entries.append((path.name, path))
        elif flag == "--asset":
            asset_entries.append((path.name, path))
        elif flag == "--epub-js":
            viewer_script = path.read_bytes()
        elif flag == "--epub-marker":
            viewer_marker = path.read_bytes()
        elif flag == "--epub-inline":
            viewer_inline = path
        elif flag == "--login-layout":
            resources["res/1b.xml"] = path.read_bytes()
        elif flag == "--epub-drawables":
            with ZipFile(path) as shapes:
                resources["res/3K.xml"] = shapes.read("res/drawable/icon_download_24_2.xml")
                resources["res/yA.xml"] = shapes.read("res/drawable/viewer_epub_img_close.xml")
                resources["res/VS.xml"] = shapes.read("res/drawable/foldmark.xml")
                resources["res/-k.xml"] = shapes.read("res/drawable/ic_theme.xml")
                resources["res/j7.xml"] = shapes.read("res/drawable/ic_check.xml")
                resources["res/AY.xml"] = shapes.read("res/drawable/viewer_epub_default_thumb.xml")
                resources["res/eH.xml"] = shapes.read("res/drawable/viewer_epub_seekbar_history_thumb.xml")
        else:
            sqlcipher = path
        index += 2
    else:
        plain.append(args[index])
        index += 1

source, dest, manifest, dex, *positional = map(Path, plain)
if viewer_marker is not None or viewer_inline is not None:
    if not viewer_marker or not viewer_script or not viewer_inline or not viewer_inline.stat().st_size:
        raise ValueError("EPUB marker requires both viewer scripts")
    asset_entries.append(("epubViewer/dist/app_eink_inline.js", viewer_inline))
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
    expected = {
        "res/1b.xml": "51852cd3e311e6ecdf4d6666d91b72559d30dc30a1c0a463f80b020b007e6fdf",
        "res/3K.xml": "34b663104c4d6ba0923b44352f0e0831f4f132dafbdd3b1b19934522bf19889c",
        "res/yA.xml": "e310c0fa8e6603cb7008c16c217d0b6cf9eb2f92e2049636e3697e84797fd01a",
        "res/VS.xml": "b9d37d0b1ed9e34d314c05e25f5c724180178befd13e7d5aee13b7cbb7bc2788",
        "res/-k.xml": "09324d38bba3e4c154239eda404acdff334cb155948682a0f6abc1bb767964e6",
        "res/j7.xml": "7031532ade9f7013b81056a1dce8288e624a9d220441a13655bdd74d1036ee38",
        "res/AY.xml": "de40167ce8cd8287be4c9b81c5ccfc019dcc64cf2a031555407c8762ef9b4351",
        "res/eH.xml": "accab5661aa4820746d17663c1819e90fd1eaba6048d0661b0b3e7fba6d8613c",
    }
    for name in resources:
        if hashlib.sha256(src.read(name)).hexdigest() != expected[name]:
            raise ValueError(f"Unexpected layout or drawable resource: {name}")
    if kitkat_search:
        from search_compat import ASSET_PATH, patch_search_asset
        if src.namelist().count(ASSET_PATH) != 1:
            raise ValueError("Expected exactly one legacy search bundle")
        resources[ASSET_PATH] = patch_search_asset(src.read(ASSET_PATH))
    for entry in src.infolist():
        if signature.fullmatch(entry.filename):
            continue
        data = manifest.read_bytes() if entry.filename == "AndroidManifest.xml" else src.read(entry)
        if entry.filename in resources:
            data = resources[entry.filename]
        if viewer_script and entry.filename == "assets/epubViewer/dist/app_eink.js":
            data = viewer_script
        if viewer_marker and entry.filename == "assets/epubViewer/dist/eink_epubjs.js":
            data = viewer_marker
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
