package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.cert.CertPathValidatorException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Restore the API checks removed from Core in the API 24 build. */
final class KitKatWidgets {
    static void install(Context context, ClassLoader loader, KitKatAdapters adapters)
            throws ReflectiveOperationException {
        String[][] groups = Core19.METHODS;
        String[] names = new String[groups.length + 1];
        for (int i = 0; i < groups.length; i++) names[i] = "androidx.core." + groups[i][0] + "KitKat";
        names[groups.length] = "androidx.core.content.ContextKitKat$LegacyServiceMapHolder";
        adapters.load(context, loader, names);
        int count = 0;
        for (int i = 0; i < groups.length; i++) {
            Class<?> target = loader.loadClass("androidx.core." + groups[i][0] + "Compat");
            List<String> selected = Arrays.asList(groups[i]);
            for (Method method : loader.loadClass(names[i]).getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers()) || !selected.contains(method.getName())) continue;
                Method original = target.getDeclaredMethod(method.getName(), method.getParameterTypes());
                if (!Modifier.isStatic(original.getModifiers()) || original.getReturnType() != method.getReturnType())
                    throw new NoSuchMethodException(original.toString());
                method.setAccessible(true);
                count++;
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
        android.util.Log.i("MillieUiCompat", "Core 1.13 SDK 19 methods installed=" + count);
    }

