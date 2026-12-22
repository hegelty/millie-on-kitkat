package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Window;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.WebView;
import android.widget.ImageView;
import me.crema.millietls.EpubTouchCompat;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Field;

/** Resolve the direct content child measured by the KitKat framework decor. */
final class KitKatDecorContent {
    static void installTouch(ClassLoader loader) throws ReflectiveOperationException {
        installTouch(loader, false);
    }

    static void installTouch(ClassLoader loader, boolean hasInlineBridge) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("kr.co.millie.core.epubbase.EPubWebView");
        // The bundled reader has only a timeout marker in the base page.
        DexposedBridge.hookMethod(WebView.class.getDeclaredMethod("loadDataWithBaseURL",
                String.class, String.class, String.class, String.class, String.class), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!type.isInstance(param.thisObject)) return;
                String script = (String) param.args[1];
                String result = EpubLayoutBatch.rewriteViewer(script,
                        ViewConfiguration.getLongPressTimeout(), EpubTouchCompat::rewrite,
                        hasInlineBridge ? (String) param.args[0] : null);
                if (result != script) {
                    param.args[1] = result;
                    Log.i("MillieUiCompat", "EPUB touch settings applied");
                }
            }
        });
    }

    // The viewer has its own controls. Avoid creating a second, framework action bar
    // when AndroidX dispatches hardware keys in immersive mode on API 19.
    static void installViewer(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> viewer = loader.loadClass("kr.co.millie.eink.epub.EPubViewActivity");
        installLoadingFrame(loader, viewer);
        EpubPagePreview.install();
        EpubCleanup.install(loader);
        DexposedBridge.hookMethod(viewer.getDeclaredMethod("onCreate", Bundle.class), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                ((Activity) param.thisObject).requestWindowFeature(Window.FEATURE_NO_TITLE);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                Activity activity = (Activity) param.thisObject;
                View decor = activity.getWindow().getDecorView();
                EpubMapper.attach(decor);
                decor.post(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    watchLoadingImage(activity);
                    EpubLoadingView.attach(activity);
                });
            }
        });
    }

    // The e-ink reader already stops this decorative GIF at its first draw.
    // Use the prepared frame for this exact empty loading slot. This
    // leaves visibility and the progress text with the original binding.
    private static void installLoadingFrame(ClassLoader loader, Class<?> viewer) {
        if (android.os.Build.VERSION.SDK_INT != 19) return;
        try {
            Class<?> adapters = loader.loadClass("kr.co.millie.eink.basekit.BindingAdapters");
            DexposedBridge.hookMethod(adapters.getDeclaredMethod("loadGifRes", ImageView.class, int.class),
                    new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    ImageView image = (ImageView) param.args[0];
                    if (image == null || image.getDrawable() != null || !(image.getParent() instanceof ViewGroup)) return;
                    ViewGroup parent = (ViewGroup) image.getParent();
                    Context owner = image.getContext();
                    for (int i = 0; i < 8 && owner instanceof ContextWrapper &&
                            !(owner instanceof Activity); i++) {
                        owner = ((ContextWrapper) owner).getBaseContext();
                    }
                    boolean shelf = owner instanceof Activity &&
                            "kr.co.millie.eink.bookshelf.BookshelfActivity".equals(owner.getClass().getName());
                    if ((!shelf && !viewer.isInstance(owner)) || parent.getChildAt(0) != image) return;
                    if (!(param.args[1] instanceof Integer)) return;
                    int id = (int) param.args[1];
                    android.content.res.Resources res = image.getResources();
                    try {
                        String pkg = owner.getPackageName();
                        if (id == 0 || id != res.getIdentifier("progress_loading", "raw", pkg) ||
                                parent.getId() <= 0 || parent.getId() != res.getIdentifier("bookshelf_loading", "id", pkg)) return;
                        if (shelf) {
                            ShelfLoadingImage.watch(image, parent, id);
                            return;
                        }
                        Bitmap frame = EpubMapper.takeLoadingFrame(id);
                        if (frame == null) return;
                        image.setImageBitmap(frame);
                        param.setResult(null);
                    } catch (RuntimeException ignored) {
                        // Keep the app's loader and the pre-draw animation stop.
                    }
                }
            });
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // Optional on variants with a different binding adapter.
        }
    }

    // The e-ink reader has a separate loading message. Keep the decorative
    // GIF's current frame instead of invalidating the panel at 10 Hz, even
    // while visible. Glide can restart it when the Activity resumes.
    private static void watchLoadingImage(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        int id = activity.getResources().getIdentifier("bookshelf_loading", "id", activity.getPackageName());
        View overlay = id == 0 ? null : activity.findViewById(id);
        if (!(overlay instanceof ViewGroup)) return;
        View child = ((ViewGroup) overlay).getChildAt(0);
        if (!(child instanceof ImageView)) return;
        ImageView image = (ImageView) child;
        // Observe existing draws only. No timer or invalidation on idle pages.
        image.getViewTreeObserver().addOnPreDrawListener(() -> {
            Drawable drawable = image.getDrawable();
            if (drawable instanceof Animatable && ((Animatable) drawable).isRunning()) {
                ((Animatable) drawable).stop();
            }
            return true;
        });
    }

    static WebView findViewer(View view) {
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
