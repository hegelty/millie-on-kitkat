"""Exercise the call graph with a tiny synthetic index, without an application APK."""
import csv
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from reachability import Graph, classify


class ReachabilityTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        apk = self.root / "input.apk"
        with ZipFile(apk, "w") as archive:
            archive.writestr("res/layout/main.xml", b"<example.app.View/>")
        index = self.root / "index"
        rows = [
            ("C", "@boot", "Landroid/view/View;", "null", ""),
            ("M", 4, "Landroid/view/View;->onDraw()V"),
            ("C", "app.dex", "Lexample/app/View;", "Landroid/view/View;", ""),
            ("M", 1, "Lexample/app/View;-><init>()V"),
            ("M", 4, "Lexample/app/View;->onDraw()V"),
            ("E", 2, "invoke-interface", "LI;->draw()V"),
            ("C", "app.dex", "LI;", "null", ""),
            ("M", 1025, "LI;->draw()V"),
            ("C", "app.dex", "LPainter;", "null", "LI;"),
            ("M", 1, "LPainter;->draw()V"),
            ("M", 8, "LPainter;-><clinit>()V"),
            ("C", "app.dex", "Lkr/co/millie/Main;", "null", ""),
            ("M", 1, "Lkr/co/millie/Main;->start()V"),
            ("E", 0, "new-instance", "LPainter;"),
            ("S", 1, "invoke-static", "LHelper;->newer()V"),
            ("E", 2, "reflect:chosen", "LHelper;"),
            ("E", 3, "invoke-static", "LHelper;->hooked()V"),
            ("C", "app.dex", "LHelper;", "null", ""),
            ("M", 8, "LHelper;->newer()V"),
            ("M", 8, "LHelper;->chosen()V"),
            ("M", 8, "LHelper;->other()V"),
            ("M", 8, "LHelper;->hooked()V"),
            ("E", 0, "invoke-static", "LHelper;->original()V"),
            ("M", 8, "LHelper;->original()V"),
            ("C", "app.dex", "LPreloaded;", "null", ""),
            ("M", 8, "LPreloaded;->enter()V"),
            ("E", 1, "invoke-static", "LHelper;->other()V"),
            ("C", "adapters.dex", "LPreloaded;", "null", ""),
            ("M", 8, "LPreloaded;->enter()V"),
        ]
        with index.open("w") as f:
            csv.writer(f, delimiter="\t").writerows(rows)
        self.graph = Graph(index, apk)
        self.graph.hooks.add("LHelper;->hooked()V")

    def test_xml_view_callback_and_live_receiver(self):
        live = self.graph.search()
        self.assertIn("Lexample/app/View;->onDraw()V", live)
        self.assertIn("LPainter;->draw()V", live)
        self.assertIn("LPainter;-><clinit>()V", live)

    def test_reflection_and_shadowed_definitions(self):
        live = self.graph.search()
        self.assertIn("LHelper;->chosen()V", live)
        self.assertNotIn("LHelper;->other()V", live)

    def test_version_and_replacement_are_separate(self):
        self.assertNotIn("LHelper;->original()V", self.graph.search())
        original = self.graph.search(replaced=False)
        self.assertIn("LHelper;->original()V", original)
        self.assertNotIn("LHelper;->newer()V", original)
        self.assertIn("LHelper;->newer()V", self.graph.search(all_versions=True))

    def test_unreviewed_site_fails_check(self):
        audit = self.root / "input.tsv"
        audit.write_text("dex\tcaller\tcode_unit\tsince\treference\tlocal_path\n"
                         "app.dex\tLHelper;->chosen()V\t4\t21\tLandroid/util/Size;\treview\n")
        with self.assertRaisesRegex(SystemExit, "1 new"):
            classify(self.graph, audit, self.root / "out.tsv", check=True)


if __name__ == "__main__":
    unittest.main()
