package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.content.res.Configuration;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Method;
import java.util.Locale;

/** Restores AppCompat's single-locale path on KitKat. */
public class UpperLocaleProvider extends LocaleProvider {
    protected interface Registration {
        void install() throws ReflectiveOperationException;
    }

    protected final boolean installIfPresent(String name, Registration registration) {
        try {
            registration.install();
            Log.i("MillieUiCompat", "Installed " + name);
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            Log.w("MillieUiCompat", "Unavailable " + name, e);
            return false;
        }
    }

    @Override protected final boolean install(Context context) {
        ClassLoader loader = context.getClassLoader().getParent();
        if (loader == null || !DexposedBridge.canDexposed(context)) return false;
        return registerHooks(context, loader);
    }

    protected boolean registerHooks(Context context, ClassLoader loader) {
        boolean locale = installIfPresent("AppCompat locales", () -> installLocales(loader));
        return installDrawable(loader) || locale;
    }

    protected final boolean installDrawable(ClassLoader loader) {
        return installIfPresent("ContextCompat drawable", () -> hookDrawable(loader));
    }

    private static void installLocales(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> delegate = Class.forName("androidx.appcompat.app.AppCompatDelegateImpl", false, loader);
        Method read = delegate.getDeclaredMethod("getConfigurationLocales", Configuration.class);
        Class<?> list = read.getReturnType();
        if (!"androidx.core.os.LocaleListCompat".equals(list.getName())) {
            throw new NoSuchMethodException("Unexpected getConfigurationLocales return type");
        }
        final Method create = list.getDeclaredMethod("create", Locale[].class);
        read.setAccessible(true);
        create.setAccessible(true);
        DexposedBridge.hookMethod(read, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                Locale locale = ((Configuration) param.args[0]).locale;
                Object result = create.invoke(null, (Object) new Locale[]{locale});
                Log.i("MillieLocaleHook", "configurationLocales returned for " + locale);
                return result;
            }
        });
    }

    private static void hookDrawable(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> api21 = Class.forName("androidx.core.content.ContextCompat$Api21Impl", false,
                loader);
        Method drawable = api21.getDeclaredMethod("getDrawable", Context.class, int.class);
        drawable.setAccessible(true);
        DexposedBridge.hookMethod(drawable, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                Context target = (Context) param.args[0];
                int id = (Integer) param.args[1];
                return target.getResources().getDrawable(id);
            }
        });
    }
}
