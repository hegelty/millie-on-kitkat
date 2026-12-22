"""The previous stable bundle and the development reader have different file sets."""
from io import BytesIO
import unittest
from zipfile import ZipFile

import verify_output as output
from build import READER_DATA, ROOT, VERSION


class PublishedTests(unittest.TestCase):
    def test_checked_in_bundles(self):
        current = ROOT / "dist" / f"millie-eink-patches-{VERSION}.rvp"
        self.assertEqual(output.published_hashes(current), output.stock.EXPECTED)
        old = ROOT / "dist/millie-eink-patches-0.3.8.rvp"
        former = set(output.stock.EXPECTED) - {output.stock.INLINE, output.stock.SEARCH, output.stock.OPACITY}
        self.assertEqual(set(output.published_hashes(old)), former)

    def test_invalid_headers_properties_and_missing_entries(self):
        with ZipFile(READER_DATA) as base:
            original = {n: base.read(n) for n in base.namelist()}
        meta = "epub2143/payload.properties"
        for name, data in (
                (meta, original[meta] * 2),
                (meta, original[meta] + b"\nafter.fake=bad\n"),
                ("epub2143/inline.delta.gz", None),
                ("epub2143/search.delta.gz", None),
                ("epub2143/reader.delta.gz", b"bad")):
            with self.subTest(entry=name):
                buf = BytesIO()
                with ZipFile(buf, "w") as bundle:
                    for path, content in {**original, name: data}.items():
                        if content is not None:
                            bundle.writestr(path, content)
                with self.assertRaises((OSError, ValueError)):
                    output.published_hashes(buf)