    // Core's static CONSUMED value itself creates a Builder. Choose the
    // base implementation before first use, including the copy constructor.
    static void installInsets(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> insets = loader.loadClass("androidx.core.view.WindowInsetsCompat");
        Class<?> builder = loader.loadClass(insets.getName() + "$Builder");
        Field implementation = builder.getDeclaredField("mImpl");
        implementation.setAccessible(true);
        for (Class<?>[] args : new Class<?>[][]{ {}, {insets} }) {
            Constructor<?> legacy = implementation.getType().getDeclaredConstructor(args);
            legacy.setAccessible(true);
            DexposedBridge.hookMethod(builder.getDeclaredConstructor(args), new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                    implementation.set(param.thisObject, legacy.newInstance(param.args));
                    return null;
                }
            });
        }
    }

    static void installLocales(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> list = loader.loadClass("androidx.core.os.LocaleListCompat");
        Method legacy = list.getDeclaredMethod("forLanguageTagCompat", String.class);
        legacy.setAccessible(true);
        Class<?> api21 = loader.loadClass(list.getName() + "$Api21Impl");
        DexposedBridge.hookMethod(api21.getDeclaredMethod("forLanguageTag", String.class),
                new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                        return legacy.invoke(null, param.args);
                    }
                });
        Class<?> wrapper = loader.loadClass("androidx.core.os.LocaleListCompatWrapper");
        constant(wrapper, "getLikelyScript", "", Locale.class);
        // The API 21 ICU initializer looks for addLikelySubtags(Locale), but
        // KitKat has only the String overload. Use Core's pre-21 language match.
        Method score = wrapper.getDeclaredMethod("matchScore", Locale.class, Locale.class);
        score.setAccessible(true);
        DexposedBridge.hookMethod(list.getDeclaredMethod("matchesLanguageAndScript", Locale.class, Locale.class),
                new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                        return (Integer) score.invoke(null, param.args) != 0;
                    }
                });
    }

    static void installScroll(ClassLoader loader) throws ReflectiveOperationException {
        constant(loader.loadClass("androidx.core.widget.NestedScrollView$Api21Impl"),
                "getClipToPadding", true, android.view.ViewGroup.class);
        Class<?> animator = loader.loadClass("androidx.core.view.ViewPropertyAnimatorCompat");
        for (String name : new String[]{"z", "zBy", "translationZ", "translationZBy"}) {
            DexposedBridge.hookMethod(animator.getDeclaredMethod(name, float.class), new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    return param.thisObject;
                }
            });
        }
    }

    static void installPopup(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> popup = loader.loadClass("androidx.appcompat.widget.MenuPopupWindow");
        constant(popup, "setEnterTransition", null, Object.class);
        constant(popup, "setExitTransition", null, Object.class);
        constant(loader.loadClass("androidx.appcompat.widget.DropDownListView$Api21Impl"),
                "drawableHotspotChanged", null, View.class, float.class, float.class);
    }

    static void installMeasurement(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> layer = android.graphics.drawable.LayerDrawable.class;
        constant(loader.loadClass("androidx.appcompat.widget.AppCompatProgressBarHelper$Api23Impl"),
                "transferLayerProperties", null, layer, layer, int.class);
        // Auto-size still tests the measured line count against maxLines.
        // StaticLayout.Builder itself is not available until Android 6.
        Class<?> helper = loader.loadClass("androidx.appcompat.widget.AppCompatTextViewAutoSizeHelper");
        Field paint = helper.getDeclaredField("mTempTextPaint");
        Field text = helper.getDeclaredField("mTextView");
        paint.setAccessible(true);
        text.setAccessible(true);
        DexposedBridge.hookMethod(helper.getDeclaredMethod("createLayout", CharSequence.class,
                android.text.Layout.Alignment.class, int.class, int.class), new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                android.widget.TextView label = (android.widget.TextView) text.get(param.thisObject);
                return new android.text.StaticLayout((CharSequence) param.args[0],
                        (android.text.TextPaint) paint.get(param.thisObject), (Integer) param.args[2],
                        (android.text.Layout.Alignment) param.args[1], label.getLineSpacingMultiplier(),
                        label.getLineSpacingExtra(), label.getIncludeFontPadding());
            }
        });
    }

    static void installAttributes(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("androidx.appcompat.widget.TintTypedArray$Api21Impl");
        Class<?> array = android.content.res.TypedArray.class;
        constant(type, "getChangingConfigurations", 0, array);
        DexposedBridge.hookMethod(type.getDeclaredMethod("getType", array, int.class), new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                android.content.res.TypedArray attrs = (android.content.res.TypedArray) param.args[0];
                android.util.TypedValue value = attrs.peekValue((Integer) param.args[1]);
                return value == null ? android.util.TypedValue.TYPE_NULL : value.type;
            }
        });
    }

    static void installPlatformDefaults(ClassLoader loader) throws ReflectiveOperationException {
        // KitKat has neither per-app external media roots nor power saver.
        constant(loader.loadClass("androidx.core.content.FileProvider$Api21Impl"),
                "getExternalMediaDirs", new java.io.File[0], Context.class);
        constant(loader.loadClass("androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl"),
                "isPowerSaveMode", false, android.os.PowerManager.class);
    }

    static void installDatabaseDirectory(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> sql = loader.loadClass("androidx.sqlite.db.SupportSQLiteCompat$Api21Impl");
        Method directory = loader.loadClass("androidx.core.content.ContextCompat")
                .getDeclaredMethod("getNoBackupFilesDir", Context.class);
        DexposedBridge.hookMethod(sql.getDeclaredMethod("getNoBackupFilesDir", Context.class),
                new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                        return directory.invoke(null, param.args);
                    }
                });
    }

    static void installOptions(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> options = loader.loadClass("androidx.core.app.ActivityOptionsCompat");
        Constructor<?> legacy = options.getDeclaredConstructor();
        legacy.setAccessible(true);
        for (Method method : options.getDeclaredMethods()) {
            switch (method.getName()) {
                case "makeClipRevealAnimation":
                case "makeSceneTransitionAnimation":
                case "makeTaskLaunchBehind":
                case "makeBasic":
                    DexposedBridge.hookMethod(method, new XC_MethodReplacement() {
                        @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                            return legacy.newInstance();
                        }
                    });
                    break;
            }
        }
        constant(loader.loadClass(options.getName() + "$ActivityOptionsCompatImpl"),
                "requestUsageTimeReport", null, android.app.PendingIntent.class);
    }

    static void installNotifications(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> builder = loader.loadClass("androidx.core.app.NotificationCompat$Builder");
        Field notification = builder.getDeclaredField("mNotification");
        notification.setAccessible(true);
        // Before AudioAttributes, Notification stores the URI and legacy stream directly.
        XC_MethodReplacement sound = new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                android.app.Notification value = (android.app.Notification) notification.get(param.thisObject);
                value.sound = (android.net.Uri) param.args[0];
                value.audioStreamType = param.args.length == 2 ? (Integer) param.args[1]
                        : android.app.Notification.STREAM_DEFAULT;
                return param.thisObject;
            }
        };
        DexposedBridge.hookMethod(builder.getDeclaredMethod("setSound", android.net.Uri.class), sound);
        DexposedBridge.hookMethod(builder.getDeclaredMethod("setSound", android.net.Uri.class, int.class), sound);
        Class<?> manager = loader.loadClass("androidx.core.app.NotificationManagerCompat");
        constant(manager, "getCurrentInterruptionFilter", 0);
        DexposedBridge.hookMethod(manager.getDeclaredMethod("getActiveNotifications"), new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                return new java.util.ArrayList<>();
            }
        });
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
        Class<?> window = loader.loadClass("androidx.core.view.accessibility.AccessibilityWindowInfoCompat");
        constant(window, "obtain", null);
        constant(window, "obtain", null, window);
        constant(loader.loadClass(node.getName() + "$CollectionInfoCompat"), "getSelectionMode", 0);
        constant(loader.loadClass(node.getName() + "$CollectionItemInfoCompat"), "isSelected", false);

        // The constructor and static fields of AccessibilityActionCompat
        // resolve platform action objects even before addAction() runs.
        Class<?> view = loader.loadClass("androidx.core.view.ViewCompat");
        Class<?> command = loader.loadClass("androidx.core.view.accessibility.AccessibilityViewCommand");
        constant(view, "addAccessibilityAction", View.NO_ID, View.class, CharSequence.class, command);
        constant(view, "replaceAccessibilityAction", null, View.class, action, CharSequence.class, command);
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
