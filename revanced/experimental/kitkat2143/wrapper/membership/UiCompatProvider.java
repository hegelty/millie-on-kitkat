package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.app.Activity;
import android.app.Application;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowManager;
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

public class UiCompatProvider extends UpperLocaleProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader loader) {
        boolean installed = super.registerHooks(context, loader);
        installed |= LegacyAppCompatProvider.installInsets(this, loader);
        installed |= installIfPresent("SavedStateHandle", () -> loadAdapters(context, loader,
                "androidx.lifecycle.SavedStateHandle", "androidx.lifecycle.SavedStateHandle$Companion",
                "androidx.lifecycle.SavedStateHandle$SavingStateLiveData",
                "androidx.lifecycle.SavedStateHandle$$ExternalSyntheticLambda0"));
        installed |= installIfPresent("NotificationCompat", () -> installNotification(context, loader));
        installed |= installIfPresent("search WebView cookies", () -> installSearchWebView(loader));
        installed |= installIfPresent("version hooks", () -> installVersionHooks(loader));
        return installed;
    }

    @Override public boolean onCreate() {
        // Do not depend on a particular LoginActivity.onCreate implementation or
        // class loader. Restore touch input after view state has been restored.
        if (android.os.Build.VERSION.SDK_INT == 19) {
            Context app = getContext().getApplicationContext();
            if (app instanceof Application) {
                ((Application) app).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                    @Override public void onActivityResumed(Activity screen) {
                        ReaderLayout.apply(screen);
                        if (!"kr.co.millie.eink.user.LoginActivity".equals(screen.getClass().getName())) return;
                        screen.getWindow().getDecorView().post(() -> {
                            if (!screen.isFinishing() && !screen.isDestroyed()) prepareLogin(screen);
                        });
                    }
                    @Override public void onActivityCreated(Activity screen, Bundle state) {}
                    @Override public void onActivityStarted(Activity screen) {}
                    @Override public void onActivityPaused(Activity screen) {}
                    @Override public void onActivityStopped(Activity screen) {}
                    @Override public void onActivitySaveInstanceState(Activity screen, Bundle state) {}
                    @Override public void onActivityDestroyed(Activity screen) {}
                });
            }
        }
        return super.onCreate();
    }

    private static void enableLoginInput(EditText field) {
        field.setFocusableInTouchMode(true);
        field.setClickable(true);
        field.setCursorVisible(true);
        field.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    && event.getX() >= 0 && event.getX() < view.getWidth()
                    && event.getY() >= 0 && event.getY() < view.getHeight()) {
                // Keep TextView's own caret positioning and selection handling.
                // Some KitKat devices suppress implicit keyboard requests.
                view.post(() -> {
                    if (!view.hasWindowFocus() || !view.isShown() || !view.isEnabled()) return;
                    field.setFocusableInTouchMode(true);
                    if (!field.hasFocus() && !field.requestFocusFromTouch()) return;
                    InputMethodManager ime = (InputMethodManager) view.getContext()
                            .getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (ime != null) ime.showSoftInput(field, 0);
                });
            }
            return false;
        });
    }

    private static void prepareLogin(Activity screen) {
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
        if (identifier == 0 || password == 0) return;
        EditText user = screen.findViewById(identifier);
        EditText secret = screen.findViewById(password);
        Button button = screen.findViewById(submit);
        if (user == null || secret == null) return;
        enableLoginInput(user);
        enableLoginInput(secret);

        // The original fixed margins leave the password and submit button under the IME.
        screen.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        float density = screen.getResources().getDisplayMetrics().density;
        int gap = Math.round(12 * density);
        int logoId = screen.getResources().getIdentifier("image_login_top", "id", screen.getPackageName());
        View logo = logoId == 0 ? null : screen.findViewById(logoId);
        if (logo != null) setTopMargin(logo, gap);
        setTopMargin(user, gap);
        if (user.getParent() instanceof View) ((View) user.getParent()).setBackgroundColor(0xffffffff);

        Typeface font = Typeface.DEFAULT;
        try {
            font = Typeface.createFromAsset(screen.getAssets(), "fonts/notokr-regular.ttf");
        } catch (RuntimeException unavailable) {
            Log.w("MillieUiCompat", "Login font unavailable");
        }
        for (EditText field : new EditText[]{user, secret}) {
            field.setTypeface(font);
            field.setTextColor(0xff000000);
            field.setHintTextColor(0xff505050);
            StateListDrawable background = new StateListDrawable();
            int line = Math.max(1, Math.round(density));
            background.addState(new int[]{android.R.attr.state_focused}, outline(2 * line));
            background.addState(new int[0], outline(line));
            field.setBackground(background);
            field.setPadding(gap, 0, gap, 0);
            field.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        }
        if (button == null) return;
        button.setTypeface(font, Typeface.BOLD);
        button.setTextColor(0xffffffff);
        button.setBackgroundColor(0xff101010);
        button.setPadding(gap, 0, gap, 0);
        Log.i("MillieUiCompat", "Login controls styled on API 19");
    }

    private static void setTopMargin(View view, int gap) {
        if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            params.topMargin = gap;
            view.setLayoutParams(params);
        }
    }

    private static GradientDrawable outline(int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xffffffff);
        shape.setStroke(stroke, 0xff101010);
        return shape;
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
