package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.cert.CertPathValidatorException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Restore the API checks removed from Core in the API 24 build. */
final class KitKatWidgets {
    static void install(Context context, ClassLoader loader) throws ReflectiveOperationException {
        String[][] groups = {
            {"widget.CompoundButton", "getButtonDrawable", "getButtonTintList", "getButtonTintMode",
                    "setButtonTintList", "setButtonTintMode"},
            {"widget.ImageView", "getImageTintList", "getImageTintMode", "setImageTintList", "setImageTintMode"},
            {"widget.TextView", "setTextAppearance", "setCompoundDrawableTintList", "getCompoundDrawableTintList",
                    "setCompoundDrawableTintMode", "getCompoundDrawableTintMode", "setTextMetricsParams"},
            {"view.View", "setBackgroundTintList", "setBackgroundTintMode", "getBackgroundTintList",
                    "getBackgroundTintMode", "setElevation", "getElevation", "setTranslationZ", "getTranslationZ",
                    "setZ", "getZ", "setTransitionName", "getTransitionName", "getRootWindowInsets",
                    "requestApplyInsets", "getScrollIndicators", "setScrollIndicators", "isImportantForAccessibility"},
            {"graphics.drawable.Drawable", "applyTheme", "canApplyTheme", "getColorFilter",
                    "getLayoutDirection", "inflate", "setHotspot", "setHotspotBounds", "setLayoutDirection",
                    "setTint", "setTintList", "setTintMode", "wrap"},
            {"content.Context", "getCodeCacheDir", "getColor", "getColorStateList", "getNoBackupFilesDir",
                    "getSystemService", "getSystemServiceName"},
            {"content.res.Resources", "getColor", "getColorStateList", "getDrawable", "getDrawableForDensity"},
            {"widget.EdgeEffect", "onPull"},
            {"widget.PopupWindow", "getOverlapAnchor", "setOverlapAnchor", "getWindowLayoutType", "setWindowLayoutType"},
            {"widget.CheckedTextView", "getCheckMarkTintList", "getCheckMarkTintMode",
                    "setCheckMarkTintList", "setCheckMarkTintMode"},
            {"view.ViewGroup", "getNestedScrollAxes", "isTransitionGroup", "setTransitionGroup"},
            {"view.animation.PathInterpolator", "create"},
            {"graphics.Paint", "hasGlyph"},
            {"os.Message", "isAsynchronous", "setAsynchronous"}
        };
        String[] names = new String[groups.length + 1];
        for (int i = 0; i < groups.length; i++) names[i] = "androidx.core." + groups[i][0] + "KitKat";
        names[groups.length] = "androidx.core.view.ViewKitKat$$ExternalSyntheticLambda0";
        UiCompatProvider.loadAdapters(context, loader, names);
        for (int i = 0; i < groups.length; i++) {
            Class<?> target = loader.loadClass("androidx.core." + groups[i][0] + "Compat");
            List<String> selected = Arrays.asList(groups[i]);
            for (Method method : loader.loadClass(names[i]).getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers()) || !selected.contains(method.getName())) continue;
                Method original = target.getDeclaredMethod(method.getName(), method.getParameterTypes());
                DexposedBridge.hookMethod(original, new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            return method.invoke(null, param.args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
                });
            }
        }
    }

    // Match Core 1.13's pre-21 defaults for metadata KitKat cannot represent.
    // Retain the integer action API, including click, focus and scroll actions.
    static void installAccessibility(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> node = loader.loadClass("androidx.core.view.accessibility.AccessibilityNodeInfoCompat");
        // Dalvik resolves all return types in getDeclaredMethods(), including
        // ExtraRenderingInfo (API 33). Only resolve signatures present on API 19.
        constant(node, "getActionList", Collections.emptyList());
        constant(node, "getMaxTextLength", -1);
        constant(node, "setMaxTextLength", null, int.class);
        constant(node, "isContextClickable", false);
        constant(node, "setContextClickable", null, boolean.class);
        constant(node, "getWindow", null);
        constant(node, "getError", null);
        constant(node, "setError", null, CharSequence.class);
        for (String suffix : new String[]{"Before", "After"}) {
            constant(node, "getTraversal" + suffix, null);
            constant(node, "setTraversal" + suffix, null, View.class);
            constant(node, "setTraversal" + suffix, null, View.class, int.class);
        }
        constant(node, "removeChild", false, View.class);
        constant(node, "removeChild", false, View.class, int.class);
        Class<?> action = loader.loadClass(node.getName() + "$AccessibilityActionCompat");
        constant(node, "addAction", null, action);
        constant(node, "removeAction", false, action);
    }

    private static void constant(Class<?> type, String name, Object value, Class<?>... args)
            throws NoSuchMethodException {
        DexposedBridge.hookMethod(type.getDeclaredMethod(name, args), XC_MethodReplacement.returnConstant(value));
    }

    // Only the viewer's error classifier needs the message fallback on API 19.
    // Do not change the exception, its cause chain, or certificate validation.
    static void installErrors(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> errors = loader.loadClass("kr.co.millie.eink.core.model.viewer.CertificateTimeFailureKt");
        DexposedBridge.hookMethod(errors.getDeclaredMethod("isTimeValidationFailure", Throwable.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args[0] instanceof CertPathValidatorException) {
                            param.args[0] = new Exception(((Throwable) param.args[0]).getMessage());
                        }
                    }
                });
    }
}
