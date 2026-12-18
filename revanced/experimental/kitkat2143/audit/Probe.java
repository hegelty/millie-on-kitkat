package me.hegelty.layouttest;
import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.*;
/**
 * Standalone API 19 instrumentation. Uses synthetic data in the application's
 * normal AppCompat context and never sends login or library requests.
 */
public final class Probe extends Instrumentation {
    int failures;
    static final String app = "kr.co.millie.eink", shelf = app + ".bookshelf.", tag = "ShelfTest";
    Activity screen;

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        start();
    }
    int id(String n) {
        return screen.getResources().getIdentifier(n, "id", app);
    }
    int layout(String n) {
        return screen.getResources().getIdentifier(n, "layout", app);
    }
    View find(String name) {
        return screen.findViewById(id(name));
    }
    Class<?> cls(String n) throws Exception {
        return screen.getClassLoader().loadClass(n);
    }

    void report(String s, Throwable t) {
        failures++;
        while (t.getCause() != null) t = t.getCause();
        Log.e(tag, s + " failed", t);
    }

    void check(String what, boolean b) {
        if (!b)
            throw new AssertionError(what);
    }

    interface Check {
        void run() throws Exception;
    }

    void exercise(String name, Check action) {
        try {
            action.run();
            Log.i(tag, name + " ok");
        } catch (Throwable t) {
            report(name, t);
        }
    }

    Object core(String method, Class<?>[] types, Object... args) throws Exception {
        int dot = method.lastIndexOf('.');
        return cls("androidx.core." + method.substring(0, dot))
                .getDeclaredMethod(method.substring(dot + 1), types).invoke(null, args);
    }

    Object invoke(String name, String method, Class<?>[] types, Object... arguments) throws Exception {
        Method m = cls(name).getDeclaredMethod(method, types);
        m.setAccessible(true);
        return m.invoke(null, arguments);
    }

    void exercisePaths() {
        String widget = "androidx.appcompat.widget.AppCompat";
        exercise("language tags", () -> {
            Object tag = invoke("androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl", "toLanguageTag",
                    new Class[]{Locale.class}, Locale.KOREA);
            check("locale tag", "ko-KR".equals(tag));
            check("locale parsed", Locale.KOREA.equals(invoke(widget + "TextHelper$Api21Impl",
                    "forLanguageTag", new Class[]{String.class}, tag)));
        });
        exercise("font weight", () -> {
            android.graphics.Typeface face = (android.graphics.Typeface) invoke(
                    widget + "TextHelper$Api28Impl", "create",
                    new Class[]{android.graphics.Typeface.class, int.class, boolean.class}, null, 700, true);
            check("bold italic", face.isBold() && face.isItalic());
        });
        exercise("text metrics", () -> {
            Class<?> compat = cls("androidx.core.widget.TextViewCompat");
            Method get = compat.getMethod("getTextMetricsParams", TextView.class);
            TextView text = new TextView(screen);
            Object a = get.invoke(null, text), b = get.invoke(null, text);
            check("equal metrics", a.equals(b) && a.hashCode() == b.hashCode() && !a.toString().isEmpty());
            text.setTextSize(36);
            check("different metrics", !a.equals(get.invoke(null, text)));
        });
        exercise("spinner theme", () -> {
            Constructor<?> ctor = cls(widget + "Spinner$DropDownAdapter").getDeclaredConstructor(
                    SpinnerAdapter.class, android.content.res.Resources.Theme.class);
            ctor.setAccessible(true);
            SpinnerAdapter adapter = (SpinnerAdapter) ctor.newInstance(
                    new ArrayAdapter<>(screen, android.R.layout.simple_spinner_item, new String[]{"item"}),
                    screen.getTheme());
            check("adapter", adapter.getCount() == 1);
        });
        exercise("configurations", () -> {
            android.content.res.TypedArray array = screen.obtainStyledAttributes(new int[]{android.R.attr.text});
            try {
                invoke("androidx.appcompat.resources.Compatibility$Api21Impl", "getChangingConfigurations",
                        new Class[]{array.getClass()}, array);
            } finally {
                array.recycle();
            }
        });
        exercise("ABI list", () -> {
            Class<?> t = cls("com.getkeepsafe.relinker.SystemLibraryLoader");
            Constructor<?> ctor = t.getDeclaredConstructor();
            ctor.setAccessible(true);
            Method supported = t.getDeclaredMethod("supportedAbis");
            supported.setAccessible(true);
            String[] abis = (String[]) supported.invoke(ctor.newInstance());
            check("first ABI", abis[0].equals(Build.CPU_ABI));
        });
        exercise("APK paths", () -> {
            Class<?> t = cls("com.getkeepsafe.relinker.ApkLibraryInstaller");
            Constructor<?> ctor = t.getDeclaredConstructor();
            ctor.setAccessible(true);
            Method dirs = t.getDeclaredMethod("sourceDirectories", Context.class);
            dirs.setAccessible(true);
            String[] paths = (String[]) dirs.invoke(ctor.newInstance(), screen);
            check("APK path", paths.length == 1 && paths[0].equals(screen.getApplicationInfo().sourceDir));
        });
        exercise("rewind", () -> {
            Class<?> t = cls("com.bumptech.glide.load.data.ParcelFileDescriptorRewinder");
            try (ParcelFileDescriptor p = ParcelFileDescriptor.open(
                    new java.io.File(screen.getApplicationInfo().sourceDir), ParcelFileDescriptor.MODE_READ_ONLY);
                 java.io.InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(p)) {
                Object reader = t.getConstructor(ParcelFileDescriptor.class).newInstance(p);
                check("initial", in.read() == 'P');
                check("descriptor", t.getMethod("rewindAndGet").invoke(reader) == p);
                check("rewound", in.read() == 'P');
                Class<?> erased = cls("com.bumptech.glide.load.data.DataRewinder");
                check("erased bridge", erased.getMethod("rewindAndGet").invoke(reader) == p && in.read() == 'P');
                erased.getMethod("cleanup").invoke(reader);
                check("caller owns fd", in.read() == 'K');
            }
        });
        exercise("bitmap config", () -> {
            String util = "com.bumptech.glide.util.Util";
            for (android.graphics.Bitmap.Config cfg : android.graphics.Bitmap.Config.values()) {
                int count = cfg == android.graphics.Bitmap.Config.ALPHA_8 ? 1 :
                        cfg == android.graphics.Bitmap.Config.ARGB_8888 ? 4 : 2;
                check("pixel length", invoke(util, "getBitmapByteSize",
                        new Class[]{int.class, int.class, cfg.getClass()}, 11, 20, cfg).equals(count * 220));
            }
        });
        exercise("video buffers", () -> {
            Object decoder = invoke("com.bumptech.glide.load.resource.bitmap.VideoDecoder", "byteBuffer",
                    new Class[]{cls("com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool")}, (Object) null);
            Method handles = decoder.getClass().getMethod("handles", Object.class, cls("com.bumptech.glide.load.Options"));
            check("no API 23 video source", Boolean.FALSE.equals(
                    handles.invoke(decoder, java.nio.ByteBuffer.allocate(8), null)));
        });
        exercise("layout visibility", () -> {
            ViewGroup layout = (ViewGroup) cls("androidx.constraintlayout.widget.ConstraintLayout")
                    .getConstructor(Context.class).newInstance(screen);
            View child = new View(screen);
            child.setId(41);
            layout.addView(child);
            View flow = (View) cls("androidx.constraintlayout.helper.widget.Flow")
                    .getConstructor(Context.class).newInstance(screen);
            layout.addView(flow);
            flow.getClass().getMethod("setReferencedIds", int[].class).invoke(flow, new int[]{41});
            flow.setVisibility(View.INVISIBLE);
            check("flow hidden", child.getVisibility() == View.INVISIBLE);
            flow.setVisibility(View.VISIBLE);
            check("flow visible", child.getVisibility() == View.VISIBLE);
        });
        exercise("trace", () -> check("trace fallback",
                invoke("androidx.tracing.Trace", "isEnabled", new Class[]{}) instanceof Boolean));
        exercise("VP9 baseline", () -> {
            android.media.MediaCodecInfo.CodecProfileLevel[] levels = (android.media.MediaCodecInfo.CodecProfileLevel[])
                    invoke("com.google.android.exoplayer2.mediacodec.MediaCodecInfo", "estimateLegacyVp9ProfileLevels",
                            new Class[]{android.media.MediaCodecInfo.CodecCapabilities.class}, (Object) null);
            check("legacy VP9", levels.length == 1 && levels[0].profile == 1 && levels[0].level == 1);
        });
        exercise("Dalvik adapters", () -> {
            Class<?> retrofit = cls("retrofit2.Platform");
            for (String key : new String[]{"reflection", "builtInFactories"}) {
                Field adapter = retrofit.getDeclaredField(key);
                adapter.setAccessible(true);
                check(key, adapter.get(null).getClass() == adapter.getType());
            }
            Field use = cls("kotlinx.serialization.internal.CachingKt").getDeclaredField("useClassValue");
            use.setAccessible(true);
            check("ClassValue disabled", !use.getBoolean(null));
            check("Android coroutine cache", Boolean.TRUE.equals(invoke(
                    "kotlinx.coroutines.internal.FastServiceLoaderKt", "getANDROID_DETECTED", new Class[]{})));
        });
        exercise("Android platform", () -> {
            Object platform = invoke("okhttp3.internal.platform.Platform", "get", new Class[]{});
            check("Android 19 adapter", platform.getClass().getName().equals("okhttp3.internal.platform.AndroidPlatform"));
            // Query only the local policy. No connection is made.
            check("cleartext unavailable", Boolean.FALSE.equals(platform.getClass()
                    .getMethod("isCleartextTrafficPermitted", String.class).invoke(platform, "test.invalid")));
        });
        exercise("fragment platform", () -> {
            Class<?> t = cls("androidx.fragment.app.FragmentTransitionCompat21");
            Constructor<?> ctor = t.getDeclaredConstructor();
            ctor.setAccessible(true);
            Method canHandle = t.getDeclaredMethod("canHandle", Object.class);
            canHandle.setAccessible(true);
            check("no platform transitions", Boolean.FALSE.equals(canHandle.invoke(
                    ctor.newInstance(), new android.transition.Fade())));
        });
        exercise("accessibility properties", () -> {
            View v = new View(screen);
            for (String prop : new String[]{"AccessibilityHeading", "ScreenReaderFocusable"}) {
                core("view.ViewCompat.set" + prop, new Class[]{View.class, boolean.class}, v, true);
                core("view.ViewCompat.is" + prop, new Class[]{View.class}, v);
            }
            for (String prop : new String[]{"AccessibilityPaneTitle", "StateDescription"}) {
                core("view.ViewCompat.set" + prop, new Class[]{View.class, CharSequence.class}, v, "demo");
                core("view.ViewCompat.get" + prop, new Class[]{View.class}, v);
            }
        });
        exercise("themed drawables", () -> {
            check("drawable", invoke("com.bumptech.glide.load.resource.drawable.DrawableDecoderCompat",
                    "loadDrawableV7", new Class[]{Context.class, int.class, android.content.res.Resources.Theme.class},
                    screen, android.R.drawable.ic_menu_add, screen.getTheme()) != null);
        });
    }

    void exerciseKitKat() {
        exercisePaths();
        View view = new View(screen);
        exercise("savedState", () -> {
            Class<?> handle = cls("androidx.lifecycle.SavedStateHandle");
            Object state = handle.getConstructor().newInstance();
            Object provider = handle.getMethod("savedStateProvider").invoke(state);
            Object saved = cls("androidx.savedstate.SavedStateRegistry$SavedStateProvider")
                    .getMethod("saveState").invoke(provider);
            check("saved state", saved instanceof Bundle);
        });
        exercise("transitions", () -> {
            for (String name : new String[]{"getReferrer", "postponeEnterTransition", "startPostponedEnterTransition"})
                core("app.ActivityCompat." + name, new Class[]{Activity.class}, screen);
        });
        exercise("appOps", () -> check("no permission mapping",
                core("app.AppOpsManagerCompat.permissionToOp", new Class[]{String.class},
                        "android.permission.CAMERA") == null));
        exercise("storage", () -> check("external storage", Environment.getExternalStorageState().equals(
                core("os.EnvironmentCompat.getStorageState", new Class[]{java.io.File.class},
                        Environment.getExternalStorageDirectory()))));
        exercise("languageTags", () -> {
            Object list = core("os.LocaleListCompat.forLanguageTags", new Class[]{String.class}, "ko-KR,en-US");
            check("language list", Locale.KOREA.equals(list.getClass().getMethod("get", int.class).invoke(list, 0)));
        });
        exercise("nestedChild", () -> {
            core("view.ViewCompat.setNestedScrollingEnabled", new Class[]{View.class, boolean.class}, view, true);
            check("ordinary view", Boolean.FALSE.equals(core("view.ViewCompat.startNestedScroll",
                    new Class[]{View.class, int.class}, view, 2)));
            core("view.ViewCompat.stopNestedScroll", new Class[]{View.class}, view);
        });
        exercise("nestedParent", () -> check("ordinary parent", Boolean.FALSE.equals(
                core("view.ViewParentCompat.onStartNestedScroll",
                        new Class[]{ViewParent.class, View.class, View.class, int.class},
                        new FrameLayout(screen), view, view, 2))));
        exercise("insets", () -> {
            Class<?> type = cls("androidx.core.view.WindowInsetsCompat");
            Object value = type.getConstructor(type).newInstance((Object) null);
            for (String name : new String[]{"onApplyWindowInsets", "dispatchApplyWindowInsets"})
                check(name, core("view.ViewCompat." + name, new Class[]{View.class, type}, view, value) == value);
            android.graphics.Rect rect = new android.graphics.Rect(1, 1, 2, 2);
            Object result = core("view.ViewCompat.computeSystemWindowInsets",
                    new Class[]{View.class, type, android.graphics.Rect.class}, view, value, rect);
            // Core 1.13 on API < 21 returns the same value without writing to outLocalInsets.
            check("unchanged insets", result == value && rect.equals(new android.graphics.Rect(1, 1, 2, 2)));
            Class<?> builder = cls(type.getName() + "$Builder");
            Object copy = builder.getConstructor(type).newInstance(value);
            check("copy insets", builder.getMethod("build").invoke(copy) != null);
        });
        exercise("display", () -> {
            Object modes = core("view.DisplayCompat.getSupportedModes", new Class[]{Context.class, Display.class},
                    screen, screen.getWindowManager().getDefaultDisplay());
            check("display mode", Array.getLength(modes) == 1);
        });
        exercise("notifications", () -> {
            Class<?> type = cls("androidx.core.app.NotificationCompat$Builder");
            Object builder = type.getConstructor(Context.class, String.class).newInstance(screen, "probe");
            type.getMethod("setGroup", String.class).invoke(builder, "books");
            type.getMethod("setSortKey", String.class).invoke(builder, "first");
            Notification value = (Notification) type.getMethod("build").invoke(builder);
            check("notification group", "books".equals(core("app.NotificationCompat.getGroup",
                    new Class[]{Notification.class}, value)));
            check("notification order", "first".equals(core("app.NotificationCompat.getSortKey",
                    new Class[]{Notification.class}, value)));
        });
        exercise("localeMatch", () -> check("Korean scripts", Boolean.TRUE.equals(
                core("os.LocaleListCompat.matchesLanguageAndScript", new Class[]{Locale.class, Locale.class},
                        Locale.KOREAN, Locale.KOREA))));
        exercise("gridMetadata", () -> {
            Class<?> grid = cls("androidx.core.view.accessibility.AccessibilityNodeInfoCompat$CollectionInfoCompat");
            Object info = grid.getDeclaredMethod("obtain", int.class, int.class, boolean.class, int.class)
                    .invoke(null, 2, 3, false, 1);
            check("KitKat selection mode", Integer.valueOf(0).equals(grid.getMethod("getSelectionMode").invoke(info)));
        });
        exercise("cellMetadata", () -> {
            Class<?> cell = cls("androidx.core.view.accessibility.AccessibilityNodeInfoCompat$CollectionItemInfoCompat");
            Object info = cell.getDeclaredMethod("obtain", int.class, int.class, int.class, int.class,
                    boolean.class, boolean.class).invoke(null, 1, 1, 2, 1, false, true);
            check("KitKat item selection", Boolean.FALSE.equals(cell.getMethod("isSelected").invoke(info)));
        });
        exercise("customAccessibility", () -> {
            Class<?> command = cls("androidx.core.view.accessibility.AccessibilityViewCommand");
            int action = (Integer) core("view.ViewCompat.addAccessibilityAction",
                    new Class[]{View.class, CharSequence.class, command}, view, "test", null);
            check("no custom action", action == View.NO_ID);
        });
        exercise("progressLayers", () -> {
            Class<?> helper = cls("androidx.appcompat.widget.AppCompatProgressBarHelper");
            Constructor<?> create = helper.getDeclaredConstructor(ProgressBar.class);
            create.setAccessible(true);
            Method tile = helper.getDeclaredMethod("tileify", android.graphics.drawable.Drawable.class, boolean.class);
            tile.setAccessible(true);
            android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{new android.graphics.drawable.ColorDrawable(0xff000000)});
            layers.setId(0, android.R.id.progress);
            Object result = tile.invoke(create.newInstance(new ProgressBar(screen)), layers, false);
            check("progress layer", ((android.graphics.drawable.LayerDrawable) result).getId(0) == android.R.id.progress);
        });
        exercise("measurement", () -> {
            Class<?> helper = cls("androidx.appcompat.widget.AppCompatTextViewAutoSizeHelper");
            Constructor<?> create = helper.getDeclaredConstructor(TextView.class);
            create.setAccessible(true);
            Object sizing = create.newInstance(new TextView(screen));
            Method init = helper.getDeclaredMethod("initTempTextPaint", int.class);
            init.setAccessible(true);
            init.invoke(sizing, 20);
            Method measure = helper.getDeclaredMethod("createLayout", CharSequence.class,
                    android.text.Layout.Alignment.class, int.class, int.class);
            measure.setAccessible(true);
            android.text.StaticLayout result = (android.text.StaticLayout) measure.invoke(sizing,
                    "책장", android.text.Layout.Alignment.ALIGN_NORMAL, 200, 2);
            check("auto-size width", result.getWidth() == 200 && result.getLineCount() == 1);
        });
        exercise("platformDefaults", () -> {
            Method dirs = cls("androidx.core.content.FileProvider$Api21Impl")
                    .getDeclaredMethod("getExternalMediaDirs", Context.class);
            dirs.setAccessible(true);
            check("no external media roots", Array.getLength(dirs.invoke(null, screen)) == 0);
            Method power = cls("androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl")
                    .getDeclaredMethod("isPowerSaveMode", PowerManager.class);
            power.setAccessible(true);
            check("no power saver", Boolean.FALSE.equals(power.invoke(null, screen.getSystemService(Context.POWER_SERVICE))));
        });
        exercise("services", () -> {
            Object manager = core("content.ContextCompat.getSystemService",
                    new Class[]{Context.class, Class.class}, screen, android.view.WindowManager.class);
            check("window service", manager instanceof WindowManager);
        });
        exercise("options", () -> {
            Object options = core("app.ActivityOptionsCompat.makeBasic", new Class[]{});
            check("no activity transition", options.getClass().getMethod("toBundle").invoke(options) == null);
        });
        exercise("notificationSound", () -> {
            Class<?> type = cls("androidx.core.app.NotificationCompat$Builder");
            Object builder = type.getConstructor(Context.class, String.class).newInstance(screen, "probe");
            android.net.Uri uri = android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;
            type.getMethod("setSound", android.net.Uri.class).invoke(builder, uri);
            type.getMethod("setSound", android.net.Uri.class, int.class).invoke(builder, uri, 5);
            Notification result = (Notification) type.getMethod("build").invoke(builder);
            check("notification sound", uri.equals(result.sound) && result.audioStreamType == 5);
        });
        exercise("notificationManager", () -> {
            Class<?> manager = cls("androidx.core.app.NotificationManagerCompat");
            Object service = manager.getMethod("from", Context.class).invoke(null, screen);
            check("no active notifications",
                    ((List<?>) manager.getMethod("getActiveNotifications").invoke(service)).isEmpty());
            check("filter unknown", Integer.valueOf(0).equals(
                    manager.getMethod("getCurrentInterruptionFilter").invoke(service)));
        });
        exercise("accessibilityWindow", () -> check("no window metadata",
                core("view.accessibility.AccessibilityWindowInfoCompat.obtain", new Class[]{}) == null));
        exercise("attributes", () -> {
            Class<?> type = cls("androidx.appcompat.widget.TintTypedArray");
            Object values = type.getMethod("obtainStyledAttributes", Context.class, android.util.AttributeSet.class, int[].class)
                    .invoke(null, screen, null, new int[]{android.R.attr.textColorPrimary});
            try {
                type.getMethod("getType", int.class).invoke(values, 0);
                type.getMethod("getChangingConfigurations").invoke(values);
            } finally {
                type.getMethod("recycle").invoke(values);
            }
        });
        exercise("sqlite", () -> {
            Class<?> helper = cls("androidx.sqlite.db.SupportSQLiteCompat$Api21Impl");
            java.io.File path = (java.io.File) helper.getDeclaredMethod("getNoBackupFilesDir", Context.class)
                    .invoke(helper.getField("INSTANCE").get(null), screen);
            check("no_backup directory", path.isDirectory() && path.getName().equals("no_backup"));
        });
        exercise("animation", () -> {
            Object animator = core("view.ViewCompat.animate", new Class[]{View.class}, view);
            for (String method : new String[]{"translationZ", "translationZBy", "z", "zBy"})
                check(method, animator.getClass().getMethod(method, float.class).invoke(animator, 1f) == animator);
        });
        exercise("scrollView", () -> {
            View scroll = (View) cls("androidx.core.widget.NestedScrollView")
                    .getConstructor(Context.class).newInstance(screen);
            scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
            scroll.layout(0, 0, 128, 128);
            scroll.draw(new android.graphics.Canvas());
        });
    }

    void exerciseWidgets() {
        exerciseKitKat();
        try {
            EdgeEffect effect = new EdgeEffect(screen);
            cls("androidx.core.widget.EdgeEffectCompat")
                    .getMethod("onPull", EdgeEffect.class, float.class, float.class)
                    .invoke(null, effect, .1f, .5f);
            effect.finish();
            cls("androidx.core.os.MessageCompat")
                    .getMethod("isAsynchronous", Message.class)
                    .invoke(null, Message.obtain());
            Log.i(tag, "scroll ok");
        } catch (Throwable t) {
            report("scroll", t);
        }
        try {
            PopupWindow pop = new PopupWindow(screen);
            Class<?> popClass = cls("androidx.core.widget.PopupWindowCompat");
            popClass.getMethod("setOverlapAnchor", PopupWindow.class, boolean.class).invoke(null, pop, true);
            popClass.getMethod("setWindowLayoutType", PopupWindow.class, int.class).invoke(null, pop, 1002);
            Log.i(tag, "popup ok");
        } catch (Throwable t) {
            report("popup", t);
        }
        try {
            cls("androidx.core.widget.CheckedTextViewCompat")
                    .getMethod("setCheckMarkTintList", CheckedTextView.class,
                            android.content.res.ColorStateList.class)
                    .invoke(null, new CheckedTextView(screen), null);
            Log.i(tag, "checkMark ok");
        } catch (Throwable t) {
            report("checkMark", t);
        }
        try {
            cls("androidx.core.view.ViewGroupCompat")
                    .getMethod("isTransitionGroup", ViewGroup.class)
                    .invoke(null, new FrameLayout(screen));
            Log.i(tag, "transition ok");
        } catch (Throwable t) {
            report("transition", t);
        }
        try {
            cls("androidx.core.graphics.PaintCompat")
                    .getMethod("hasGlyph", android.graphics.Paint.class, String.class)
                    .invoke(null, new android.graphics.Paint(), "한");
            Log.i(tag, "glyph ok");
        } catch (Throwable t) {
            report("glyph", t);
        }
        try {
            cls("androidx.core.view.animation.PathInterpolatorCompat")
                    .getMethod("create", float.class, float.class)
                    .invoke(null, .2f, .7f);
            Log.i(tag, "interpolator ok");
        } catch (Throwable t) {
            report("interpolator", t);
        }
        try {
            int color = screen.getResources().getIdentifier("black", "color", app);
            cls("androidx.core.content.ContextCompat")
                    .getMethod("getColor", Context.class, int.class)
                    .invoke(null, screen, color);
            Log.i(tag, "color ok");
        } catch (Throwable t) {
            report("color", t);
        }
        try {
            Class<?> c = cls("androidx.core.view.accessibility.AccessibilityNodeInfoCompat");
            Object obj = c.getMethod("obtain").invoke(null);
            c.getMethod("getActionList").invoke(obj);
            c.getMethod("setError", CharSequence.class).invoke(obj, "test");
            c.getMethod("addAction", int.class).invoke(obj, 16);
            check("native accessibility actions",
                    (((Integer) c.getMethod("getActions").invoke(obj)) & 16) != 0);
            Log.i(tag, "accessibility ok");
        } catch (Throwable t) {
            report("accessibility", t);
        }
    }

    void applyShelf() throws Exception {
        Method m = cls("me.hegelty.kitkatwrapper.ReaderLayout").getDeclaredMethod("shelf", Activity.class);
        m.setAccessible(true);
        m.invoke(null, screen);
    }

    void runExtras() {
        exerciseWidgets();
        try {
            Class<?> ct = cls(app + ".core.model.viewer.CertificateTimeFailureKt");
            Method check = ct.getDeclaredMethod("isCertificateTimeFailure", Throwable.class);
            check.setAccessible(true);
            check("issuer classification",
                    Boolean.FALSE.equals(check.invoke(
                            null, new java.security.cert.CertPathValidatorException("unknown issuer"))));
            check("expired classification",
                    Boolean.TRUE.equals(
                            check.invoke(null, new java.security.cert.CertificateExpiredException())));
        } catch (Throwable t) {
            report("cert", t);
        }
        try {
            Class<?> helper = cls("androidx.core.widget.CompoundButtonCompat");
            RadioButton rb = new RadioButton(screen);
            android.graphics.drawable.Drawable dr = new android.graphics.drawable.ColorDrawable(0xff334455);
            rb.setButtonDrawable(dr);
            check("radio",
                    dr == helper.getMethod("getButtonDrawable", CompoundButton.class).invoke(null, rb));
            cls("androidx.core.view.ViewCompat")
                    .getMethod("setBackgroundTintList", View.class, android.content.res.ColorStateList.class)
                    .invoke(null, rb, null);
            Log.i(tag, "widget ok");
        } catch (Throwable t) {
            report("widget", t);
        }
        try {
            Class<?> tab = cls(shelf + "BookshelfTabOrder"), page = cls(shelf + "BookshelfPaging");
            binding = cls("androidx.databinding.DataBindingUtil")
                              .getMethod("setContentView", Activity.class, int.class)
                              .invoke(null, screen, layout("activity_bookshelf"));
            applyShelf();
            for (Object st : tab.getEnumConstants()) {
                Object pp = page.newInstance();
                page.getMethod("setTab", tab).invoke(pp, st);
                binding.getClass().getMethod("setPaging", page).invoke(binding, pp);
                for (boolean edit : new boolean[] {false, true, false}) {
                    binding.getClass().getMethod("setIsEditMode", boolean.class).invoke(binding, edit);
                    binding.getClass().getMethod("executePendingBindings").invoke(binding);
                }
                Log.i(tag, "tab " + st + " ok");
            }
        } catch (Throwable t) {
            report("tabs", t);
        }
    }

    void screenTests() {
        for (String n : ("activity_book_shelf_detail activity_book_shelf_list activity_book_shelf_series "
                     + "activity_bookshelf activity_epub_view activity_footnote_popup activity_login "
                     + "activity_main activity_millie_viewer_font_file_explorer "
                       + "activity_my_library_book_list "
                     + "activity_opensource activity_pdfview activity_search activity_settings "
                     + "activity_story_download activity_viewer_guide btn_chapter cell_font_file "
                     + "cell_story_download circular_progress_bar_layout custom_dialog dialog_add_book_shelf "
                     + "dialog_align dialog_bookshlef_detail_menu dialog_bookshlef_edit dialog_bottom_add_on "
                     + "dialog_common_v2 dialog_env dialog_font dialog_page_dircetion dialog_search_download "
                     + "fragment_opensource listheader_opensource listitem_opensource listloader_opensource "
                     + "view_bookshelf_cell view_epub_bookmark_list view_epub_bookmark_list_cell "
                     + "view_epub_font_list_button view_epub_font_list_cell view_epub_font_list_title "
                     + "view_epub_function_settings view_epub_highlight_list view_epub_highlight_list_cell "
                     + "view_epub_memo_modify view_epub_search_list view_epub_search_list_cell "
                     + "view_epub_toc_list view_epub_toc_list_cell view_epub_viewer_settings view_interval "
                     + "view_my_book_shelf_cell view_pdf_bookmark_list_cell view_pdf_toc_list_cell "
                     + "view_search_cell viewer_front_book_seekbar")
                                .split(" ")) {
            runOnMainSync(() -> {
                try {
                    View v = screen.getLayoutInflater().inflate(layout(n), new FrameLayout(screen), false);
                    v.measure(View.MeasureSpec.makeMeasureSpec(1072, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
                    v.layout(0, 0, 1072, 1280);
                    if (n.equals("view_my_book_shelf_cell")) {
                        RadioButton rb = (RadioButton) v.findViewById(id("rv_select"));
                        rb.setChecked(true);
                        check("select", rb.isChecked());
                        rb.setChecked(false);
                        check("reset", !rb.isChecked());
                    }
                    if (n.equals("listitem_opensource") || n.equals("listheader_opensource")) {
                        cls("com.mikepenz.aboutlibraries.ui.item."
                                + (n.equals("listitem_opensource") ? "Library" : "Header")
                                + "Item$ViewHolder")
                                .getConstructor(View.class)
                                .newInstance(v);
                    }
                    Log.i(tag, "inflated " + n);
                } catch (Throwable e) {
                    report(n, e);
                }
            });
        }
    }
    Object fun() throws Exception {
        return Proxy.newProxyInstance(screen.getClassLoader(),
                new Class[] {cls("kotlin.jvm.functions.Function1")}, (p, m, a) -> null);
    }

    void switchTab(boolean grid) throws Exception {
        Class<?> tab = cls(shelf + "BookshelfTabOrder"), page = cls(shelf + "BookshelfPaging");
        Object pp = page.newInstance();
        page.getMethod("setTab", tab)
                .invoke(pp, tab.getField(grid ? "MY_LIBRARY" : "MY_BOOKSHELF").get(null));
        page.getMethod("setTotalCount", long.class).invoke(pp, 145L);
        page.getMethod("setPage", long.class).invoke(pp, 1L);
        page.getMethod("setShelfTotalCount", long.class).invoke(pp, 6L);
        page.getMethod("setShelfPageSize", long.class).invoke(pp, 6L);
        page.getMethod("setSortOrderText", String.class).invoke(pp, "담은순");
        binding.getClass().getMethod("setPaging", page).invoke(binding, pp);
        binding.getClass().getMethod("executePendingBindings").invoke(binding);
        for (String n : new String[] {"search_web_view", "layout_empty", "bookshelf_loading"})
            find(n).setVisibility(View.GONE);
    }
    Object binding;
    Object adapter(boolean grid) throws Exception {
        Class<?> fn = cls("kotlin.jvm.functions.Function1"),
                 type = cls(shelf + "view." + (grid ? "BookshelfGridAdapter" : "MyBookShelfAdapter"));
        Object a = grid ? type.getConstructor(Context.class, boolean.class, fn, fn)
                                  .newInstance(screen, false, fun(), fun())
                        : type.getConstructor(fn, fn).newInstance(fun(), fun());
        ArrayList<Object> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Object it = cls(grid ? app + ".core.database.entity.BookItem" : shelf + "model.BookShelfItem")
                                .newInstance();
            if (!grid) {
                it.getClass()
                        .getMethod("setBookshelfName", String.class)
                        .invoke(it, "테스트 책장 " + (i + 1));
                it.getClass().getMethod("setBookshelfBookCount", int.class).invoke(it, 10 + i);
            }
            if (grid) {
                Field f = it.getClass().getDeclaredField("isServiced");
                f.setAccessible(true);
                f.set(it, i != 5);
                f = it.getClass().getDeclaredField("contentName");
                f.setAccessible(true);
                f.set(it, "테스트 도서 " + (i + 1));
            }
            items.add(it);
        }
        if (grid) {
            Class<?> tab = cls(shelf + "BookshelfTabOrder");
            type.getMethod("setItem", List.class, tab).invoke(a, items, tab.getField("MY_LIBRARY").get(null));
        } else
            type.getMethod("setItem", List.class, boolean.class, boolean.class)
                    .invoke(a, items, false, false);
        return a;
    }

    void tryAdapter(boolean grid, boolean attach) {
        String test = grid ? "grid" : "list";
        try {
            ViewGroup parent = (ViewGroup) find(grid ? "bookshelf_list" : "rv_book_shelf");
            Object a = adapter(grid);
            Class<?> rv = cls("androidx.recyclerview.widget.RecyclerView");
            if (attach) {
                switchTab(grid);
                find(grid ? "rv_book_shelf" : "bookshelf_list").setVisibility(View.GONE);
                parent.setVisibility(View.VISIBLE);
                if (grid)
                    rv.getMethod("addItemDecoration", cls(rv.getName() + "$ItemDecoration"))
                            .invoke(parent,
                                    cls(shelf + "view.GridSpacingDecoration")
                                            .getConstructor(int.class, int.class)
                                            .newInstance(3, 20));
                rv.getMethod("setAdapter", cls(rv.getName() + "$Adapter")).invoke(parent, a);
            } else {
                Object vh = a.getClass()
                                    .getMethod("onCreateViewHolder", ViewGroup.class, int.class)
                                    .invoke(a, parent, 0);
                a.getClass()
                        .getMethod("onBindViewHolder", cls(rv.getName() + "$ViewHolder"), int.class)
                        .invoke(a, vh, 0);
            }
            Log.i(tag, test + " " + attach + " ok");
        } catch (Throwable t) {
            report(test, t);
        }
    }

    void capture(String name) {
        try {
            View root = screen.getWindow().getDecorView();
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(
                    root.getWidth(), root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            runOnMainSync(() -> root.draw(new android.graphics.Canvas(b)));
            try (java.io.OutputStream os = getTargetContext().openFileOutput(name + ".png", 0)) {
                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            }
            b.recycle();
        } catch (Throwable t) {
            report("screenshot", t);
        }
    }

    void sample() {
        ViewGroup grid = (ViewGroup) find("bookshelf_list");
        for (int i = 0; i < grid.getChildCount(); i++) {
            View cell = grid.getChildAt(i);
            android.graphics.Bitmap b =
                    android.graphics.Bitmap.createBitmap(122, 180, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            c.drawColor(0xffdddddd);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setTypeface(android.graphics.Typeface.createFromAsset(
                    screen.getAssets(), "fonts/notokr-regular.ttf"));
            paint.setColor(0xff666666);
            paint.setTextSize(16);
            c.drawText("표지 " + (i + 1), 34, 43, paint);
            c.drawRect(15, 135, 108, 137, paint);
            ((ImageView) cell.findViewById(id("iv_thumbnail"))).setImageBitmap(b);
            // Synthetic covers only. Include a disabled card and a downloaded one.
            for (String n : new String[] {"v_badge_not_service", "container_not_service"})
                cell.findViewById(id(n)).setVisibility(i == 5 ? View.VISIBLE : View.GONE);
            cell.findViewById(id("download_start"))
                    .setVisibility(i == 0 || i == 5 ? View.GONE : View.VISIBLE);
            ((TextView) cell.findViewById(id("tv_book_title"))).setText("테스트 도서 " + (i + 1));
            ((TextView) cell.findViewById(id("bookshelf_cell_reading"))).setText(i == 0 ? "27%" : "0%");
        }
    }

    void inspect() {
        ViewGroup grid = (ViewGroup) find("bookshelf_list");
        Log.i(tag, "grid " + grid + " size=" + grid.getChildCount());
        check("six covers", grid.getChildCount() == 6);
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            check("row fits", child.getBottom() <= grid.getHeight());
            View cover = child.findViewById(id("bookshelf_cell_cover")),
                 img = child.findViewById(id("iv_thumbnail")),
                 button = child.findViewById(id("download_start"));
            View title = child.findViewById(id("tv_book_title")),
                 pct = child.findViewById(id("bookshelf_cell_reading")),
                 bar = child.findViewById(id("progress_book_reading"));
            check("bounds " + i + " " + cover + " " + img + " " + bar + " " + title + " " + pct,
                    cover.getHeight() == img.getHeight() && cover.getWidth() == img.getWidth()
                            && bar.getBottom() <= title.getTop() && title.getBottom() <= pct.getTop());
            if (button.getVisibility() == View.VISIBLE)
                check("download centered",
                        Math.abs(button.getTop() + button.getBottom() - cover.getBottom() - cover.getTop())
                                        <= 1
                                && Math.abs(button.getLeft() + button.getRight() - cover.getLeft()
                                           - cover.getRight())
                                        <= 1);
        }
        ViewGroup cell = (ViewGroup) grid.getChildAt(0);
        Log.i(tag, "cell " + cell + " inner=" + cell.getChildAt(0));
        for (String name :
                "bookshelf_cell_cover iv_thumbnail tv_book_title bookshelf_cell_reading download_start"
                        .split(" "))
            Log.i(tag, name + " " + cell.findViewById(id(name)));
    }

    @Override
    public void onStart() {
        try {
            ActivityMonitor m = addMonitor(app + ".user.LoginActivity", null, false);
            getTargetContext().startActivity(
                    new Intent()
                            .setClassName(app, app + ".SplashActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            screen = waitForMonitorWithTimeout(m, 120000);
            if (screen == null)
                throw new Exception("No activity");
            SystemClock.sleep(1900);
            runOnMainSync(() -> {
                try {
                    runExtras();
                    switchTab(true);
                    applyShelf();
                    find("layout_empty").setVisibility(View.GONE);
                    tryAdapter(false, false);
                    tryAdapter(true, false);

                } catch (Throwable e) {
                    report("shelf", e);
                }
            });
            screenTests();
            runOnMainSync(() -> tryAdapter(false, true));
            SystemClock.sleep(3000);
            runOnMainSync(() -> {
                try {
                    ViewGroup rows = (ViewGroup) find("rv_book_shelf");
                    int count = rows.getChildCount();
                    Log.i(tag, "list count " + count);
                    check("attached shelf", count == 6);
                    ViewGroup tabs = (ViewGroup) find("linearLayout");
                    for (int i = 0; i < tabs.getChildCount(); i++) {
                        ViewGroup tab = (ViewGroup) tabs.getChildAt(i);
                        check("passive tab label", !tab.getChildAt(0).isClickable());
                    }
                    for (String name : new String[]{"tv_title", "tv_count"}) {
                        View label = rows.getChildAt(0).findViewById(id(name));
                        check("passive shelf " + name, label != null && !label.isClickable());
                    }
                    rows.getChildAt(0).findViewById(id("rv_select")).performClick();
                } catch (Throwable e) {
                    report("shelf selection", e);
                }
            });
            capture("layout_list");
            runOnMainSync(() -> tryAdapter(true, true));
            SystemClock.sleep(2500);
            runOnMainSync(() -> {
                try {
                    sample();
                } catch (Throwable e) {
                    report("cover fixture", e);
                }
            });
            SystemClock.sleep(1900);
            capture("layout_grid");
            runOnMainSync(() -> {
                try {
                    inspect();
                } catch (Throwable t) {
                    report("measure", t);
                }
            });
            SystemClock.sleep(1000);
            Log.i(tag, "done");
        } catch (Throwable e) {
            report("test", e);
        }
        Bundle result = new Bundle();
        result.putInt("failures", failures);
        finish(failures == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
