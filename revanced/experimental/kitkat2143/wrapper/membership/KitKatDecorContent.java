package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Window;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.widget.ImageView;
import me.crema.millietls.EpubTouchCompat;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Field;

/** Resolve the direct content child measured by the KitKat framework decor. */
final class KitKatDecorContent {
    private static final String TOUCH_TIMER =
            "this._isTouchStart?this._longPressTimer=setTimeout(i.bind(this),300):i()";

    static void installTouch(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("kr.co.millie.core.epubbase.EPubWebView");
        // Both bundled and downloaded readers arrive inline in the base page.
        DexposedBridge.hookMethod(WebView.class.getDeclaredMethod("loadDataWithBaseURL",
                String.class, String.class, String.class, String.class, String.class), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!type.isInstance(param.thisObject)) return;
                String script = (String) param.args[1];
                String result = EpubTouchCompat.rewrite(script);
                if (result != script) {
                    // A queued touch-up may arrive after the reader's 300 ms
                    // selection timer. Respect the device's long-press setting.
                    int wait = ViewConfiguration.getLongPressTimeout();
                    int at = result.indexOf(TOUCH_TIMER);
                    if (wait > 300 && at >= 0 && at == result.lastIndexOf(TOUCH_TIMER)) {
                        result = result.replace(TOUCH_TIMER, TOUCH_TIMER.replace("300", String.valueOf(wait)));
                        Log.i("MillieUiCompat", "EPUB platform long press");
                    }
                    param.args[1] = result;
                    Log.i("MillieUiCompat", "EPUB temporary focus removed");
                }
            }
        });
    }

    // The viewer has its own controls. Avoid creating a second, framework action bar
    // when AndroidX dispatches hardware keys in immersive mode on API 19.
    static void installViewer(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> viewer = loader.loadClass("kr.co.millie.eink.epub.EPubViewActivity");
        DexposedBridge.hookMethod(viewer.getDeclaredMethod("onCreate", Bundle.class), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                ((Activity) param.thisObject).requestWindowFeature(Window.FEATURE_NO_TITLE);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                Activity activity = (Activity) param.thisObject;
                View decor = activity.getWindow().getDecorView();
                decor.post(() -> watchLoadingImage(activity));
                decor.postDelayed(new Runnable() {
                    int attempts = 0;
                    @Override public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        WebView viewer = findViewer(decor);
                        String state = viewer == null ? null : viewer.getTitle();
                        if ("kitkat-epub-load-ready".equals(state)) return;
                        if ("kitkat-epub-load-failed".equals(state)) {
                            Log.w("MillieUiCompat", "EPUB load incomplete");
                            new AlertDialog.Builder(activity)
                                    .setTitle("책을 열 수 없습니다")
                                    .setMessage("본문을 불러오지 못했습니다. 서재에서 다시 시도해 주세요.")
                                    .setPositiveButton("서재로 돌아가기", (dialog, which) -> activity.finish())
                                    .setOnCancelListener(dialog -> activity.finish())
                                    .show();
                        } else if (++attempts < 90) {
                            decor.postDelayed(this, 1000);
                        }
                    }
                }, 1000);
            }
        });
    }

    // The viewer hides the parent of the loading GIF. Its ImageView stays
    // VISIBLE, so Glide keeps decoding frames even on a completely idle page.
    private static void watchLoadingImage(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        int id = activity.getResources().getIdentifier("bookshelf_loading", "id", activity.getPackageName());
        View overlay = id == 0 ? null : activity.findViewById(id);
        if (!(overlay instanceof ViewGroup)) return;
        View child = ((ViewGroup) overlay).getChildAt(0);
        if (!(child instanceof ImageView)) return;
        ImageView image = (ImageView) child;
        // Observe existing draws only. No timer or invalidation on idle pages.
        image.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            private Animatable paused;

            @Override public boolean onPreDraw() {
                Drawable drawable = image.getDrawable();
                if (drawable != paused) paused = null;
                if (!(drawable instanceof Animatable)) return true;
                Animatable animation = (Animatable) drawable;
                if (!image.isShown()) {
                    if (animation.isRunning()) {
                        animation.stop();
                        paused = animation;
                    }
                } else if (paused == animation) {
                    paused = null;
                    if (!animation.isRunning()) animation.start();
                }
                return true;
            }
        });
    }

    private static WebView findViewer(View view) {
        if (view instanceof WebView) return (WebView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView child = findViewer(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    static void install() throws ReflectiveOperationException {
        Class<?> overlay = Class.forName("com.android.internal.widget.ActionBarOverlayLayout");
        Class<?> layoutParams = Class.forName(overlay.getName() + "$LayoutParams");
        Field content = overlay.getDeclaredField("mContent");
        content.setAccessible(true);
        DexposedBridge.hookMethod(overlay.getDeclaredMethod("pullChildren"), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (param.hasThrowable()) return;
                View target = (View) content.get(param.thisObject);
                if (target == null || target.getId() != android.R.id.content
                        || target.getParent() == param.thisObject) return;
                View child = target;
                for (ViewParent parent = child.getParent(); parent instanceof View; parent = child.getParent()) {
                    if (parent == param.thisObject) {
                        if (layoutParams.isInstance(child.getLayoutParams())) {
                            content.set(parent, child);
                            Log.i("MillieUiCompat", "KitKat decor measured direct content child");
                        }
                        return;
                    }
                    child = (View) parent;
                }
            }
        });
    }
}
