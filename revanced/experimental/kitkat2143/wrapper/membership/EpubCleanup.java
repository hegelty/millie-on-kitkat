package me.hegelty.kitkatwrapper;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Keep the reader's normal close synchronous. Only its finalizer runs off the UI thread. */
final class EpubCleanup extends XC_MethodHook {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Field chapter;
    private final Field delegate;
    private final Method close;

    static void install(ClassLoader loader) {
        if (Build.VERSION.SDK_INT != 19) return;
        try {
            Class<?> type = loader.loadClass("kr.co.millie.core.epubbase.EPubView");
            Field chapter = type.getDeclaredField("mChapterWebView");
            Field delegate = type.getDeclaredField("delegate");
            Method close = type.getMethod("closeEPub");
            if (!ViewGroup.class.isAssignableFrom(type) || !WebView.class.isAssignableFrom(chapter.getType())
                    || delegate.getType().isPrimitive() || close.getReturnType() != void.class) return;
            chapter.setAccessible(true);
            delegate.setAccessible(true);
            DexposedBridge.hookMethod(type.getDeclaredMethod("finalize"), new EpubCleanup(chapter, delegate, close));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // An unfamiliar reader must not disable the other viewer hooks.
        }
    }

    private EpubCleanup(Field chapter, Field delegate, Method close) {
        this.chapter = chapter;
        this.delegate = delegate;
        this.close = close;
    }

    @Override protected void beforeHookedMethod(MethodHookParam param) {
        // EPubView.finalize() always calls closeEPub(), even after a normal
        // close removed the chapter and destroyed the WebView. Never call it
        // from FinalizerDaemon, including when the main looper is shutting down.
        ViewGroup holder = (ViewGroup) param.thisObject;
        main.post(() -> releaseIfOwned(holder));
        param.setResult(null);
    }

    private void releaseIfOwned(ViewGroup holder) {
        try {
            // Check the parent's child array without calling the possibly
            // destroyed WebView. A normal close may have run since posting.
            View child = (View) chapter.get(holder);
            if (child == null || holder.indexOfChild(child) < 0) return;
            // An abandoned reader cannot deliver a new completion callback.
            delegate.set(holder, null);
            close.invoke(holder);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            Log.w("MillieUiCompat", "EPUB final cleanup unavailable");
        }
    }
}
