package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Looper;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;

final class KitKatTransport {
    static void installServerLooper(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> worker = loader.loadClass("kr.co.millie.core.utils.nanohttp.NanoHTTPD$ClientHandler");
        // Each connection has a dedicated Thread. Handler() needs a queue even
        // during synchronous request processing. Never quit a caller's queue.
        DexposedBridge.hookMethod(worker.getDeclaredMethod("run"), new XC_MethodHook() {
            private final ThreadLocal<MethodHookParam> owner = new ThreadLocal<>();

            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (Looper.myLooper() == null) {
                    Looper.prepare();
                    owner.set(param);
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (owner.get() != param) return;
                owner.remove();
                if (param.hasThrowable()) {
                    Looper.myLooper().quit();
                } else {
                    Looper.myLooper().quitSafely();
                    Looper.loop();
                }
            }
        });
        KitKatFileCache.install(loader);
    }

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> owner = loader.loadClass("kr.co.millie.eink.core.common.network.NetworkInfo$Companion");
        DexposedBridge.hookMethod(owner.getDeclaredMethod("isNetworkConnected", Context.class),
                new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam param) {
                        Context context = (Context) param.args[0];
                        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                        NetworkInfo active = manager.getActiveNetworkInfo();
                        if (active == null || !active.isConnected()) return false;
                        switch (active.getType()) {
                            case ConnectivityManager.TYPE_MOBILE:
                            case ConnectivityManager.TYPE_WIFI:
                            case ConnectivityManager.TYPE_BLUETOOTH:
                            case ConnectivityManager.TYPE_ETHERNET:
                                return true;
                            default:
                                return false;
                        }
                    }
                });
    }
}
