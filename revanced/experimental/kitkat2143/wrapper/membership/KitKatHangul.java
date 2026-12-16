package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.Log;
import android.widget.TextView;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.ref.WeakReference;

/** Some KitKat images ship a subset of DroidSansFallback containing 가 but missing 한. */
final class KitKatHangul {
    private static WeakReference<AssetManager> fontAssets;
    private static WeakReference<Typeface> regularFace;

    // The fallback hook already keeps this face alive on affected devices.
    // Share it with the progress view, without pinning an activity's assets.
    static synchronized Typeface regular(Context context) {
        AssetManager assets = context.getAssets();
        if (fontAssets != null && fontAssets.get() == assets) {
            Typeface hit = regularFace.get();
            if (hit != null) return hit;
        }
        Typeface font = Typeface.createFromAsset(assets, "fonts/notokr-regular.ttf");
        regularFace = new WeakReference<>(font);
        fontAssets = new WeakReference<>(assets);
        return font;
    }

    static void install(Context context) throws ReflectiveOperationException {
        if (drawsHangul(null)) return;
        final Typeface font;
        try {
            font = regular(context);
        } catch (RuntimeException e) {
            Log.w("MillieUiCompat", "Bundled Korean font unavailable");
            return;
        }
        if (!drawsHangul(font)) return;
        // Run before layout so wrapping and hit testing use the same glyphs as drawing.
        DexposedBridge.hookMethod(TextView.class.getDeclaredMethod("onMeasure", int.class, int.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        TextView view = (TextView) param.thisObject;
                        Typeface face = view.getTypeface();
                        if (face != null && face != Typeface.DEFAULT && face != Typeface.DEFAULT_BOLD
                                && face != Typeface.SANS_SERIF && face != Typeface.defaultFromStyle(face.getStyle())) return;
                        if (containsHangul(view.getText()) || containsHangul(view.getHint())) {
                            view.setTypeface(font, face == null ? Typeface.NORMAL : face.getStyle());
                        }
                    }
                });
        Log.i("MillieUiCompat", "Using bundled Hangul fallback");
    }

    private static boolean drawsHangul(Typeface face) {
        Paint paint = new Paint();
        paint.setTextSize(64);
        paint.setTypeface(face);
        Rect bounds = new Rect();
        paint.getTextBounds("한", 0, 1, bounds);
        return !bounds.isEmpty();
    }

    private static boolean containsHangul(CharSequence text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '가' && ch <= '힣') return true;
        }
        return false;
    }
}
