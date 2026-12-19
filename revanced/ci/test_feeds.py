import hashlib
import io
import zipfile
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import publish_feeds as feeds


def contents(version):
    data = {
        "patches.json": json.dumps({"version": version, "created_at": "2026-12-07T00:00:00",
                                    "download_url": "https://example.invalid/ignored"}).encode(),
        "CHANGELOG.md": f"## {version} (2026-12-07)\n[Info](README.md)".encode(),
    }
    hashes = []
    for ext in (["rvp"] if version == "0.2.7" else ["rvp", "mpp"]):
        file = f"millie-eink-patches-{version}.{ext}"
        payload = file.encode()
        if ext == "mpp":
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w") as archive:
                archive.writestr("classes.dex", b"dex\n039")
            payload = buf.getvalue()
        data["revanced/dist/" + file] = payload
        hashes.append(f"{hashlib.sha256(payload).hexdigest()}  {file}")
    data["revanced/dist/SHA256SUMS"] = "\n".join(hashes).encode()
    return data


def release(version, morphe=False):
    return {"tag_name": "v" + version, "prerelease": False, "draft": False,
            "assets": [{"name": f"millie-eink-patches-{version}.{ext}"}
                       for ext in (["rvp", "mpp"] if morphe else ["rvp"])]}


class Channels(unittest.TestCase):
    def setUp(self):
        self.release = contents("0.2.7")
        self.dev = contents("0.3.0")
        self.refs = {"refs/tags/v0.2.7": self.release, "refs/remotes/origin/dev": self.dev}
        mock = patch.object(feeds, "read_ref", side_effect=lambda ref, path: self.refs[ref][path])
        mock.start()
        self.addCleanup(mock.stop)
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.site = Path(folder.name)

    def read(self, path):
        return json.loads((self.site / path).read_text())

    def test_independent_versions_and_shared_history(self):
        feeds.publish(release("0.2.7"), self.site)
        stable = self.read("patches.json")
        dev = self.read("dev/patches.json")
        self.assertEqual(stable["version"], "0.2.7")
        self.assertIn("/releases/download/v0.2.7/millie-eink-patches-0.2.7.rvp", stable["download_url"])
        self.assertIn("/blob/v0.2.7/README.md", stable["description"])
        self.assertEqual(dev["version"], "0.3.0")
        self.assertIn("/dev/revanced/dist/millie-eink-patches-0.3.0.rvp", dev["download_url"])
        self.assertIn("/blob/dev/README.md", dev["description"])
        self.assertTrue(self.read("dev/patches-bundle.json")["download_url"].endswith(
            "/dev/revanced/dist/millie-eink-patches-0.3.0.mpp"))
        self.assertFalse((self.site / "patches-bundle.json").exists())
        self.assertEqual([row["version"] for row in self.read("v5/patches/history")], ["0.3.0", "0.2.7"])

    def test_morphe_only_update(self):
        override = {"version": "0.3.2", "description": "Reader", "created_at": "2026-12-16T00:00:00"}
        metadata = json.loads(self.dev["patches.json"])
        self.dev["patches.json"] = json.dumps(dict(metadata, morphe=override)).encode()
        with self.assertRaises(ValueError):  # Old MPP still in checksums
            feeds.publish(release("0.2.7"), self.site)
        dist = "revanced/dist/"
        self.dev[dist + "millie-eink-patches-0.3.2.mpp"] = self.dev.pop(dist + "millie-eink-patches-0.3.0.mpp")
        sums = dist + "SHA256SUMS"
        self.dev[sums] = self.dev[sums].replace(b"0.3.0.mpp", b"0.3.2.mpp")
        feeds.publish(release("0.2.7"), self.site)
        dev = self.read("dev/patches.json")
        self.assertNotIn("morphe", dev)
        self.assertEqual(dev["version"], "0.3.0")
        bundle = self.read("dev/patches-bundle.json")
        self.assertTrue(bundle.pop("download_url").endswith("/dev/revanced/dist/millie-eink-patches-0.3.2.mpp"))
        self.assertEqual(bundle, override)

    def test_release_promotion_keeps_dev_url_and_one_history_entry(self):
        index = self.site / "index.html"
        index.write_text('<p id="morphe-stable">pending</p>')
        self.refs["refs/tags/v0.3.0"] = self.dev
        feeds.publish(release("0.3.0", morphe=True), self.site)
        self.assertEqual(len(self.read("v5/patches/history")), 1)
        self.assertIn("/releases/download/v0.3.0/", self.read("patches.json")["download_url"])
        self.assertIn("/dev/", self.read("dev/patches.json")["download_url"])

        self.assertTrue(self.read("patches-bundle.json")["download_url"].endswith(
            "/releases/download/v0.3.0/millie-eink-patches-0.3.0.mpp"))
        self.assertIn('href="/patches-bundle.json"', index.read_text())
        feeds.publish(release("0.3.0"), self.site)
        self.assertNotIn('href="/patches-bundle.json"', index.read_text())
        self.assertFalse((self.site / "patches-bundle.json").exists())

    def test_prerelease_draft_or_missing_asset(self):
        for values in [{"draft": True}, {"prerelease": True}, {"assets": []}]:
            with self.subTest(values=values), self.assertRaises(ValueError):
                feeds.publish(dict(release("0.2.7"), **values), self.site)

    def test_invalid_tag_or_mismatched_release(self):
        self.refs["refs/tags/v0.3.0"] = self.release
        for tag in ["dev", "main", "v0.3.0", "v0.3.0-beta"]:
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                feeds.stable_channel(tag)

    def test_corrupt_dev_cannot_publish_partial_site(self):
        self.dev["revanced/dist/millie-eink-patches-0.3.0.rvp"] = b"corrupt"
        with self.assertRaises(ValueError):
            feeds.publish(release("0.2.7"), self.site)
        self.assertFalse((self.site / "patches.json").exists())

    def test_missing_or_duplicate_checksums(self):
        path = "revanced/dist/SHA256SUMS"
        first = self.dev[path].splitlines()[0]
        for rows in ([], [first], [first, first]):
            self.dev[path] = b"\n".join(rows)
            with self.assertRaises(ValueError):
                feeds.load_channel("dev")


class AndroidBundle(unittest.TestCase):
    def test_dev_reader_and_legacy_entry_points(self):
        metadata = json.loads((feeds.REPO / "patches.json").read_text())
        for extension, info, suffix in (("rvp", metadata, ""), ("mpp", metadata["morphe"], "Morphe")):
            version = info["version"]
            path = feeds.REPO / "revanced/dist" / f"millie-eink-patches-{version}.{extension}"
            with self.subTest(bundle=path.name), zipfile.ZipFile(path) as archive:
                self.assertIn(f"Version: {version}\r\n", archive.read("META-INF/MANIFEST.MF").decode())
                dex = archive.read("classes.dex")
                for marker in ("2.14.3.0", "2.4.0.0", "getEpubPatch", "res/1b.xml",
                               "getMillieKitKatTlsPatch" + suffix, "getMillieEpubTouchPatch" + suffix):
                    self.assertIn(marker.encode(), dex, marker)
                self.assertTrue(archive.read("epub2143/payload.properties"))
                self.assertTrue(archive.read("epub2143/login.delta.gz"))
                runtime = archive.read("epub2143/files/classes2.dex.bin")
                self.assertIn(b"ReaderLayout;", runtime, "Missing KitKat reader layout")
