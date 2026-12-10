package me.hegelty.kitkatwrapper;

import android.util.Log;
import android.view.View;
import android.view.ViewParent;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Field;

/** Resolve the direct content child measured by the KitKat framework decor. */
final class KitKatDecorContent {
    static void install() throws ReflectiveOperationException {
        Class<?> overlay = Class.forName("com.android.internal.widget.ActionBarOverlayLayout");
        Class<?> layoutParams = Class.forName(overlay.getName() + "$LayoutParams");
        Field content = overlay.getDeclaredField("mContent");
        content.setAccessible(true);
        DexposedBridge.hookMethod(overlay.getDeclaredMethod("pullChildren"), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (param.hasThrowable()) return;
                View target = (View) content.get(param.thisObject);
                if (target == null || target.getId() != android.R.id.content
                        || target.getParent() == param.thisObject) return;
                View child = target;
                for (ViewParent parent = child.getParent(); parent instanceof View; parent = child.getParent()) {
                    if (parent == param.thisObject) {
                        if (layoutParams.isInstance(child.getLayoutParams())) {
                            content.set(parent, child);
                            Log.i("MillieUiCompat", "KitKat decor measured direct content child");
                        }
                        return;
                    }
                    child = (View) parent;
                }
            }
        });
    }
}
