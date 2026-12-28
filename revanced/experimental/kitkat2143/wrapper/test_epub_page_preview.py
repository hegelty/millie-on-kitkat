"""Run the real page preview hooks against a small WebView model and a virtual clock.

The model covers only the replies the Java side depends on. Their real
implementation is tested in epub-preview.test.cjs. Delays are not device timings.
"""
from pathlib import Path
from re import search
from subprocess import PIPE, run
from tempfile import TemporaryDirectory
import unittest

# Each line that starts with "package" begins a new source file.
FIXTURE = """
package android.app; public class Activity {
    public ClassLoader getClassLoader() { return Activity.class.getClassLoader(); }
    public Activity getBookUserSettings() { return this; }
    public String getPageDirection() { return "ltr"; }
}
package kr.co.millie.eink.epub.view; public class FunctionSettingView {
    public enum PageDirection { LEFT_RIGHT_PREV_NEXT; public String getValue() { return "ltr"; } }
}
package android.os; public class Build { public static class VERSION { public static int SDK_INT = 19; } }
package android.os; public class SystemClock {
    private static final long ORDER = 1000000; // Jobs due at the same time run in the order posted.
    private static final java.util.TreeMap<Long, Runnable> jobs = new java.util.TreeMap<>();
    private static long now = 1000, count;
    public static long uptimeMillis() { return now; }
    public static void post(Runnable job, long delay) { jobs.put((now + delay) * ORDER + count++, job); }
    public static void advance(long duration) {
        long end = now + duration;
        while (!jobs.isEmpty() && jobs.firstKey() / ORDER <= end) {
            now = jobs.firstKey() / ORDER;
            jobs.pollFirstEntry().getValue().run();
        }
        now = end;
    }
}
package android.graphics; public class Color { public static final int TRANSPARENT = 0; }
package android.graphics; public class Bitmap {
    public enum Config { ARGB_8888 }
    public static final int DENSITY_NONE = 0;
    public int column; // Stands for all pixels of that column.
    public static Bitmap createBitmap(int width, int height, Config config) { return new Bitmap(); }
    public void setHasAlpha(boolean alpha) {}
    public void setDensity(int density) {}
    public void eraseColor(int color) { column = 0; }
    public boolean sameAs(Bitmap other) { return column == other.column; }
}
package android.graphics; public class Canvas {
    public final Bitmap target;
    public Canvas(Bitmap bitmap) { target = bitmap; }
    public static int lowest;
    public void drawBitmap(Bitmap source, float x, float y, Object paint) {
        if (source.column < lowest) throw new AssertionError("stale cover " + source.column);
        target.column = source.column;
    }
}
package android.view; public class MotionEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_CANCEL = 3;
    private final int action, x;
    public MotionEvent(int action, int x) { this.action = action; this.x = x; }
    public int getActionMasked() { return action; }
    public int getPointerCount() { return 1; }
    public float getX() { return x; }
    public float getY() { return 50; }
}
package android.view; public class ViewConfiguration {
    public static ViewConfiguration get(Object context) { return new ViewConfiguration(); }
    public int getScaledTouchSlop() { return 8; }
}
package android.view; public class ViewTreeObserver {
    public interface OnWindowFocusChangeListener { void onWindowFocusChanged(boolean focused); }
    public boolean isAlive() { return true; }
    public void addOnWindowFocusChangeListener(OnWindowFocusChangeListener listener) {}
    public void removeOnWindowFocusChangeListener(OnWindowFocusChangeListener listener) {}
}
package android.view; public class View {
    public interface OnAttachStateChangeListener {
        void onViewAttachedToWindow(View view);
        void onViewDetachedFromWindow(View view);
    }
    public interface OnLayoutChangeListener {
        void onLayoutChange(View v, int l, int t, int r, int b, int oldL, int oldT, int oldR, int oldB);
    }
    public static final int VISIBLE = 0;
    // Only the buffer thread uses post(). Check runs its job on the UI thread.
    public final java.util.concurrent.BlockingQueue<Runnable> posted =
        new java.util.concurrent.LinkedBlockingQueue<>();
    private Object listener; // Keeps the weakly referenced preview alive, as on Android.
    public int getWidth() { return 100; }
    public int getHeight() { return 100; }
    public int getWindowVisibility() { return VISIBLE; }
    public boolean isShown() { return true; }
    public boolean isOpaque() { return true; }
    public boolean hasWindowFocus() { return true; }
    public boolean isAttachedToWindow() { return true; }
    public boolean isHardwareAccelerated() { return false; }
    public Object getContext() { return null; }
    public ViewTreeObserver getViewTreeObserver() { return new ViewTreeObserver(); }
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener added) { listener = added; }
    public void removeOnAttachStateChangeListener(OnAttachStateChangeListener removed) {}
    public void addOnLayoutChangeListener(OnLayoutChangeListener added) {}
    public void removeOnLayoutChangeListener(OnLayoutChangeListener removed) {}
    public boolean post(Runnable job) { return posted.add(job); }
    public void postDelayed(Runnable job, long delay) { android.os.SystemClock.post(job, delay); }
}
package android.webkit; public interface ValueCallback<T> { void onReceiveValue(T value); }
package android.webkit; import android.graphics.*; import android.os.SystemClock;
import static com.taobao.android.dexposed.DexposedBridge.before;
public class WebView extends android.view.View {
    public int screen = 1; // The column the user sees.
    public long lag; // Delays the move of the next command, but not its script.
    public long frozenUntil; // The compositor presents nothing new before this time.
    private int column = 1, offset, painted = 1, expected;
    private long movedAt = -1000;
    public void loadUrl(String url) {
        if (!before("loadUrl", this, url)) evaluateJavascript(url.substring("javascript:".length()), null);
    }
    public void evaluateJavascript(String script, ValueCallback<String> callback) {
        SystemClock.post(() -> {
            Object result = null;
            for (String call : script.split(";")) result = run(call.substring(call.lastIndexOf('.') + 1));
            if (callback != null) callback.onReceiveValue(String.valueOf(result));
        }, 1);
    }
    private Object run(String call) {
        int delta = call.contains("-1") || call.contains("Prev") ? -1 : 1;
        long moved = SystemClock.uptimeMillis() - movedAt;
        switch (call.substring(0, call.indexOf('('))) {
            case "goToNextPage": case "goToPrevPage":
                SystemClock.post(() -> { movedAt = SystemClock.uptimeMillis(); show(column + delta, 0); }, lag);
                lag = 0;
                return null;
            case "expect": // Without a counted page, an outstanding turn leaves both unconfirmed.
                // The expiry of that doubt is not modelled.
                int comma = call.indexOf(',');
                int planned = comma < 0 ? 0 : Integer.parseInt(call.substring(comma + 1, call.indexOf(')')));
                boolean behind = expected != 0 ? expected != column : planned != 0 && planned != column + delta;
                expected = !behind ? column + delta : planned != 0 && planned != column ? planned : -1;
                return null;
            case "opened":
                if (expected != column) return 0;
                if (moved < 190) return moved - 190;
                expected = 0;
                return column;
            case "begin":
                if (moved < 60) return -1; // The reader is still measuring its new position.
                show(column, delta);
                return true;
            case "finish":
                int page = offset == 0 ? 0 : column;
                show(column, 0);
                return page;
            default: throw new AssertionError("unknown script " + call);
        }
    }
    // The compositor and then the screen follow the DOM later, never at once.
    private void show(int page, int shift) {
        column = page;
        offset = shift;
        SystemClock.post(this::present, 40);
    }
    private void present() {
        long wait = frozenUntil - SystemClock.uptimeMillis();
        if (wait > 0) { SystemClock.post(this::present, wait); return; }
        painted = column + offset;
        invalidate();
    }
    public void invalidate() {
        Canvas frame = new Canvas(new Bitmap());
        SystemClock.post(() -> { onDraw(frame); screen = frame.target.column; }, 16);
    }
    public void draw(Canvas canvas) { onDraw(canvas); }
    protected void onDraw(Canvas canvas) {
        if (!before("onDraw", this, canvas)) canvas.target.column = painted;
    }
    public boolean onTouchEvent(android.view.MotionEvent event) { return before("onTouchEvent", this, event); }
}
package com.taobao.android.dexposed; public abstract class XC_MethodHook {
    public static class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        boolean skipped;
        public void setResult(Object value) { skipped = true; }
    }
    protected abstract void beforeHookedMethod(MethodHookParam param);
}
package com.taobao.android.dexposed; public class DexposedBridge {
    private static final java.util.Map<String, XC_MethodHook> hooks = new java.util.HashMap<>();
    public static void hookMethod(java.lang.reflect.Method method, XC_MethodHook hook) {
        hooks.put(method.getName(), hook);
    }
    public static boolean before(String method, Object self, Object argument) {
        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
        param.thisObject = self;
        param.args = new Object[]{argument};
        hooks.get(method).beforeHookedMethod(param);
        return param.skipped;
    }
}
package me.hegelty.kitkatwrapper; class FrameOpacity { // Unused, because the model WebView is opaque.
    FrameOpacity(int width) { throw new AssertionError(); }
    static long bytes(int width) { return 0; }
    boolean opaque(android.graphics.Bitmap frame) { throw new AssertionError(); }
}
package me.hegelty.kitkatwrapper; import android.os.SystemClock; import android.view.MotionEvent;
public class Check {
    static final android.webkit.WebView web = new android.webkit.WebView();
    static void tap(int delta) {
        int x = delta == 1 ? 95 : 5;
        web.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN, x));
        SystemClock.advance(40);
        web.onTouchEvent(new MotionEvent(MotionEvent.ACTION_UP, x));
        SystemClock.advance(80);
    }
    static void command(int delta, long wait) {
        web.loadUrl("javascript:app." + (delta == 1 ? "goToNextPage()" : "goToPrevPage()"));
        SystemClock.advance(wait);
    }
    public static void main(String[] args) throws Exception {
        EpubPagePreview.install();
        android.app.Activity owner = new android.app.Activity();
        EpubPagePreview preview = EpubPagePreview.reserve(owner, web);
        web.posted.take().run();
        preview.ready(owner, web);
        SystemClock.advance(300);
        int taps = Integer.parseInt(args[0]);
        for (int i = 0; i < taps; i++) tap(1);
        for (int i = 0; i < taps; i++) command(1, 80);
        if (args.length > 1) {
            SystemClock.advance(260); // The opening page is captured now, its neighbour is not.
            tap(1);
            web.lag = Long.parseLong(args[1]);
            command(1, web.lag + 80);
        }
        System.out.println(web.screen);
        SystemClock.advance(2000);
        for (int delta : new int[]{1, -1}) {
            tap(delta);
            System.out.println(web.screen);
            command(delta, 2000);
            System.out.println(web.screen);
        }
    }
}
package me.hegelty.kitkatwrapper; import android.os.SystemClock;
public class Stall { // Turn from page 1 to 2 with a kept frame while the compositor stalls.
    public static void main(String[] args) throws Exception {
        EpubPagePreview.install();
        android.app.Activity owner = new android.app.Activity();
        EpubPagePreview preview = EpubPagePreview.reserve(owner, Check.web);
        Check.web.posted.poll(5, java.util.concurrent.TimeUnit.SECONDS).run();
        preview.ready(owner, Check.web);
        SystemClock.advance(3000);
        Check.tap(1);
        Check.command(1, Long.parseLong(args[0]));
        Check.web.frozenUntil = SystemClock.uptimeMillis() + Long.parseLong(args[1]);
        if (args.length == 4) {
            // A real move while the compositor still has column 1. Never
            // paint that frame on top of the turn from column 2 to 3.
            SystemClock.advance(810);
            android.graphics.Canvas.lowest = 2;
            Check.tap(1);
            Check.command(1, 3000);
            System.out.println(Check.web.screen);
            return;
        }
        SystemClock.advance(2000);
        int delta = Integer.parseInt(args[2]);
        Check.tap(delta);
        System.out.println(Check.web.screen);
        Check.command(delta, 2000);
        System.out.println(Check.web.screen);
    }
}
"""


