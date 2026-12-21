"""Pin all changed entries of the integrated reader profile, independent of ZIP metadata."""
from hashlib import sha256
import gzip
import struct
from experimental.kitkat2143.wrapper import m7a_compat
from zipfile import ZipFile

from build import ROOT, WORK
from experimental.kitkat2143.build_preview import NATIVE_FILES
from experimental.kitkat2143.compare_signing_payload import payload
from experimental.kitkat2143.verify_preview import ORIGINAL

TITLE = "Millie KitKat reader experiment"
STEM = "millie-eink-2.14.3-reader-experiment"
READER = "assets/epubViewer/dist/eink_epubjs.js"
VIEWER = "assets/epubViewer/dist/app_eink.js"
INLINE = "assets/epubViewer/dist/app_eink_inline.js"
SEARCH = "assets/searchPage/live/assets/index-legacy.js"
ENTRY_LIMIT = 1024 * 1024
OPACITY = "lib/armeabi-v7a/libframeopacity.so"
LOGIN = "res/1b.xml"
DELTAS = {"AndroidManifest.xml": "manifest", LOGIN: "login", READER: "reader", VIEWER: "viewer", SEARCH: "search"}
EXPECTED = {
    LOGIN: "1c0a494932eb5ff80c4afc7a6e1e23d0f046d9ffdda0e52196249a643ef79633",
    "assets/m7a": m7a_compat.PATCHED,
    "AndroidManifest.xml": "69a5aa3051d9f573431fffeccea97ad8221b8a213554fe7790d34caf1c324536",
    READER: "1e48b69ea0116c284a6155f593ea11608413b8d7947f2ba2f7979f083776e37f",
    VIEWER: "26f1dc20f38535720af96655a04b018fba5acf8ed4b4784fa7429b8e8fccbf54",
    INLINE: "5facd0944037e1a17e53a56d31b32a11fa5b170dafaa0bb16f51bfca6f78606f",
    SEARCH: "e903175eb42ab7167ae66330e9d88821b2adbf1c30f7a173a4c6a5b3765fbc2f",
    "assets/kitkat-androidx.dex": "2abb6b6ebdbbf964552dcb2cd54f0d0e8184e7d24c9ed45c5333cfab77319561",
    "classes2.dex": "1cdd787acc66131d84dadb6951fec442920bad8e16720ff685fe72da617f0774",
    "lib/armeabi-v7a/libconscrypt_jni.so": "ea54515c67cd123fd33d398c036849de9a57e0c148052348e828aed6381d72d0",
    "lib/armeabi-v7a/libdexposed.so": "f57ef334467258dd078929f21d2e618d185b42bb89be5bbd0ae3bd526e58cf97",
    "lib/armeabi-v7a/libsqlcipher.so": NATIVE_FILES["libsqlcipher.so"][1],
    OPACITY: "21423094818167abc78866c498cc22ea0ef5cde7559c66b0fbdd7a8185c75427",
    "res/3K.xml": "9b34f0ca7e441f4513d2a5f428598518c8dd4df33bdf58f6adddd796521f42f2",
    "res/VS.xml": "47d4a6f813ed959b8ff94eecec7a052ce5f882ddac80d19b2116f81cc84bdfc7",
    "res/yA.xml": "83ef227d1ba170158c56def43119b1ae8515fdd016909d38e326a66689c1afbf",
    "res/-k.xml": "c2830838924255ee43780adddca1ddf403f232c914db36fec2b1e23bcb8e7ad5",
    "res/AY.xml": "856627259cb7ba6e4bbc90e77673d14db4e03ec06e8ff6f154956c13b55aa351",
    "res/eH.xml": "7ddb9852f396e637e9534d4a0d0c93fdb097948c00f463d5ca9f37e3b059d240",
    "res/j7.xml": "e68dcfbbc11b9c44d103eacb2c54f2fc5f9dbfdbfd017706bb12061db51ed956",
}


def delta_inputs(read, entries):
    """Snapshot the originals before the reader script becomes a marker."""
    inputs = {path: read(path) for path in entries}
    reader, viewer = inputs[READER], inputs[VIEWER]
    if not reader or not viewer or len(reader) + len(viewer) > ENTRY_LIMIT:
        raise ValueError("Unexpected EPUB script sizes")
    inputs[VIEWER] = reader + viewer
    return inputs


