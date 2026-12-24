package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.ref.WeakReference;

/** Transient software frames for adjacent EPUB columns. Only the app turns a page. */
final class EpubPagePreview implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener,
        ViewTreeObserver.OnWindowFocusChangeListener {
    private static final String NEXT = "app.goToNextPage()";
    private static final String PREVIOUS = "app.goToPrevPage()";
    private static final String PREVIEW = "window.app&&app.viewer&&app.viewer.kitkatPreview&&app.viewer.kitkatPreview.";
    private static final String FINISH = PREVIEW + "finish()";
    private static WeakReference<EpubPagePreview> active;
    private static boolean installed;

    private final WebView web;
    private final int width, height, slop;
    private final boolean opaque;
    private Bitmap page, previous, next, cover;
    private FrameOpacity opacity;
    private boolean hasNext, hasPrevious, drawing, preparing;
    private boolean confirmNext, confirmPrevious;
    private boolean waitingForBoundaryRestore, expiredCapture;
    private volatile boolean stopped;
    private int generation, pressed, pageNumber;
    private float downX, downY;
    private long resumeAfter;
    private boolean loaded;
    private Bitmap[] waitingFrames;
    private Object openingInput;

    private EpubPagePreview(WebView view) {
        web = view;
        width = view.getWidth();
        height = view.getHeight();
        opaque = view.isOpaque();
        slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
    }

    static void install() {
        if (installed || Build.VERSION.SDK_INT != 19) return;
        try {
            DexposedBridge.hookMethod(WebView.class.getDeclaredMethod("onDraw", Canvas.class),
                    new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    EpubPagePreview p = current(param.thisObject);
                    if (p == null || p.cover == null || p.drawing) return;
                    if (!p.visible()) { p.stop(); return; }
                    ((Canvas) param.args[0]).drawBitmap(p.cover, 0, 0, null);
                    param.setResult(null);
                }
            });
            DexposedBridge.hookMethod(WebView.class.getDeclaredMethod("onTouchEvent", MotionEvent.class),
                    new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    EpubPagePreview p = current(param.thisObject);
                    if (p != null) p.input((MotionEvent) param.args[0]);
                }
            });
            DexposedBridge.hookMethod(WebView.class.getDeclaredMethod("loadUrl", String.class),
                    new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    EpubPagePreview p = current(param.thisObject);
                    if (p == null) return;
                    int delta;
                    if (("javascript:" + NEXT).equals(param.args[0])) delta = 1;
                    else if (("javascript:" + PREVIOUS).equals(param.args[0])) delta = -1;
                    else return;

                    // The app has confirmed a turn. Only the opening tap
                    // has no frame to display and no pending preview offset
                    // to restore. turn() clears the pending input.
                    boolean opening = p.loaded && p.openingInput != null && p.page == null && p.valid(0);
                    p.turn(delta);
                    if (!opening) return;
                    try {
                        p.web.evaluateJavascript(delta > 0 ? NEXT : PREVIOUS, null);
                    } catch (RuntimeException unavailable) {
                        return; // Leave the original loadUrl call in place.
                    }
                    param.setResult(null);
                }
            });
            installed = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // No previews if any one of the required callbacks is unavailable.
        }
    }

    private static EpubPagePreview current(Object view) {
        EpubPagePreview p = active == null ? null : active.get();
        return p != null && p.web == view ? p : null;
    }

    private static boolean normalDirection(Activity owner) {
        try {
            Object settings = owner.getClass().getMethod("getBookUserSettings").invoke(owner);
            if (settings == null) return false;
            Object value = settings.getClass().getMethod("getPageDirection").invoke(settings);
            Class<?> type = owner.getClassLoader().loadClass(
                    "kr.co.millie.eink.epub.view.FunctionSettingView$PageDirection");
            Object normal = type.getField("LEFT_RIGHT_PREV_NEXT").get(null);
            return value != null && value.equals(type.getMethod("getValue").invoke(normal));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unknown) {
            return false;
        }
    }

    static EpubPagePreview reserve(Activity owner, WebView web) {
        if (!installed || web == null || web.isHardwareAccelerated() || !web.isAttachedToWindow()
                || !normalDirection(owner)) return null;
        EpubPagePreview p = new EpubPagePreview(web);
        if (!p.visible()) return null;
        EpubPagePreview old = active == null ? null : active.get();
        if (old != null) old.stop();
        active = new WeakReference<>(p);
        web.addOnAttachStateChangeListener(p);
        web.addOnLayoutChangeListener(p);
        web.getViewTreeObserver().addOnWindowFocusChangeListener(p);
        p.start();
        return p;
    }

    private boolean visible() {
        return web.getWidth() == width && web.getHeight() == height && web.isShown() &&
                web.hasWindowFocus() && web.isAttachedToWindow() && web.getWindowVisibility() == View.VISIBLE;
    }

    private boolean valid(int id) {
        return id == generation && current(web) == this && visible();
    }

    private void start() {
        if (!valid(0)) return;
        Runtime runtime = Runtime.getRuntime();
        long bytes = 12L * width * height;
        long available = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        long budget = Math.min(20L << 20, available - (24L << 20));
        if (bytes <= 0 || bytes > budget) {
            stop();
            return;
        }
        boolean checkPixels = !opaque && bytes + FrameOpacity.bytes(width) <= budget;
        // Only allocate blank buffers during pagination. Capturing even the
        // initial column must wait for the final layout and reading position.
        try {
            new Thread(() -> {
                try {
                    Bitmap[] frames = new Bitmap[3];
                    for (int i = 0; i < frames.length; i++) {
                        if (stopped) return;
                        frames[i] = frame();
                    }
                    if (stopped) return;
                    FrameOpacity mask = checkPixels ? new FrameOpacity(width) : null;
                    if (!stopped) web.post(() -> {
                        if (!valid(0)) return;
                        opacity = mask;
                        waitingFrames = frames;
                        begin();
                    });
                } catch (OutOfMemoryError | RuntimeException unavailable) {
                    web.post(this::stop);
                }
            }, "EPUB frames").start();
        } catch (OutOfMemoryError | RuntimeException unavailable) {
            stop();
        }
    }

    void ready(Activity owner, WebView viewer) {
        if (web != viewer || !valid(0) || web.isHardwareAccelerated()
                || web.isOpaque() != opaque || !normalDirection(owner)) {
            stop();
            return;
        }
        loaded = true;
        // Give the opening gesture priority over the first full WebView
        // capture. A confirmed turn will start its own, shorter timer.
        resumeAfter = SystemClock.uptimeMillis() + 1250;
        begin();
    }

    private void begin() {
        if (!loaded || waitingFrames == null || !valid(0)) return;
        // A busy renderer can deliver the first navigation seconds after
        // the finger lifts. Do not sample or cover its starting column.
        if (openingInput != null) return;
        long wait = resumeAfter - SystemClock.uptimeMillis();
        if (wait > 0) {
            web.postDelayed(this::begin, wait);
            return;
        }
        Bitmap[] frames = waitingFrames;
        waitingFrames = null;
        page = frames[0];
        next = frames[1];
        previous = frames[2];
        refresh(1, 0);
    }

    private void refresh(int delta, int id) {
        if (!valid(id)) return;
        try {
            capture(page);
            prepare(delta, id);
        } catch (OutOfMemoryError | RuntimeException unavailable) {
            stop();
        }
    }

    private Bitmap frame() {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        // Opaque WebViews can use a row copy instead of source-over blending.
        if (opaque) bitmap.setHasAlpha(false);
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        return bitmap;
    }

    private void capture(Bitmap target) {
        drawing = true;
        try {
            // The spare frame can still contain a different column.
            if (!opaque) {
                if (opacity != null) target.setHasAlpha(true);
                target.eraseColor(android.graphics.Color.TRANSPARENT);
            }
            web.draw(new Canvas(target));
            // A transparent WebView may still paint an entire opaque page.
            // Only that captured frame may bypass source-over blending.
            if (opacity != null && opacity.opaque(target)) target.setHasAlpha(false);
        } finally {
            drawing = false;
        }
    }

    private void reveal() {
        if (cover == null) return;
        cover = null;
        web.invalidate();
    }

    // KitKat can acknowledge the DOM restore before the compositor has
    // presented it. This applies even when a capture has to be discarded.
    private void unmaskWhenRestored(int id) {
        web.postDelayed(() -> { if (valid(id)) reveal(); }, 190);
    }

    // The previous frame remains on screen while the WebView paints a
    // neighbouring column. Do not retain a shifted or cancelled drawing.
    private void prepare(int delta, int id) {
        if (!valid(id) || preparing || pressed != 0) return;
        preparing = true;
        waitingForBoundaryRestore = expiredCapture = false;
        cover = page;
        web.postDelayed(() -> {
            if (!preparing || !valid(id)) return;
            if (!waitingForBoundaryRestore) { stop(); return; }
            // A slow illustration can keep the UI thread in draw() until the
            // timeout is already queued ahead of the restore acknowledgement.
            // Discard both neighbours now. Give only an outstanding restore
            // a bounded chance to complete so the next real turn can refresh.
            expiredCapture = true;
            hasNext = hasPrevious = false;
            pageNumber = 0;
            web.postDelayed(() -> { if (preparing && valid(id)) stop(); }, 50);
        }, id == 0 ? 3200 : 950);
        shift(delta, id, true);
    }

    private void shift(int delta, int id, boolean retry) {
        web.evaluateJavascript(PREVIEW + "begin(" + delta + ")", result -> {
            if (!valid(id)) return;
            // Allow one more frame request if the CFI scan is still busy.
            // Keep the original timeout and let input invalidate both calls.
            if (retry && "-1".equals(result)) {
                web.postDelayed(() -> {
                    if (preparing && valid(id)) shift(delta, id, false);
                }, 100);
                return;
            }
            if ("0".equals(result) || "-1".equals(result)) {
                preparing = false;
                reveal();
                return;
            }
            boolean confirm = "2".equals(result);
            if (!confirm && !"true".equals(result)) { stop(); return; }
            // Crossing a chapter can require rasterizing an illustration.
            // Give the compositor another frame before sampling that buffer.
            web.postDelayed(() -> {
                if (!valid(id)) return;
                Bitmap target = delta == 1 ? next : previous;
                try {
                    capture(target);
                } catch (OutOfMemoryError | RuntimeException unavailable) {
                    stop();
                    return;
                }
                waitingForBoundaryRestore = confirm && id != 0;
                web.evaluateJavascript(FINISH, value -> {
                    if (!valid(id)) return;
                    int number;
                    try { number = Integer.parseInt(value); }
                    catch (NumberFormatException invalid) { stop(); return; }
                    if (expiredCapture || number < 1 || (pageNumber != 0 && number != pageNumber)
                            || target.sameAs(page)) {
                        // A delayed font/layout pass can leave the previous
                        // compositor frame in both buffers. Never display it
                        // as a turn. Rebuild only after a real navigation.
                        preparing = hasNext = hasPrevious = false;
                        pageNumber = 0;
                        // The cover still shows the current page. Drop it for
                        // the next WebView draw without forcing an identical
                        // full-page repaint just before the next input.
                        if (expiredCapture) cover = null;
                        else unmaskWhenRestored(id);
                        return;
                    }
                    pageNumber = number;
                    // The JS acknowledgement has already restored the DOM.
                    // A chapter boundary can include a tappable image. Wait
                    // for the actual app command in both directions there.
                    preparing = false;
                    if (delta == 1) {
                        hasNext = true;
                        confirmNext = confirm;
                    } else {
                        hasPrevious = true;
                        confirmPrevious = confirm;
                    }
                    unmaskWhenRestored(id);
                });
            }, confirm ? 135 : 70);
        });
    }

    private void input(MotionEvent event) {
        if (!visible()) { stop(); return; }
        // An immediate tap during allocation still belongs to the reader.
        // Seed from the settled destination instead of abandoning this book.
        if (page == null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
                stop();
                return;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                Object pending = new Object();
                openingInput = pending;
                web.postDelayed(() -> { if (valid(0) && openingInput == pending) stop(); }, 4500);
            }
            return;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (pressed != 0) { stop(); return; }
            downX = event.getX();
            downY = event.getY();
            int delta = downX > width * .81f ? 1 : downX < width * .19f ? -1 : 0;
            if (delta == 0 || downY < slop || downY > height - slop) { stop(); return; }
            pressed = delta;
            int id = ++generation;
            if (preparing) {
                // Invalidate the pending capture, not the opposite neighbour.
                // Queue the restore before WebView receives the original down.
                preparing = false;
                web.evaluateJavascript(FINISH, null);
            }
            if (delta == 1 ? hasNext && !confirmNext : hasPrevious && !confirmPrevious) {
                cover = delta == 1 ? next : previous;
                web.invalidate();
            } else if (cover != page) reveal();
            // No matching native turn means a menu, selection or held tap.
            web.postDelayed(() -> { if (valid(id)) stop(); }, 245);
        } else if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1 ||
                Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
            stop();
        } else if (action == MotionEvent.ACTION_UP && pressed != 0) {
            int id = ++generation;
            // Only wait longer when nothing has been predicted. A real
            // menu, selection or cancelled gesture must never be hidden.
            boolean unpainted = cover == null || cover == page;
            if (unpainted) unmaskWhenRestored(id);
            long wait = unpainted ? (id == 2 ? 4500 : 950) : 350;
            web.postDelayed(() -> { if (valid(id)) stop(); }, wait);
        }
    }

    private void turn(int delta) {
        if (page == null) {
            openingInput = null;
            resumeAfter = SystemClock.uptimeMillis() + 320;
            begin();
            return;
        }
        if (pressed != delta || !visible()) { stop(); return; }
        pressed = 0;
        int id = ++generation;
        if (delta == 1 ? hasNext && confirmNext : hasPrevious && confirmPrevious) {
            cover = delta == 1 ? next : previous;
            web.invalidate();
        }
        if (cover == null || cover == page) {
            // A quick repeat outran rendering. The restore was submitted
            // before the down event. A matching navigation can now paint
            // directly, without waiting for the idle compositor timeout.
            reveal();
            hasNext = hasPrevious = false;
            pageNumber = 0;
            web.postDelayed(() -> refresh(delta, id), 560);
            return;
        }
        Bitmap old = page;
        page = cover;
        pageNumber += delta;
        if (delta == 1) {
            next = previous;
            previous = old;
            hasNext = false;
            hasPrevious = true;
            confirmPrevious = confirmNext;
        } else {
            previous = next;
            next = old;
            hasNext = true;
            hasPrevious = false;
            confirmNext = confirmPrevious;
        }
        // The reverse frame now holds the flag for the boundary just
        // crossed. Give illustrated pages more time to paint by starting
        // their next preview as soon as we would after the opening turn.
        boolean crossed = delta == 1 ? confirmPrevious : confirmNext;
        web.postDelayed(() -> prepare(delta, id), crossed ? 320 : 475);
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        generation++;
        if (current(web) == this) active = null;
        web.removeOnAttachStateChangeListener(this);
        web.removeOnLayoutChangeListener(this);
        ViewTreeObserver tree = web.getViewTreeObserver();
        if (tree.isAlive()) tree.removeOnWindowFocusChangeListener(this);
        if (preparing && web.isAttachedToWindow()) web.evaluateJavascript(FINISH, null);
        reveal();
        opacity = null;
        waitingFrames = null;
        page = previous = next = null;
    }

    @Override public void onWindowFocusChanged(boolean focused) { if (!focused) stop(); }
    @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
            int oldLeft, int oldTop, int oldRight, int oldBottom) {
        if (right - left != width || bottom - top != height) stop();
    }
    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { stop(); }
}
