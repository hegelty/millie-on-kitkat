package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.util.Log;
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

public class UiCompatProvider extends UpperLocaleProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader loader) {
        boolean installed = super.registerHooks(context, loader);
        installed |= LegacyAppCompatProvider.installInsets(this, loader);
        installed |= installIfPresent("SavedStateHandle", () -> loadAdapters(context, loader, true));
        installed |= installIfPresent("NotificationCompat", () -> installNotification(context, loader));
        installed |= installIfPresent("version hooks", () -> installVersionHooks(loader));
        return installed;
    }

    private static void installNotification(Context context, ClassLoader loader)
            throws ReflectiveOperationException {
        Class<?> builder = Class.forName("androidx.core.app.NotificationCompat$Builder", false, loader);
        Class<?> adapter = loadAdapters(context, builder.getClassLoader(), false);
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
    }

    // These pinned classes use the existing AndroidX runtime packages. Load
    // the original API guards before the affected classes are initialized.
    private static Class<?> loadAdapters(Context context, ClassLoader loader, boolean stateOnly)
            throws ReflectiveOperationException {
        try {
            return loadDex(context, loader, stateOnly);
        } catch (IOException e) {
            throw new ReflectiveOperationException("Could not load KitKat AndroidX adapters", e);
        }
    }

    private static Class<?> loadDex(Context context, ClassLoader loader, boolean stateOnly)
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
                if (stateOnly) {
                    String state = "androidx.lifecycle.SavedStateHandle";
                    for (String suffix : new String[]{"", "$Companion", "$SavingStateLiveData", "$$ExternalSyntheticLambda0"}) {
                        if (dex.loadClass(state + suffix, loader) == null) throw new ClassNotFoundException(state + suffix);
                    }
                    return null;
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
