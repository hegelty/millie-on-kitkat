package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.graphics.Rect;
import android.util.Log;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** AppCompat 1.4.1 uses Configuration.locale and FitWindows on KitKat. */
public class LegacyAppCompatProvider extends UpperLocaleProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader loader) {
        boolean installed = installDrawable(loader);
        return installInsets(this, loader) || installed;
    }

    static boolean installInsets(UpperLocaleProvider provider, ClassLoader loader) {
        boolean view = provider.installIfPresent("ViewCompat insets", () -> hookViewInsets(loader));
        return provider.installIfPresent("AppCompat decor insets", () -> restoreDecorInsets(loader)) || view;
    }

    private static void hookViewInsets(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> viewCompat = Class.forName("androidx.core.view.ViewCompat", false, loader);
        Class<?> listener = Class.forName("androidx.core.view.OnApplyWindowInsetsListener", false, loader);
        Method setListener = viewCompat.getDeclaredMethod("setOnApplyWindowInsetsListener", View.class, listener);
        DexposedBridge.hookMethod(setListener, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                Log.i("MillieUiCompat", "ViewCompat insets API 19");
                return null;
            }
        });
    }

    private static void restoreDecorInsets(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> group = Class.forName("androidx.appcompat.widget.FitWindowsViewGroup", false, loader);
        Class<?> listener = Class.forName(group.getName() + "$OnFitSystemWindowsListener", false, loader);
        Method set = group.getMethod("setOnFitSystemWindowsListener", listener);
        Class<?> delegate = Class.forName("androidx.appcompat.app.AppCompatDelegateImpl", false, loader);
        Method guard = delegate.getDeclaredMethod("updateStatusGuard",
                Class.forName("androidx.core.view.WindowInsetsCompat", false, loader), Rect.class);
        guard.setAccessible(true);
        DexposedBridge.hookMethod(delegate.getDeclaredMethod("createSubDecor"), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (param.hasThrowable() || !group.isInstance(param.getResult())) return;
                Object owner = param.thisObject;
                Object callback = Proxy.newProxyInstance(loader, new Class<?>[]{listener}, (proxy, method, args) -> {
                    if ("onFitSystemWindows".equals(method.getName())) {
                        Rect insets = (Rect) args[0];
                        insets.top = (Integer) guard.invoke(owner, null, insets);
                        return null;
                    }
                    if ("equals".equals(method.getName())) return proxy == args[0];
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    return "KitKat FitWindows listener";
                });
                set.invoke(param.getResult(), callback);
                Log.i("MillieUiCompat", "AppCompat FitWindows listener installed");
            }
        });
    }
}
