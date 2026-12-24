import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from unittest.mock import patch

import publish_feeds as feeds
from generate_site import generate


def contents(version, dex=b"dex\n039"):
    data = {
        "patches.json": json.dumps({"version": version, "created_at": "2026-12-07T00:00:00",
                                    "download_url": "https://example.invalid/ignored"}).encode(),
        "CHANGELOG.md": f"## {version} (2026-12-07)\n[Info](README.md)".encode(),
    }
    file = f"millie-eink-patches-{version}.rvp"
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as archive:
        archive.writestr("classes.dex", dex)
    data["revanced/dist/" + file] = buf.getvalue()
    digest = hashlib.sha256(buf.getvalue()).hexdigest()
    data["revanced/dist/SHA256SUMS"] = f"{digest}  {file}\n".encode()
    return data


def release(version):
    return {"tag_name": "v" + version, "prerelease": False, "draft": False,
            "assets": [{"name": f"millie-eink-patches-{version}.rvp"}]}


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
        self.assertEqual([row["version"] for row in self.read("v5/patches/history")], ["0.3.0", "0.2.7"])
        self.assertEqual({p.relative_to(self.site).as_posix() for p in self.site.rglob("*") if p.is_file()},
                         {"patches.json", "dev/patches.json", "v5/patches/history"})

    def test_old_tag_with_extra_asset_and_metadata(self):
        # v0.3.8 has two checksums. Its old asset must never be requested.
        legacy = "millie-eink-patches-0.3.8.mpp"
        data = self.refs["refs/tags/v0.3.8"] = contents("0.3.8")
        data["revanced/dist/SHA256SUMS"] += ("0" * 64 + "  " + legacy).encode()
        metadata = json.loads(data["patches.json"])
        data["patches.json"] = json.dumps(dict(metadata, morphe={"version": "0.3.8"})).encode()
        published = release("0.3.8")
        published["assets"].append({"name": legacy})
        for dest in ("patches-bundle.json", "dev/patches-bundle.json"):
            path = self.site / dest
            path.parent.mkdir(exist_ok=True)
            path.write_text("stale")
        feeds.publish(published, self.site)
        self.assertEqual(set(self.read("patches.json")), {"version", "description", "download_url", "created_at"})
        self.assertFalse(list(self.site.rglob("patches-bundle.json")))
        published["assets"].pop(0)
        with self.assertRaisesRegex(ValueError, "Missing ReVanced"):
            feeds.publish(published, self.site)

    def test_dev_generator_does_not_touch_stable_rvp(self):
        for name in ("patches.json", "CHANGELOG.md"):
            (self.site / name).write_bytes(self.dev[name])
        docs = self.site / "docs"
        docs.mkdir()
        stable = docs / "patches.json"
        stable.write_text("stable")
        generate(self.site)
        for dest in ("patches-bundle.json", "dev/patches-bundle.json"):
            path = docs / dest
            path.write_text("stale")
            with self.assertRaisesRegex(ValueError, "Stale site"):
                generate(self.site, check=True)
            generate(self.site)
            self.assertFalse(path.exists())
        generate(self.site, check=True)
        self.assertEqual(stable.read_text(), "stable")

    def test_release_promotion_keeps_dev_url_and_one_history_entry(self):
        self.refs["refs/tags/v0.3.0"] = self.dev
        feeds.publish(release("0.3.0"), self.site)
        self.assertEqual(len(self.read("v5/patches/history")), 1)
        self.assertIn("/releases/download/v0.3.0/", self.read("patches.json")["download_url"])
        self.assertIn("/dev/", self.read("dev/patches.json")["download_url"])

    def test_android_requires_rvp_dex(self):
        self.refs["refs/remotes/origin/dev"] = contents("0.3.0", dex=b"invalid")
        with self.assertRaisesRegex(ValueError, "Android DEX"):
            feeds.publish(release("0.2.7"), self.site)
        self.assertFalse((self.site / "patches.json").exists())

    def test_prerelease_draft_or_missing_asset(self):
        for values in [{"draft": True}, {"prerelease": True}, {"assets": []}]:
            with self.subTest(values=values), self.assertRaises(ValueError):
                feeds.publish(dict(release("0.2.7"), **values), self.site)

    def test_archive_row_is_limited_to_the_transition_tag(self):
        path = "revanced/dist/SHA256SUMS"
        for name in ("dev", "v0.3.13"):
            data = self.dev if name == "dev" else contents("0.3.13")
            if name != "dev":
                self.refs["refs/tags/" + name] = data
            data[path] += feeds.ARCHIVE_ROW.encode()
            with self.subTest(channel=name), self.assertRaisesRegex(ValueError, "distribution entry"):
                feeds.load_channel(name)

    def test_transition_tag_rejects_changed_or_duplicate_archive(self):
        path = "revanced/dist/SHA256SUMS"
        current = self.refs["refs/tags/v0.3.12"] = contents("0.3.12")
        first = current[path]
        row = feeds.ARCHIVE_ROW
        for extra in (row.replace("0.3.9", "0.3.12"), "0" + row[1:], row + "\n" + row):
            current[path] = first + extra.encode()
            with self.subTest(extra=extra), self.assertRaisesRegex(ValueError, "distribution entry"):
                feeds.load_channel("v0.3.12")

    def test_first_release_after_retirement_needs_only_rvp(self):
        current = contents("0.3.12")
        current["revanced/dist/SHA256SUMS"] += (feeds.ARCHIVE_ROW + "\n").encode()
        self.refs["refs/tags/v0.3.12"] = current
        self.refs["refs/remotes/origin/dev"] = contents("0.3.12")
        for path in ("patches-bundle.json", "dev/patches-bundle.json"):
            dest = self.site / path
            dest.parent.mkdir(exist_ok=True)
            dest.write_text("stale")
        feeds.publish(release("0.3.12"), self.site)
        self.assertEqual(self.read("patches.json")["version"], "0.3.12")
        self.assertIn("/releases/download/v0.3.12/", self.read("patches.json")["download_url"])
        self.assertIn("/dev/", self.read("dev/patches.json")["download_url"])
        self.assertFalse(list(self.site.rglob("patches-bundle.json")))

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
        other = first.replace(b"0.3.0.rvp", b"0.2.7.rvp")
        old = first.replace(b".rvp", b".mpp")
        for rows in ([], [old], [first, first], [first, other], [first, old, old]):
            self.dev[path] = b"\n".join(rows)
            with self.assertRaises(ValueError):
                feeds.load_channel("dev")


