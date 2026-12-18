package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.MediaCodecInfo;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.View;
import android.widget.SpinnerAdapter;
import android.widget.TextView;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import org.xmlpull.v1.XmlPullParser;

/** Method-level fallbacks for paths retained by the API 24 library build. */
final class KitKatCalls {
    private interface Call {
        Object call(Object target, Object[] args) throws Throwable;
    }

    private static void replace(Class<?> owner, String name, Call call, Class<?>... types)
            throws NoSuchMethodException {
        DexposedBridge.hookMethod(owner.getDeclaredMethod(name, types), new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                try {
                    return call.call(param.thisObject, param.args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        });
    }

    static void resources(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> xml = loader.loadClass("androidx.appcompat.resources.Compatibility$Api21Impl");
        replace(xml, "getChangingConfigurations", (self, args) -> 0, TypedArray.class);
        replace(xml, "createFromXmlInner", (self, args) -> Drawable.createFromXmlInner(
                (Resources) args[0], (XmlPullParser) args[1], (AttributeSet) args[2]),
                Resources.class, XmlPullParser.class, AttributeSet.class, Resources.Theme.class);
        replace(xml, "inflate", (self, args) -> {
            ((Drawable) args[0]).inflate((Resources) args[1], (XmlPullParser) args[2], (AttributeSet) args[3]);
            return null;
        }, Drawable.class, Resources.class, XmlPullParser.class, AttributeSet.class, Resources.Theme.class);
        String bar = "androidx.appcompat.widget.ActionBarContainer";
        replace(loader.loadClass(bar + "$Api21Impl"), "invalidateOutline", (s, a) -> null, loader.loadClass(bar));
    }

    static void text(ClassLoader loader) throws ReflectiveOperationException {
        String helper = "androidx.appcompat.widget.AppCompatTextHelper";
        Method parse = loader.loadClass("androidx.core.os.LocaleListCompat")
                .getDeclaredMethod("forLanguageTagCompat", String.class);
        parse.setAccessible(true);
        replace(loader.loadClass(helper + "$Api21Impl"), "forLanguageTag",
                (s, a) -> parse.invoke(null, a[0]), String.class);
        replace(loader.loadClass("androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl"), "toLanguageTag",
                (s, a) -> {
                    Locale locale = (Locale) a[0];
                    String tag = locale.getLanguage();
                    if (tag.isEmpty()) tag = "und";
                    if (!locale.getCountry().isEmpty()) tag += "-" + locale.getCountry();
                    if (!locale.getVariant().isEmpty()) tag += "-" + locale.getVariant().replace('_', '-');
                    return tag;
                }, Locale.class);
        replace(loader.loadClass(helper + "$Api28Impl"), "create", (s, a) -> Typeface.create(
                (Typeface) a[0], ((int) a[1] >= 600 ? Typeface.BOLD : 0) | ((boolean) a[2] ? Typeface.ITALIC : 0)),
                Typeface.class, int.class, boolean.class);
    }

    static void metrics(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> text = loader.loadClass("androidx.core.widget.TextViewCompat$Api23Impl");
        replace(text, "getBreakStrategy", (s, a) -> 0, TextView.class);
        replace(text, "getHyphenationFrequency", (s, a) -> 0, TextView.class);
        Class<?> params = loader.loadClass("androidx.core.text.PrecomputedTextCompat$Params");
        Method paint = params.getMethod("getTextPaint");
        Method direction = params.getMethod("getTextDirection");
        Method strategy = params.getMethod("getBreakStrategy");
        Method hyphen = params.getMethod("getHyphenationFrequency");
        // Keep equality and hashing in sync. equals() compares direction separately.
        Call key = (self, ignored) -> {
            TextPaint p = (TextPaint) paint.invoke(self);
            return Arrays.asList(p.getTextSize(), p.getTextScaleX(), p.getTextSkewX(), p.getFlags(),
                    p.getTextLocale(), p.getTypeface(), strategy.invoke(self), hyphen.invoke(self));
        };
        replace(params, "equalsWithoutTextDirection", (s, a) ->
                key.call(s, null).equals(key.call(a[0], null)), params);
        replace(params, "hashCode", (s, a) -> Arrays.asList(key.call(s, null), direction.invoke(s)).hashCode());
        replace(params, "toString", (s, a) -> "Params" + key.call(s, null) + " direction=" + direction.invoke(s));
    }

    static void spinner(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> t = loader.loadClass("androidx.appcompat.widget.AppCompatSpinner$DropDownAdapter");
        // Even instanceof ThemedSpinnerAdapter fails to resolve on 19.
        DexposedBridge.hookMethod(t.getDeclaredConstructor(SpinnerAdapter.class, Resources.Theme.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        param.args[1] = null;
                    }
                });
    }