class EpubPagePreviewTest(unittest.TestCase):
    def test_missed_capture_is_repeated_once(self):
        # Name, [stall starts after the command, its length, next turn],
        # columns on screen before and after the command of that next turn.
        # The first capture is due about 545 ms after the command, a repeated
        # one about 685 ms after it.
        cases = [
            ("control: forward", ["200", "0", "1"], [3, 3]),
            ("control: back", ["200", "0", "-1"], [1, 1]),
            ("one capture missed", ["200", "400", "1"], [3, 3]),
            ("both missed: wait for the reader", ["200", "800", "1"], [2, 3]),
            ("both missed: keep the frame behind", ["200", "800", "-1"], [1, 1]),
            # The turn itself is not presented yet, so the first capture holds
            # page 1. It must never pass for page 3.
            ("page before the turn, once", ["0", "600", "1"], [3, 3]),
            ("page before the turn, twice", ["0", "900", "1"], [2, 3]),
            ("refresh during a stall", ["0", "1510", "1", "refresh"], [3]),
        ]
        implementation = Path(__file__).resolve().parent / "membership/EpubPagePreview.java"
        with TemporaryDirectory() as temp:
            files = []
            for source in FIXTURE.split("\npackage ")[1:]:
                files.append(search(r"(?:class|interface) (\w+)", source).group(1) + ".java")
                Path(temp, files[-1]).write_text("package " + source, encoding="utf-8")
            run(["javac", "--release", "8", "-d", ".", implementation, *files], cwd=temp, check=True)
            for name, args, columns in cases:
                with self.subTest(name):
                    output = run(["java", "-cp", ".", "me.hegelty.kitkatwrapper.Stall", *args], cwd=temp,
                                 check=True, stdout=PIPE, universal_newlines=True, timeout=60).stdout
                    self.assertEqual([int(column) for column in output.split()], columns)

    def test_previews_match_the_reader(self):
        # Name, [queued opening taps, delay of a second turn], column reached.
        cases = [
            ("control: one prompt turn", ["1"], 2),
            ("two taps before the first command", ["2"], 3),
            # Without confirmation, a capture 560 ms after the command holds the
            # old column. The move is not painted yet, or has not even happened.
            ("second turn moves but is not painted in time", ["1", "550"], 3),
            ("second turn moves too late", ["1", "700"], 3),
        ]
        implementation = Path(__file__).resolve().parent / "membership/EpubPagePreview.java"
        with TemporaryDirectory() as temp:
            files = []
            for source in FIXTURE.split("\npackage ")[1:]:
                files.append(search(r"(?:class|interface) (\w+)", source).group(1) + ".java")
                Path(temp, files[-1]).write_text("package " + source, encoding="utf-8")
            run(["javac", "--release", "8", "-d", ".", implementation, *files], cwd=temp, check=True)
            for name, args, page in cases:
                with self.subTest(name):
                    output = run(["java", "-cp", ".", "me.hegelty.kitkatwrapper.Check", *args], cwd=temp,
                                 check=True, stdout=PIPE, universal_newlines=True, timeout=60).stdout
                    self.assertEqual(
                        [int(column) for column in output.split()],
                        [page, page + 1, page + 1, page, page],
                        "columns on screen: on arrival, before and after the next command, "
                        "before and after the previous command")


if __name__ == "__main__":
    unittest.main()
