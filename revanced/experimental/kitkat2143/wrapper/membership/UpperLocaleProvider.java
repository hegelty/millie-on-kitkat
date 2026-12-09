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
    @Override protected boolean install(Context context) throws ReflectiveOperationException {
        ClassLoader loader = context.getClassLoader();
        Class<?> delegate = Class.forName("androidx.appcompat.app.AppCompatDelegateImpl", false, loader);
        if (delegate.getClassLoader() != loader.getParent() || !DexposedBridge.canDexposed(context)) {
            return false;
        }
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
        Class<?> api21 = Class.forName("androidx.core.content.ContextCompat$Api21Impl", false,
                delegate.getClassLoader());
        Method drawable = api21.getDeclaredMethod("getDrawable", Context.class, int.class);
        drawable.setAccessible(true);
        DexposedBridge.hookMethod(drawable, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                Context target = (Context) param.args[0];
                int id = (Integer) param.args[1];
                return target.getResources().getDrawable(id);
            }
        });
        return true;
    }
}