class AndroidBundle(unittest.TestCase):
    def test_dev_has_only_the_2143_reader(self):
        metadata = json.loads((feeds.REPO / "patches.json").read_text())
        self.assertEqual(set(metadata), {"version", "created_at", "description", "download_url"})
        version = metadata["version"]
        path = feeds.REPO / "revanced/dist" / f"millie-eink-patches-{version}.rvp"
        with self.subTest(bundle=path.name), zipfile.ZipFile(path) as archive:
            self.assertIn(f"Version: {version}\r\n", archive.read("META-INF/MANIFEST.MF").decode())
            dex = archive.read("classes.dex")
            for marker in ("2.14.3.0", "getEpubPatch", "res/1b.xml"):
                self.assertIn(marker.encode(), dex, marker)
            for marker in ("2.4.0.0", "getMillieKitKatTlsPatch", "getMillieEpubTouchPatch"):
                self.assertNotIn(marker.encode(), dex, marker)
            self.assertFalse(any(name.startswith("millie/") or "MilliePatchKt" in name
                                 for name in archive.namelist()))
            self.assertEqual(archive.namelist(), sorted(set(archive.namelist())))
            self.assertTrue(archive.read("epub2143/payload.properties"))
            self.assertTrue(archive.read("epub2143/login.delta.gz"))
            runtime = archive.read("epub2143/files/classes2.dex.bin")
            self.assertIn(b"ReaderLayout;", runtime, "Missing KitKat reader layout")

    def test_standalone_reader_input_matches_distribution(self):
        from build import COMPILER, READER_DATA, ROOT, VERSION, reader_entries

        payload = reader_entries(READER_DATA)
        with zipfile.ZipFile(READER_DATA) as archive:
            self.assertCountEqual(archive.namelist(), payload.keys())
        for entry in ("inline.delta.gz", "search.delta.gz", "files/lib/armeabi-v7a/libframeopacity.so.bin"):
            self.assertTrue(payload["epub2143/" + entry])
        self.assertTrue(payload["META-INF/licenses/NOTICE"])
        file = ROOT / "dist" / f"millie-eink-patches-{VERSION}.rvp"
        self.assertEqual(payload, reader_entries(file))
        self.assertNotIn("*", COMPILER)
        checksum = hashlib.sha256(file.read_bytes()).hexdigest()
        self.assertEqual((file.parent / "SHA256SUMS").read_text(), f"{checksum}  {file.name}\n")

    def test_reader_rejects_unpinned_content(self):
        from build import reader_entries

        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as archive:
            archive.writestr("epub2143/payload.properties", "unexpected")
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            reader_entries(buf)
