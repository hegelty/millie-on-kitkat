import unittest
from unittest.mock import Mock

from measure_epub_layout import measure, result


class LayoutTests(unittest.TestCase):
    marker = b"I/EpubBench(  456): opened\r"
    chapters = b'I/chromium(  123): [INFO:CONSOLE(1)] "KitKat EPUB chapters 43 43 2579"'
    layout = b'I/chromium(  123): [INFO:CONSOLE(1)] "KitKat EPUB layout 8460 45123 2 344"'

    def test_filter_old_opens_other_processes_and_private_fields(self):
        lines = [self.chapters, self.layout, self.marker,
                 self.layout.replace(b"123)", b"456)"), self.chapters, self.layout + b", source: private"]
        self.assertEqual(result(lines, b"opened", "123"),
                         dict(chapters=43, scoped_rules=2579, viewer_started_ms=8460,
                              layout_ms=45123, reports=2, bridge_ms=344))

    def test_reject_failed_or_unverified_layout(self):
        for entries in ([], [self.layout], [self.chapters], [self.chapters, self.chapters, self.layout],
                        [self.chapters.replace(b"43 43", b"43 42"), self.layout],
                        [self.chapters, self.layout.replace(b"45123", b"3")],
                        [b"W/MillieUiCompat(123): EPUB load incomplete", self.chapters, self.layout],
                        [b"E/AndroidRuntime( 123): FATAL EXCEPTION: main", self.chapters, self.layout]):
            with self.subTest(entries=entries), self.assertRaises(RuntimeError):
                result([self.marker, *entries], b"opened", "123")

    def test_batch_is_optional_and_cannot_signal_completion(self):
        batch = b'I/chromium( 123): "KitKat EPUB batch 5 2 300"'
        entries = [self.marker, batch, self.chapters]
        with self.assertRaises(RuntimeError):
            result(entries, b"opened", "123")
        info = result(entries + [self.layout], b"opened", "123")
        self.assertEqual((info["timers_skipped"], info["columns_batched"], info["flush_ms"]), (5, 2, 300))

    def test_never_tap_outside_shelf(self):
        device = Mock()
        device.shell.side_effect = ["u0 123 kr.co.millie.eink", "mCurrentFocus=Window{other}"]
        with self.assertRaisesRegex(RuntimeError, "BookshelfActivity"):
            measure(device, (1, 2), 30)
        self.assertEqual(device.shell.call_count, 2)


if __name__ == "__main__":
    unittest.main()
