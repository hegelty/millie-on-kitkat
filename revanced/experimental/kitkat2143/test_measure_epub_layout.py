import unittest
from unittest.mock import Mock, patch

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

    def test_tap_command_time_stays_in_the_total(self):
        device = Mock(command=["adb"])
        received = []
        pid = "u0 123 kr.co.millie.eink"
        focus = "mCurrentFocus=Window{u0 kr.co.millie.eink/."
        device.shell.side_effect = [pid, focus + "BookshelfActivity}", "", "",
                                    focus + "EPubViewActivity}", pid]
        with patch("measure_epub_layout.secrets.token_hex", return_value="opened"), \
                patch("measure_epub_layout.lines", return_value=[self.marker, self.chapters, self.layout]), \
                patch("measure_epub_layout.subprocess.Popen"), \
                patch("measure_epub_layout.time.monotonic", side_effect=[10, 11.75, 67.5]):
            stats = measure(device, (1, 2), 120, on_log=received.append)
        self.assertEqual(received, [67.5])
        self.assertEqual(stats["tap_command_ms"], 1750)
        self.assertEqual(stats["tap_to_log_ms"], 57500)
        self.assertEqual(stats["layout_ms"], 45123)

    def test_pointer_press_is_inside_the_clock_and_replaces_the_shell_tap(self):
        device = Mock(command=["adb"])
        pid = "u0 123 kr.co.millie.eink"
        focus = "mCurrentFocus=Window{u0 kr.co.millie.eink/."
        device.shell.side_effect = [pid, focus + "BookshelfActivity}", "", focus + "EPubViewActivity}", pid]
        now = [1]
        def press(x, y):
            self.assertEqual((x, y), (635, 1075))
            now[0] += .049
        with patch("measure_epub_layout.secrets.token_hex", return_value="opened"), \
                patch("measure_epub_layout.lines", return_value=[self.marker, self.chapters, self.layout]), \
                patch("measure_epub_layout.subprocess.Popen"), \
                patch("measure_epub_layout.time.monotonic", side_effect=lambda: now[0]):
            stats = measure(device, (635, 1075), 120, pointer=press)
        self.assertEqual(stats["tap_command_ms"], 49)
        self.assertEqual(stats["tap_to_log_ms"], 49)
        self.assertEqual(stats["cover"], "pointer")

    def test_optional_gc_counts_only_reported_pauses_in_this_open(self):
        alloc = b"D/dalvikvm(  123): GC_FOR_ALLOC freed <1K, 12% free 124K/140K, paused 83ms, total 84ms"
        concurrent = b"D/dalvikvm(123): GC_CONCURRENT freed 1K, 12% free 124K/140K, paused 9ms+14ms, total 505ms"
        lines = [alloc, self.marker, alloc.replace(b"123", b"456"), concurrent, alloc,
                 alloc.replace(b"FOR_ALLOC", b"EXPLICIT"), concurrent.split(b", paused")[0],
                 self.chapters, self.layout, alloc]
        old = result(lines, b"opened", "123")
        self.assertNotIn("gc_pause_ms", old)
        self.assertEqual(result(lines, b"opened", "123", collect_gc=True),
                         dict(old, gc_alloc=1, gc_concurrent=1, gc_pause_ms=106))
        with self.assertRaises(RuntimeError):
            result([self.marker, alloc, concurrent], b"opened", "123", collect_gc=True)


if __name__ == "__main__":
    unittest.main()