def licenses():
    # The SQLCipher preview is a prerequisite of the wrapper build.
    files = {}
    pinned = {key: digest for key, digest in NATIVE_FILES.values() if key.startswith("META-INF/licenses/")}
    notice = "META-INF/licenses/NOTICE"
    pinned[notice] = "80c2ffea0b80af012fa9a8b7990355b2956f2ead0a676817bd05126fbe29128e"
    with ZipFile(WORK / "millie-eink-2.14.3-kitkat-experiment.1.rvp") as preview:
        for path, expected in pinned.items():
            files[path] = preview.read(path)
            if sha256(files[path]).hexdigest() != expected:
                raise ValueError(f"Unexpected preview license: {path}")
    for name in ("Conscrypt-LICENSE", "Conscrypt-NOTICE"):
        files[f"META-INF/licenses/{name}"] = (ROOT / "licenses" / name).read_bytes()
    files[notice] += (b"Conscrypt 2.5.2, AndroidX Core 1.13.0, lifecycle-viewmodel-savedstate 2.8.1, "
                      b"Dexposed 0.1.1. See Conscrypt-LICENSE for Apache License 2.0.\n")
    return files


def fixed_size_delta(before, after):
    """Encode only the differing runs of a pair of pinned, same-length inputs."""
    if len(before) != len(after) or not 0 < len(before) <= 4 * 1024 * 1024:
        raise ValueError("Unexpected size for fixed-size delta")
    data = bytearray(b"MDLT01") + sha256(before).digest() + sha256(after).digest()
    data += struct.pack(">II", len(before), len(after))
    start = 0
    while start < len(before):
        same = before[start] == after[start]
        end = start + 1
        while end < len(before) and (before[end] == after[end]) == same:
            end += 1
        if same:
            data += struct.pack(">BII", 0, start, end - start)
        else:
            data += struct.pack(">BI", 1, end - start) + after[start:end]
        if len(data) > 1024:
            raise ValueError("Refusing a bulk replacement")
        start = end
    return gzip.compress(data + b"\xff", mtime=0)


def inline_delta(viewer, make_delta):
    # The bridge is already in the patched viewer. Reuse it in both
    # profiles without shipping another copy of the original script.
    bridge = viewer.read(INLINE)
    if sha256(bridge).hexdigest() != EXPECTED[INLINE]:
        raise ValueError("Unexpected inline viewer bridge")
    return make_delta(viewer.read(VIEWER), bridge, 12)


def entries(base, target, make_delta):
    data = licenses()
    properties = []
    with ZipFile(base) as source, ZipFile(target) as viewer:
        old, new = payload(source), payload(viewer)
        if len(old) != 1359 or len(new) != 1365 or old - new or INLINE in old or OPACITY in old or not DELTAS.keys() <= old:
            raise ValueError("Unexpected stock or reader APK layout")
        if not EXPECTED.keys() <= new:
            raise ValueError("Missing viewer entries")
        inputs = delta_inputs(source.read, DELTAS)
        for path in sorted(new):
            if path == INLINE:
                data["epub2143/inline.delta.gz"] = inline_delta(viewer, make_delta)
                continue
            if path not in EXPECTED:
                if path not in old or viewer.read(path) != source.read(path):
                    raise ValueError(f"Unexpected change outside the reader profile: {path}")
                continue
            result = viewer.read(path)
            if sha256(result).hexdigest() != EXPECTED[path]:
                raise ValueError(f"Unexpected viewer build: {path}")
            if path == "assets/m7a":
                original = source.read(path)
                if sha256(original).hexdigest() != m7a_compat.ORIGINAL:
                    raise ValueError("Unexpected original asset")
                properties += [f"before.{path}={m7a_compat.ORIGINAL}", f"after.{path}={EXPECTED[path]}"]
                data["epub2143/compat.delta.gz"] = fixed_size_delta(
                    m7a_compat.decrypt(original)[0], m7a_compat.decrypt(result)[0])
            elif path in DELTAS:
                data[f"epub2143/{DELTAS[path]}.delta.gz"] = make_delta(inputs[path], result)
            else:
                if path in old:
                    properties.append(f"before.{path}={sha256(source.read(path)).hexdigest()}")
                properties.append(f"after.{path}={EXPECTED[path]}")
                data[f"epub2143/files/{path}.bin"] = result
    data["epub2143/payload.properties"] = "\n".join(properties).encode("ascii")
    return data
