package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Method;
import java.util.Locale;

final class LocaleHook {
    private static final String TAG = "MillieLocaleHook";
    private static final ThreadLocal<Boolean> PROBE = new ThreadLocal<>();
    private static Method installed;
    private static int probeCalls;

    static Method install(Context context, Class<?> target) throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 19 || target.getClassLoader() != context.getClassLoader().getParent()) {
            Log.e(TAG, "Skipping hook: expected API 19 and parent-defined target");
            return null;
        }
        if (!DexposedBridge.canDexposed(context)) {
            Log.e(TAG, "canDexposed=false");
            return null;
        }
        Method method = target.getDeclaredMethod("toLanguageTag", Locale.class);
        method.setAccessible(true);
        if (!method.equals(installed)) {
            DexposedBridge.hookMethod(method, new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    Locale locale = (Locale) param.args[0];
                    String language = locale.getLanguage();
                    if (language.isEmpty()) language = "und";
                    else if ("iw".equals(language)) language = "he";
                    else if ("ji".equals(language)) language = "yi";
                    else if ("in".equals(language)) language = "id";
                    String result = language;
                    if (!locale.getCountry().isEmpty()) result += "-" + locale.getCountry();
                    if (!locale.getVariant().isEmpty()) result += "-" + locale.getVariant();
                    boolean probing = Boolean.TRUE.equals(PROBE.get());
                    if (probing) probeCalls++;
                    Log.i(TAG, (probing ? "probe" : "app") + " replacement result=" + result);
                    return result;
                }
            });
            installed = method;
        }
        return method;
    }

    static void verifyDirectCall(Method method) throws ReflectiveOperationException {
        int previous = probeCalls;
        PROBE.set(true);
        try {
            Object result = method.invoke(null, Locale.KOREA);
            Log.i(TAG, "directVerified=" + ("ko-KR".equals(result) && probeCalls == previous + 1));
        } finally {
            PROBE.remove();
        }
    }
}
