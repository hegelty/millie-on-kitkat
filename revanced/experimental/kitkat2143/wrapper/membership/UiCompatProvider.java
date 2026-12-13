package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import dalvik.system.DexFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import com.taobao.android.dexposed.XC_MethodHook;

public class UiCompatProvider extends UpperLocaleProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader loader) {
        boolean installed = super.registerHooks(context, loader);
        installed |= LegacyAppCompatProvider.installInsets(this, loader);
        installed |= installIfPresent("SavedStateHandle", () -> loadAdapters(context, loader,
                "androidx.lifecycle.SavedStateHandle", "androidx.lifecycle.SavedStateHandle$Companion",
                "androidx.lifecycle.SavedStateHandle$SavingStateLiveData",
                "androidx.lifecycle.SavedStateHandle$$ExternalSyntheticLambda0"));
        installed |= installIfPresent("NotificationCompat", () -> installNotification(context, loader));
        installed |= installIfPresent("login guide", () -> installLoginGuide(loader));
        installed |= installIfPresent("search WebView cookies", () -> installSearchWebView(loader));
        installed |= installIfPresent("version hooks", () -> installVersionHooks(loader));
        return installed;
    }

    private static void installLoginGuide(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> activity = loader.loadClass("kr.co.millie.eink.user.LoginActivity");
        Method onCreate = activity.getDeclaredMethod("onCreate", Bundle.class);
        onCreate.setAccessible(true);
        DexposedBridge.hookMethod(onCreate, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Activity screen = (Activity) param.thisObject;
                for (String name : new String[]{"button_login_guide", "image_login_bottom"}) {
                    int id = screen.getResources().getIdentifier(name, "id", "kr.co.millie.eink");
                    View overlay = id == 0 ? null : screen.findViewById(id);
                    if (overlay != null) {
                        overlay.setVisibility(View.GONE);
                        Log.i("MillieUiCompat", "Login overlay hidden: " + name);
                    }
                }
                int identifier = screen.getResources().getIdentifier(
                        "textField_login_identifier", "id", "kr.co.millie.eink");
                int password = screen.getResources().getIdentifier(
                        "textField_login_password", "id", "kr.co.millie.eink");
                int submit = screen.getResources().getIdentifier(
                        "button_login", "id", "kr.co.millie.eink");
                for (int id : new int[]{identifier, password}) {
                    EditText field = id == 0 ? null : screen.findViewById(id);
                    if (field != null) {
                        // Tab focus alone does not make an editor touch-focusable on KitKat.
                        field.setFocusableInTouchMode(true);
                        field.setTextColor(0xffffffff);
                        field.setHintTextColor(0xffaaaaaa);
                        field.setBackgroundColor(0xff202020);
                        field.invalidate();
                    }
                }
                Button button = submit == 0 ? null : screen.findViewById(submit);
                if (button != null) {
                    button.setTextColor(0xffffffff);
                    button.setBackgroundColor(0xff404040);
                    button.invalidate();
                    Log.i("MillieUiCompat", "Login controls styled on API 19");
                }
            }
        });
    }

    private static void installSearchWebView(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("kr.co.millie.eink.search.view.SearchWebView");
        boolean found = false;
        for (Method method : type.getDeclaredMethods()) {
            if (!"setBffSessionCookie".equals(method.getName())) continue;
            method.setAccessible(true);
            DexposedBridge.hookMethod(method, new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    return null;
                }
            });
            found = true;
        }
        if (!found) throw new NoSuchMethodException("setBffSessionCookie");
        Log.i("MillieUiCompat", "Search WebView third-party cookie call skipped on API 19");
    }

    private static void installNotification(Context context, ClassLoader loader)
            throws ReflectiveOperationException {
        Class<?> builder = Class.forName("androidx.core.app.NotificationCompat$Builder", false, loader);
        String name = "androidx.core.app.KitKatNotificationBuilder";
        Class<?> adapter = loadAdapters(context, builder.getClassLoader(), name);
        if (adapter.getClassLoader() != builder.getClassLoader()) throw new ClassNotFoundException(name);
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
    }

    protected void installVersionHooks(ClassLoader loader) throws ReflectiveOperationException {
        KitKatNetworkWatcher.install(loader);
        installNestedScrolling(loader);
    }

    private static void installNestedScrolling(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> helper = loader.loadClass("androidx.core.view.NestedScrollingChildHelper");
        boolean found = false;
        for (Method method : helper.getDeclaredMethods()) {
            if ("startNestedScroll".equals(method.getName())
                    && method.getReturnType() == boolean.class) {
                DexposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(false));
                found = true;
            } else if ("stopNestedScroll".equals(method.getName())
                    && method.getReturnType() == void.class) {
                DexposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(null));
                found = true;
            }
        }
        if (!found) throw new NoSuchMethodException("NestedScrollingChildHelper");
        Log.i("MillieUiCompat", "Nested scrolling disabled on API 19");
    }

    // These pinned classes use the existing AndroidX runtime packages. Load
    // the original API guards before the affected classes are initialized.
    protected static Class<?> loadAdapters(Context context, ClassLoader loader, String... names)
            throws ReflectiveOperationException {
        try {
            return loadDex(context, loader, names);
        } catch (IOException e) {
            throw new ReflectiveOperationException("Could not load KitKat AndroidX adapters", e);
        }
    }

    private static Class<?> loadDex(Context context, ClassLoader loader, String[] names)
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
                Class<?> type = null;
                for (String name : names) {
                    type = dex.loadClass(name, loader);
                    if (type == null) throw new ClassNotFoundException(name);
                }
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