    static void libraries(ClassLoader loader) throws ReflectiveOperationException {
        String pkg = "com.getkeepsafe.relinker.";
        replace(loader.loadClass(pkg + "ApkLibraryInstaller"), "sourceDirectories",
                (s, a) -> new String[]{((Context) a[0]).getApplicationInfo().sourceDir}, Context.class);
        replace(loader.loadClass(pkg + "SystemLibraryLoader"), "supportedAbis",
                (s, a) -> Build.CPU_ABI2 == null || Build.CPU_ABI2.isEmpty()
                        ? new String[]{Build.CPU_ABI} : new String[]{Build.CPU_ABI, Build.CPU_ABI2});
    }

    static void themes(ClassLoader loader) throws ReflectiveOperationException {
        Constructor<?> themed = loader.loadClass("androidx.appcompat.view.ContextThemeWrapper")
                .getConstructor(Context.class, Resources.Theme.class);
        Method drawable = loader.loadClass("androidx.appcompat.content.res.AppCompatResources")
                .getMethod("getDrawable", Context.class, int.class);
        replace(loader.loadClass("com.bumptech.glide.load.resource.drawable.DrawableDecoderCompat"),
                "loadDrawableV7", (s, a) -> drawable.invoke(null,
                        a[2] == null ? a[0] : themed.newInstance(a[0], a[2]), a[1]),
                Context.class, int.class, Resources.Theme.class);
    }

