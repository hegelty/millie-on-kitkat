from contextlib import nullcontext
import gzip
from hashlib import sha256
import unittest
from unittest.mock import patch

import build_bundles as bundles
import stock
import verify_output


LICENSE = b"/*! For license information please see ePub.js.LICENSE.txt */\n"
MARKER = LICENSE + b"window.__kkEpub2143=300;"
OPACITY_BYTES = b"synthetic-armv7-library"
READER = LICENSE + b"window.openBook = function() { return 'old'; };\r\n"
VIEWER = b"window.showPage = function(page) { return page + 1; };"
MERGED = READER.replace(b"old", b"new") + b"\n" + VIEWER.replace(b"+ 1", b"+ 2")


class Archive(dict):
    namelist = dict.keys
    read = dict.__getitem__


class DeltaTests(unittest.TestCase):
    def test_marker_pin(self):
        self.assertEqual(len(MARKER), 86)
        self.assertEqual(verify_output.UPDATE["assets/epubViewer/dist/eink_epubjs.js"], sha256(MARKER).hexdigest())

    def test_both_profiles_use_original_scripts(self):
        original = Archive({f"same/{i}": b"-" for i in range(1359 - len(bundles.ENTRIES))})
        controls = {"assets/kitkat-androidx.dex", "res/3K.xml", "res/VS.xml", "res/yA.xml"}
        original.update({path: b"control-v1" for path in controls})
        original.update({stock.LOGIN: b"login-old", "AndroidManifest.xml": b"manifest-v1",
                         "classes2.dex": b"runtime-v1", stock.READER: READER, stock.VIEWER: VIEWER,
                         stock.SEARCH: b"search-startPage-old"})
        additions = {f"added/{i}": b"+" for i in range(4)}
        columns = Archive({**original, **additions, stock.VIEWER: b"/* columns */" + VIEWER})
        changed = {stock.LOGIN: b"login-new", "AndroidManifest.xml": b"manifest-v2",
                   "classes2.dex": b"runtime-v2", stock.READER: MARKER, stock.VIEWER: MERGED,
                   stock.INLINE: VIEWER.replace(b"+ 1", b"+ 2"), stock.SEARCH: b"search-startPage-new"}
        changed.update({path: b"control-v2" for path in controls})
        changed[stock.OPACITY] = OPACITY_BYTES
        target = Archive({**columns, **changed})
        expected = {name: sha256(data).hexdigest() for name, data in (changed | additions).items()}
        with (
            patch.object(stock, "ZipFile", nullcontext),
            patch.object(bundles, "ZipFile", nullcontext),
            patch.object(stock, "licenses", return_value={}),
            patch.object(stock, "EXPECTED", expected),
            patch.object(bundles, "check_file") as check,
        ):
            standalone = stock.entries(original, target, bundles.make_delta)
            update = bundles.updates(columns, target)
            check.assert_called_once_with(columns, bundles.COLUMNS)
            self.assertEqual(standalone["epub2143/inline.delta.gz"], update["epub2143/inline.delta.gz"])
            self.assertEqual(standalone[f"epub2143/files/{stock.OPACITY}.bin"], OPACITY_BYTES)
            self.assertEqual(update[f"epub2143/files/{stock.OPACITY}.bin"], OPACITY_BYTES)
            with self.assertRaisesRegex(ValueError, "Unexpected stock or reader APK layout"):
                stock.entries(Archive({**original, stock.OPACITY: b"collision"}), target, bundles.make_delta)
            with self.assertRaisesRegex(ValueError, "Unexpected stock or reader APK layout"):
                stock.entries(original, Archive({k: v for k, v in target.items() if k != stock.OPACITY}), bundles.make_delta)
            with self.assertRaisesRegex(ValueError, "Unexpected viewer build"):
                stock.entries(original, Archive({**target, stock.OPACITY: b"tampered"}), bundles.make_delta)
            with self.assertRaisesRegex(ValueError, "Unexpected input layout"):
                bundles.updates(Archive({**columns, stock.OPACITY: b"collision"}), target)
            with self.assertRaisesRegex(ValueError, "Unexpected input layout"):
                bundles.updates(columns, Archive({k: v for k, v in target.items() if k != stock.OPACITY}))
            with self.assertRaisesRegex(ValueError, "Unexpected frame opacity library"):
                bundles.updates(columns, Archive({**target, stock.OPACITY: b"tampered"}))
            for invalid in (Archive(columns), Archive(target)):
                invalid[stock.INLINE] = b"unexpected bridge"
                with self.assertRaises(ValueError):
                    bundles.updates(columns, invalid)
                with self.assertRaises(ValueError):
                    stock.entries(original, invalid, bundles.make_delta)
            with self.assertRaisesRegex(ValueError, "Unexpected input layout"):
                bundles.updates(target, target)

        for base, entries, files in ((original, stock.DELTAS, standalone), (columns, bundles.ENTRIES, update)):
            with self.subTest(profile=entries):
                login = files["epub2143/login.delta.gz"]
                self.assertEqual(bundles.apply_delta(base[stock.LOGIN], login), target[stock.LOGIN])
                with self.assertRaisesRegex(ValueError, "already updated"):
                    bundles.apply_delta(b"other-layout", login)
                reader = files["epub2143/reader.delta.gz"]
                viewer = files["epub2143/viewer.delta.gz"]
                self.assertEqual(reader, bundles.make_delta(READER, MARKER, block=4))
                self.assertNotIn(LICENSE, gzip.decompress(reader))
                self.assertEqual(bundles.apply_delta(READER + base[stock.VIEWER], viewer), MERGED)
                inline = files["epub2143/inline.delta.gz"]
                self.assertEqual(bundles.apply_delta(MERGED, inline), target[stock.INLINE])
                with self.assertRaisesRegex(ValueError, "already updated"):
                    bundles.apply_delta(base[stock.VIEWER], inline)
                search = files["epub2143/search.delta.gz"]
                self.assertEqual(bundles.apply_delta(base[stock.SEARCH], search), target[stock.SEARCH])
                with self.assertRaisesRegex(ValueError, "already updated"):
                    bundles.apply_delta(target[stock.SEARCH], search)
                for path in (stock.READER, stock.VIEWER, stock.INLINE, stock.SEARCH):
                    self.assertNotIn(f"epub2143/files/{path}.bin", files)

                staged = bundles.apply_deltas(base.read, files, entries)
                self.assertEqual(staged, bundles.apply_deltas(base.get, files, entries))
                self.assertEqual(staged, {path: target[path] for path in (*entries, stock.INLINE)})
                conflict = {**base, stock.INLINE: b"unexpected bridge"}
                with self.assertRaisesRegex(ValueError, "Unexpected inline viewer bridge"):
                    bundles.apply_deltas(conflict.get, files, entries)
                self.assertEqual(base[stock.READER], READER)
                with self.assertRaisesRegex(ValueError, "already updated"):
                    bundles.apply_delta(MARKER + base[stock.VIEWER], viewer)
                with self.assertRaisesRegex(ValueError, "already updated"):
                    bundles.apply_deltas(staged.get, files, entries)

    def test_one_third_literal_limit(self):
        delta = bundles.make_delta(b"abcd", b"abcd12")
        self.assertEqual(bundles.apply_delta(b"abcd", delta), b"abcd12")
        with self.assertRaisesRegex(ValueError, "bulk replacement"):
            bundles.make_delta(b"abcd", b"abcd123")

    def test_only_pinned_androidx_output_can_replace_most_bytes(self):
        adapter = b"our compiled widget adapters"
        with patch.dict(stock.EXPECTED, {"assets/kitkat-androidx.dex": sha256(adapter).hexdigest()}):
            before = b"old dex"
            self.assertEqual(bundles.apply_delta(before, bundles.make_delta(before, adapter)), adapter)
            with self.assertRaisesRegex(ValueError, "bulk replacement"):
                bundles.make_delta(before, adapter + b"!")

    def test_corrupt_or_incomplete_delta_rejected(self):
        raw = gzip.decompress(bundles.make_delta(READER, MARKER))
        for bad in (raw[:-1], raw + b"extra", raw[:-2] + b"!\xff"):
            with self.assertRaises(ValueError):
                bundles.apply_delta(READER, gzip.compress(bad))


if __name__ == "__main__":
    unittest.main()
