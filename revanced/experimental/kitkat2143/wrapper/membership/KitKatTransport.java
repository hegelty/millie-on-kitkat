package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Looper;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

final class KitKatTransport {
    // On a single KitKat core the HTTP/2 reader and the file writer wake
    // each other for each block. Only the dedicated file client is eligible.
    static void installFileClient(ClassLoader loader) throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 19) return;
        Class<?> module = loader.loadClass("kr.co.millie.eink.core.network.di.ApiModule");
        Method factory = module.getDeclaredMethod("provideFileDownloadOkHttpClient");
        Class<?> client = loader.loadClass("okhttp3.OkHttpClient");
        if (factory.getReturnType() != client) throw new NoSuchMethodException(factory.getName());
        Class<?> protocol = loader.loadClass("okhttp3.Protocol");
        Object http1 = protocol.getField("HTTP_1_1").get(null);
        Object http2 = protocol.getField("HTTP_2").get(null);
        DexposedBridge.hookMethod(factory, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                Object original = param.getResult();
                if (original == null || original.getClass() != client) return;
                try {
                    Object adjusted = fileClient(original, http1, http2);
                    if (adjusted != original) {
                        param.setResult(adjusted);
                        android.util.Log.i("MillieNetwork", "KitKat file client HTTP/1.1");
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    // Keep the original client and all its policies.
                }
            }
        });
    }

    static Object fileClient(Object original, Object http1, Object http2)
            throws ReflectiveOperationException {
        Class<?> client = original.getClass();
        Method protocols = client.getMethod("protocols");
        Object current = protocols.invoke(original);
        if (!(current instanceof List)) return original;
        List<?> offered = (List<?>) current;
        if (offered.size() != 2 || offered.get(0) != http2 || offered.get(1) != http1) return original;
        Object builder = client.getMethod("newBuilder").invoke(original);
        Class<?> type = builder.getClass();
        List<?> single = Collections.singletonList(http1);
        type.getMethod("protocols", List.class).invoke(builder, single);
        Object updated = type.getMethod("build").invoke(builder);
        return client.isInstance(updated) && single.equals(protocols.invoke(updated)) ? updated : original;
    }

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
