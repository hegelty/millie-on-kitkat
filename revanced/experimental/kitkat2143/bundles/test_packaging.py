import hashlib
from pathlib import Path
from subprocess import CompletedProcess
import tempfile
import unittest
from unittest.mock import patch
import warnings
from zipfile import ZIP_DEFLATED, ZipFile

import build_bundles as builder
import package_bundles as package
import verify_output as output


def digest(data):
    return hashlib.sha256(data).hexdigest()


class BuilderTests(unittest.TestCase):
    def test_signed_output_checked_before_reapplication(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            tools = root / "tools"
            for stem, title in ((builder.STEM, builder.PATCH), (builder.stock.STEM, builder.stock.TITLE)):
                bundle = root / f"{stem}.rvp"
                success = f'"{title}" succeeded'.encode()
                with (self.subTest(stem=stem), patch.object(builder, "compare") as compare,
                      patch.object(builder.subprocess, "run", side_effect=[
                          CompletedProcess([], 0, success), None, None,
                          CompletedProcess([], 0, b"already updated")]) as run):
                    builder.test_bundle(bundle, root / "base", root / "target", title, tools)
                    apply, align, verify, retry = run.call_args_list
                    command = apply.args[0]
                    result = command[-2]
                    self.assertEqual(command[1:9], ["-jar", builder.CLI, "patch", "-p", bundle,
                                                    "--exclusive", "-e", title])
                    self.assertIn("--keystore", command)
                    self.assertEqual(align.args[0], [tools / "zipalign", "-c", "4", result])
                    self.assertEqual(verify.args[0], [tools / "apksigner", "verify", "--min-sdk-version", "19", result])
                    self.assertTrue(align.kwargs["check"] and verify.kwargs["check"])
                    compare.assert_called_once_with(root / "target", result)
                    self.assertEqual(retry.args[0][:-2], command[:-2])
                    self.assertEqual(retry.args[0][-1], result)

    def test_reapplication_requires_explicit_rejection(self):
        success = f'"{builder.PATCH}" succeeded'.encode()
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for message in (b"", b"unrelated failure", success + b" already updated"):
                with (self.subTest(message=message), patch.object(builder, "compare"),
                      patch.object(builder.subprocess, "run", side_effect=[
                          CompletedProcess([], 0, success), CompletedProcess([], 0, message)]),
                      self.assertRaisesRegex(ValueError, "Reapplication")):
                    builder.test_bundle(root / "test.rvp", root / "base", root / "target", builder.PATCH, None)


class PackagingTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.files = {name: package.encode({"classes.dex": name.encode(),
                                           "epub2143/viewer.delta.gz": Path(name).stem.encode()})
                      for name in package.NAMES}
        self.doc = self.checksums()
        for name, data in self.files.items():
            (self.root / name).write_bytes(data)
        self.archive = self.root / "patches.zip"

    def checksums(self):
        return "".join(f"| `{name}` | `{digest(data)}` |\n" for name, data in self.files.items())

    def test_only_two_profiles_from_reused_directory(self):
        expected = sorted([f"{package.STEM}.rvp", f"{package.stock.STEM}.rvp"])
        stale = [self.root / f"{stem}.old" for stem in (package.STEM, package.stock.STEM)]
        stale.append(self.root / "other.rvp")
        for path in stale:
            path.write_bytes(b"stale")
        package.create(self.archive, self.doc, self.root)
        with ZipFile(self.archive) as archive:
            self.assertEqual(archive.namelist(), [*expected, "README.md", "SHA256SUMS"])
            sums = archive.read("SHA256SUMS").decode().splitlines()
            self.assertEqual([line.split("  ")[1] for line in sums], [*expected, "README.md"])
        for path in stale:
            self.assertEqual(path.read_bytes(), b"stale")

    def test_reject_duplicate_extra_and_stale_checksum_rows(self):
        for name in (package.NAMES[0], "extra.rvp", package.STEM + ".old"):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "two ReVanced"):
                package.contents(self.doc + f"| `{name}` | `{digest(b'old')}` |\n", self.files.get)

    def test_patch_data_must_be_present_and_unique_in_each_profile(self):
        for name in package.NAMES:
            with self.subTest(name=name):
                original = self.files[name]
                self.files[name] = package.encode({"classes.dex": b"alone"})
                with self.assertRaisesRegex(ValueError, "Missing viewer"):
                    package.contents(self.checksums(), self.files.get)
                path = self.root / name
                with warnings.catch_warnings(), ZipFile(path, "a") as bundle:
                    warnings.simplefilter("ignore", UserWarning)
                    bundle.writestr("epub2143/viewer.delta.gz", b"duplicate")
                self.files[name] = path.read_bytes()
                with self.assertRaisesRegex(ValueError, "duplicate"):
                    package.contents(self.checksums(), self.files.get)
                self.files[name] = original

    def test_reproducible_and_no_overwrite(self):
        first = package.create(self.archive, self.doc, self.root)
        other = self.root / "new.zip"
        self.assertEqual(package.create(other, self.doc, self.root), first)
        self.assertEqual(self.archive.read_bytes(), other.read_bytes())
        dest = self.root / "out"
        self.assertEqual(package.verify(self.archive, self.doc, dest), first)
        for name in [*package.NAMES, "README.md"]:
            self.assertIn(f"{digest((dest / name).read_bytes())}  {name}\n", (dest / "SHA256SUMS").read_text())
        with self.assertRaises(FileExistsError):
            package.create(self.archive, self.doc, self.root)
        with self.assertRaises(FileExistsError):
            package.verify(self.archive, self.doc, dest)

    def test_wrong_version_and_missing_checksum(self):
        (self.root / package.NAMES[0]).write_bytes(b"other build")
        with self.assertRaisesRegex(ValueError, "differs"):
            package.create(self.archive, self.doc, self.root)
        with self.assertRaisesRegex(ValueError, "two ReVanced"):
            package.create(self.archive, "", self.root)
        self.assertFalse(self.archive.exists())

    def test_untrusted_archive_cannot_override_commit(self):
        files = package.contents(self.doc, self.files.get)
        dest = self.root / "extracted"
        for changes in ({"SHA256SUMS": b"bad"}, {"README.md": b"other revision"},
                        {"extra": b"unexpected"}, {package.NAMES[0]: b"bad", "SHA256SUMS": b"bad"}):
            with self.subTest(paths=list(changes)):
                self.archive.write_bytes(package.encode({**files, **changes}))
                with self.assertRaises(ValueError):
                    package.verify(self.archive, self.doc, dest)
                self.assertFalse(dest.exists())

    def test_noncanonical_compression_rejected_before_extraction(self):
        files = package.contents(self.doc, self.files.get)
        with ZipFile(self.archive, "w", compression=ZIP_DEFLATED) as archive:
            for name, data in files.items():
                archive.writestr(name, data)
        with self.assertRaisesRegex(ValueError, "uncompressed"):
            package.verify(self.archive, self.doc)

    def test_links_are_bound_to_full_commit(self):
        commit = "1" * 40
        with patch.object(package.subprocess, "check_output",
                          side_effect=[commit.encode(), b"revision=$(git rev-parse HEAD)\n"
                                                        b"[build](../README.md#build) [site](https://example.org)"]):
            doc = package.release_readme("1111111")
        self.assertIn(f"revision={commit}", doc)
        self.assertIn(f"/blob/{commit}/revanced/experimental/kitkat2143/README.md#build)", doc)
        self.assertIn("[site](https://example.org)", doc)


class OutputTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.source = Path(temp.name) / "source.apk"
        self.result = Path(temp.name) / "result.apk"
        self.base = {"classes.dex": b"same", "reader.js": b"old", "META-INF/CERT.SF": b"old"}
        self.patched = {"classes.dex": b"same", "reader.js": b"updated", "classes2.dex": b"added",
                        output.stock.OPACITY: b"synthetic-armv7-library",
                        "META-INF/NEW.RSA": b"new"}
        self.write(self.source, self.base)
        self.original = digest(self.source.read_bytes())
        self.expected = {name: digest(self.patched[name]) for name in
                         ("reader.js", "classes2.dex", output.stock.OPACITY)}

    @staticmethod
    def write(path, entries):
        with ZipFile(path, "w") as apk:
            for name, data in entries.items():
                apk.writestr(name, data)

    def check_stock(self):
        with patch.multiple(output.stock, ORIGINAL=self.original, EXPECTED=self.expected):
            return output.verify(self.source, self.result)

    def test_signatures_ignored_and_profile_selected_by_input(self):
        self.write(self.result, self.patched)
        self.assertEqual(self.check_stock(), (output.stock.STEM, 4, 1, 2))
        with self.assertRaisesRegex(ValueError, "Expected the original"):
            output.verify(self.source, self.result)
        self.patched.pop("classes2.dex")
        self.write(self.result, self.patched)
        with patch.multiple(output, COLUMNS=self.original,
                            UPDATE={"reader.js": digest(b"updated"),
                                    output.stock.OPACITY: self.expected[output.stock.OPACITY]}):
            self.assertEqual(output.verify(self.source, self.result), (output.STEM, 3, 1, 1))

    def test_wrong_or_extra_entries_rejected(self):
        for changes in ({"classes.dex": b"changed"}, {"reader.js": b"old"}, {"classes2.dex": b"bad"},
                        {output.stock.OPACITY: b"tampered"},
                        {"extra": b"unexpected"}):
            with self.subTest(paths=list(changes)):
                self.write(self.result, {**self.patched, **changes})
                with self.assertRaises(ValueError):
                    self.check_stock()
        self.patched.pop("classes2.dex")
        self.write(self.result, self.patched)
        with self.assertRaisesRegex(ValueError, "entry set"):
            self.check_stock()
        self.patched["classes2.dex"] = b"added"
        self.patched.pop(output.stock.OPACITY)
        self.write(self.result, self.patched)
        with self.assertRaisesRegex(ValueError, "entry set"):
            self.check_stock()

    def test_duplicate_rejected(self):
        self.write(self.result, self.patched)
        with warnings.catch_warnings(), ZipFile(self.result, "a") as apk:
            warnings.simplefilter("ignore", UserWarning)
            apk.writestr("reader.js", b"updated")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.check_stock()
        self.write(self.result, self.patched)
        with warnings.catch_warnings(), ZipFile(self.result, "a") as apk:
            warnings.simplefilter("ignore", UserWarning)
            apk.writestr(output.stock.OPACITY, b"duplicate")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.check_stock()


if __name__ == "__main__":
    unittest.main()
