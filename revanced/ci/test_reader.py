"""Ensure CLI errors or unrelated APKs cannot produce a successful test result."""
import hashlib
import json
from pathlib import Path
from subprocess import CompletedProcess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from prepare_release import checkout_bundle
import reader


class ReaderTests(unittest.TestCase):
    def setUp(self):
        work = TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.original = self.root / "original.apk"
        self.original.write_bytes(b"fixture")
        profile = {reader.VERSION: {"sha256": hashlib.sha256(b"fixture").hexdigest()}}
        (self.root / "compatibility.json").write_text(json.dumps(profile))
        self.output = self.root / "result.apk"

    def test_checkout_is_verified(self):
        self.assertTrue(checkout_bundle().is_file())

    def test_wrong_input_and_existing_output_do_not_start_cli(self):
        with patch.object(reader, "ROOT", self.root), patch.object(reader, "run_patch") as run:
            self.original.write_bytes(b"other")
            with self.assertRaisesRegex(ValueError, "Expected the official"):
                reader.apply_reader(None, None, self.original, self.output)
            self.output.write_bytes(b"keep")
            with self.assertRaisesRegex(ValueError, "Refusing"):
                reader.apply_reader(None, None, self.original, self.output)
            self.assertEqual(self.output.read_bytes(), b"keep")
            run.assert_not_called()

    def test_require_success_and_verified_result(self):
        def run(cli, bundle, original, output, work):
            if writes:
                output.write_bytes(b"candidate")
            return CompletedProcess([], code, message)

        for code, message, writes in ((0, "rejected", True), (1, reader.SUCCESS, True), (0, reader.SUCCESS, False)):
            with (self.subTest(code=code, message=message, writes=writes),
                  patch.object(reader, "ROOT", self.root), patch.object(reader, "run_patch", side_effect=run),
                  self.assertRaisesRegex(ValueError, "application failed")):
                reader.apply_reader(None, None, self.original, self.output)
            self.assertFalse(self.output.exists())
        code, message, writes = 0, reader.SUCCESS, True
        with (patch.object(reader, "ROOT", self.root), patch.object(reader, "run_patch", side_effect=run),
              patch.object(reader.subprocess, "run", side_effect=ValueError("tampered")),
              self.assertRaisesRegex(ValueError, "tampered")):
            reader.apply_reader(None, None, self.original, self.output)
        self.assertFalse(self.output.exists())

    def test_rejection_requires_a_patch_diagnostic(self):
        for message in ("", "JVM failed", reader.SUCCESS + " already updated"):
            with (self.subTest(message=message),
                  patch.object(reader, "run_patch", return_value=CompletedProcess([], 0, message)),
                  self.assertRaisesRegex(ValueError, "Expected reader rejection")):
                reader.check_rejection(None, None, self.original)
