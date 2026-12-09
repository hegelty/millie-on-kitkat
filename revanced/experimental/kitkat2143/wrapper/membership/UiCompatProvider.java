package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.graphics.Rect;
import android.util.Log;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import dalvik.system.DexFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

public class UiCompatProvider extends UpperLocaleProvider {
    @Override protected boolean install(Context context) throws ReflectiveOperationException {
        if (!super.install(context)) return false;
        ClassLoader loader = context.getClassLoader().getParent();
        Class<?> viewCompat = Class.forName("androidx.core.view.ViewCompat", false, loader);
        Class<?> listener = Class.forName("androidx.core.view.OnApplyWindowInsetsListener", false, loader);
        Method setListener = viewCompat.getDeclaredMethod("setOnApplyWindowInsetsListener", View.class, listener);
        DexposedBridge.hookMethod(setListener, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                Log.i("MillieUiCompat", "ViewCompat insets API 19");
                return null;
            }
        });

        restoreDecorInsets(loader);

        Class<?> builder = Class.forName("androidx.core.app.NotificationCompat$Builder", false, loader);
        Class<?> adapter;
        try {
            adapter = loadAdapters(context, builder.getClassLoader());
        } catch (IOException e) {
            throw new ReflectiveOperationException("Could not load KitKat AndroidX adapters", e);
        }
        Constructor<?> constructor = adapter.getDeclaredConstructor(builder);
        constructor.setAccessible(true);
        Method build = adapter.getDeclaredMethod("build");
        build.setAccessible(true);
        DexposedBridge.hookMethod(builder.getDeclaredMethod("build"), new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                try {
                    Object result = build.invoke(constructor.newInstance(param.thisObject));
                    Log.i("MillieUiCompat", "Notification built on API 19");
                    return result;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        });
        installVersionHooks(loader);
        return true;
    }

    protected void installVersionHooks(ClassLoader loader) throws ReflectiveOperationException {
        KitKatNetworkWatcher.install(loader);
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

    // These pinned classes use the existing AndroidX runtime packages. Load
    // the original API guards before the affected classes are initialized.
    private static Class<?> loadAdapters(Context context, ClassLoader loader)
            throws IOException, ClassNotFoundException {
        File dir = context.getDir("kitkat-androidx", Context.MODE_PRIVATE);
        File input = File.createTempFile("builder", ".dex", dir);
        File optimized = new File(input.getPath() + ".odex");
        try {
            try (InputStream in = context.getAssets().open("kitkat-androidx.dex");
                    FileOutputStream out = new FileOutputStream(input)) {
                byte[] bytes = new byte[8192];
                int count;
                while ((count = in.read(bytes)) != -1) out.write(bytes, 0, count);
            }
            DexFile dex = DexFile.loadDex(input.getPath(), optimized.getPath(), 0);
            try {
                String state = "androidx.lifecycle.SavedStateHandle";
                for (String suffix : new String[]{"", "$Companion", "$SavingStateLiveData", "$$ExternalSyntheticLambda0"}) {
                    if (dex.loadClass(state + suffix, loader) == null) throw new ClassNotFoundException(state + suffix);
                }
                String name = "androidx.core.app.KitKatNotificationBuilder";
                Class<?> type = dex.loadClass(name, loader);
                if (type == null || type.getClassLoader() != loader) throw new ClassNotFoundException(name);
                return type;
            } finally {
                dex.close();
            }
        } finally {
            input.delete();
            optimized.delete();
        }
    }
}