    static void fonts(ClassLoader loader) throws ReflectiveOperationException {
        // Returning no direct file selects the existing stream decoder.
        replace(loader.loadClass("androidx.core.graphics.TypefaceCompatApi21Impl"),
                "getFile", (s, a) -> null, ParcelFileDescriptor.class);
    }
    // The original inner class cannot be verified on Dalvik. The preverified
    // outer class must stay in its own dex, so keep the same descriptor here.
    static void rewind(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("com.bumptech.glide.load.data.ParcelFileDescriptorRewinder");
        Method seek = ParcelFileDescriptor.class.getMethod("seekTo", long.class);
        Map<Object, ParcelFileDescriptor> descriptors = Collections.synchronizedMap(new WeakHashMap<>());
        DexposedBridge.hookMethod(type.getDeclaredConstructor(ParcelFileDescriptor.class),
                new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) {
                        descriptors.put(param.thisObject, (ParcelFileDescriptor) param.args[0]);
                        return null;
                    }
                });
        // Also cover the erased bridge used by DataRewinder.
        for (Method method : type.getDeclaredMethods()) {
            if (!method.getName().equals("rewindAndGet")) continue;
            DexposedBridge.hookMethod(method, new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) throws IOException {
                    ParcelFileDescriptor fd = descriptors.get(param.thisObject);
                    if (fd == null) throw new IOException("Missing descriptor");
                    try {
                        seek.invoke(fd, 0L);
                        return fd;
                    } catch (InvocationTargetException e) {
                        if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
                        throw new IOException(e.getCause());
                    } catch (IllegalAccessException e) {
                        throw new IOException(e);
                    }
                }
            });
        }
        replace(type, "cleanup", (s, a) -> {
            descriptors.remove(s);
            return null; // The caller owns the descriptor.
        });
    }

    static void decoders(ClassLoader loader) throws ReflectiveOperationException {
        String pkg = "com.bumptech.glide.load.resource.bitmap.";
        replace(loader.loadClass(pkg + "HardwareConfigState"), "isHardwareConfigAllowed",
                (s, a) -> false, int.class, int.class, boolean.class, boolean.class);
        // Only the ByteBuffer video initializer uses MediaDataSource (23).
        // Keep image buffers and video file descriptors on the usual paths.
        replace(loader.loadClass(pkg + "VideoDecoder"), "handles",
                (s, a) -> !(a[0] instanceof java.nio.ByteBuffer),
                Object.class, loader.loadClass("com.bumptech.glide.load.Options"));
        replace(loader.loadClass("com.bumptech.glide.util.Util"), "getBytesPerPixel", (s, a) -> {
            if (a[0] == Bitmap.Config.ALPHA_8) return 1;
            if (a[0] == Bitmap.Config.RGB_565 || a[0] == Bitmap.Config.ARGB_4444) return 2;
            return 4;
        }, Bitmap.Config.class);
    }

    static void layouts(ClassLoader loader) throws ReflectiveOperationException {
        String pkg = "androidx.constraintlayout.widget.";
        Class<?> helper = loader.loadClass(pkg + "ConstraintHelper");
        Class<?> layout = loader.loadClass(pkg + "ConstraintLayout");
        Class<?> virtual = loader.loadClass(pkg + "VirtualLayout");
        Method ids = helper.getMethod("getReferencedIds");
        Method child = layout.getMethod("getViewById", int.class);
        Call visibility = (target, args) -> {
            View view = (View) target;
            for (int id : (int[]) ids.invoke(view)) {
                View v = (View) child.invoke(args[0], id);
                if (v != null && v != view) v.setVisibility(view.getVisibility());
            }
            return null;
        };
        replace(helper, "applyLayoutFeatures", visibility, layout);
        replace(virtual, "setElevation", (s, a) -> null, float.class);
        Field visible = virtual.getDeclaredField("mApplyVisibilityOnAttach");
        Field elevated = virtual.getDeclaredField("mApplyElevationOnAttach");
        visible.setAccessible(true);
        elevated.setAccessible(true);
        // Preserve ConstraintHelper.onAttachedToWindow() and its ID resolution.
        DexposedBridge.hookMethod(virtual.getDeclaredMethod("onAttachedToWindow"), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                p.setObjectExtra("visible", visible.getBoolean(p.thisObject));
                visible.setBoolean(p.thisObject, false);
                elevated.setBoolean(p.thisObject, false);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) throws Throwable {
                if (!Boolean.TRUE.equals(p.getObjectExtra("visible"))) return;
                visible.setBoolean(p.thisObject, true);
                Object parent = ((View) p.thisObject).getParent();
                if (!p.hasThrowable() && layout.isInstance(parent)) visibility.call(p.thisObject, new Object[]{parent});
            }
        });
    }

    static void magnifier(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> epub = loader.loadClass("kr.co.millie.core.epubbase.EPubView");
        replace(epub, "initMagnifyingView", (s, a) -> null);
        replace(epub, "showMagnifyingView", (s, a) -> null, int.class, int.class);
        replace(epub, "hideMagnifiyingView", (s, a) -> null);
    }

    static void support(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> trace = loader.loadClass("androidx.tracing.Trace");
        Method fallback = trace.getDeclaredMethod("isEnabledFallback");
        fallback.setAccessible(true);
        replace(trace, "isEnabled", (s, a) -> fallback.invoke(null));
        replace(loader.loadClass("androidx.core.graphics.drawable.WrappedDrawableApi21"),
                "isCompatTintEnabled", (s, a) -> true);
        // Fragment transitions need API 21 even though Transition itself exists on 19.
        replace(loader.loadClass("androidx.fragment.app.FragmentTransitionCompat21"),
                "canHandle", (s, a) -> false, Object.class);
    }

    static void networkPolicy(ClassLoader loader) throws ReflectiveOperationException {
        // OkHttp queries this only when opening a cleartext connection. KitKat
        // cannot supply the requested platform policy. Leave TLS untouched.
        replace(loader.loadClass("okhttp3.internal.platform.AndroidPlatform"),
                "isCleartextTrafficPermitted", (s, a) -> false, String.class);
    }

    static void networkLabel(Context context, ClassLoader loader) throws ReflectiveOperationException {
        // This string is used only for a failure diagnostic. A connected
        // KitKat network has no equivalent of NET_CAPABILITY_VALIDATED.
        Context app = context.getApplicationContext();
        replace(loader.loadClass("kr.co.millie.core.crypto.decryptor.DecryptAgent"),
                "networkState", (s, a) -> {
                    try {
                        ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
                        if (cm == null) return "unknown";
                        NetworkInfo info = cm.getActiveNetworkInfo();
                        return info == null || !info.isConnected() ? "offline" : "unknown";
                    } catch (RuntimeException unavailable) {
                        return "unknown";
                    }
                });
    }

    static void codec(ClassLoader loader) throws ReflectiveOperationException {
        // No VideoCapabilities on 19. ExoPlayer's lowest legacy VP9 estimate
        // is profile 0, level 1, only used for a decoder with no profile list.
        replace(loader.loadClass("com.google.android.exoplayer2.mediacodec.MediaCodecInfo"),
                "estimateLegacyVp9ProfileLevels", (s, a) -> {
                    MediaCodecInfo.CodecProfileLevel level = new MediaCodecInfo.CodecProfileLevel();
                    level.profile = MediaCodecInfo.CodecProfileLevel.VP9Profile0;
                    level.level = MediaCodecInfo.CodecProfileLevel.VP9Level1;
                    return new MediaCodecInfo.CodecProfileLevel[]{level};
                }, MediaCodecInfo.CodecCapabilities.class);
    }
}
