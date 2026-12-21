package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Looper;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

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
        if (!client.isInstance(updated) || !single.equals(protocols.invoke(updated))) return original;
        return fileReadWindow(updated);
    }

    // Keep HTTP/1.1 if the optional listener or its app-provided dependencies
    // are unavailable to the wrapper class loader.
    private static Object fileReadWindow(Object http1) {
        Class<?> client = http1.getClass();
        if (!"okhttp3.OkHttpClient".equals(client.getName())) return http1;
        try {
            int readMillis = (Integer) client.getMethod("readTimeoutMillis").invoke(http1);
            if (readMillis != 300000
                    || !Collections.emptyList().equals(client.getMethod("interceptors").invoke(http1))
                    || !Collections.emptyList().equals(client.getMethod("networkInterceptors").invoke(http1))) {
                return http1;
            }
            ClassLoader loader = KitKatTransport.class.getClassLoader();
            Class<?> factory = loader.loadClass("okhttp3.EventListener$Factory");
            Class<?> adapter = loader.loadClass("me.hegelty.kitkatwrapper.FileReadWindow$Factory");
            Method getter = client.getMethod("eventListenerFactory");
            Object delegate = getter.invoke(http1);
            if (!factory.isInstance(delegate) || adapter.isInstance(delegate)) return http1;
            Object listener = adapter.getDeclaredConstructor(factory, int.class)
                    .newInstance(delegate, readMillis);
            Object builder = client.getMethod("newBuilder").invoke(http1);
            Class<?> type = builder.getClass();
            type.getMethod("eventListenerFactory", factory).invoke(builder, listener);
            Object result = type.getMethod("build").invoke(builder);
            if (client.isInstance(result) && getter.invoke(result) == listener) return result;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // The listener is optional.
        }
        return http1;
    }

    static void installServerLooper(ClassLoader loader) throws ReflectiveOperationException {
        installServerLooper(loader, false);
    }

    static void installServerLooper(ClassLoader loader, boolean viewer) throws ReflectiveOperationException {
        Class<?> worker = loader.loadClass("kr.co.millie.core.utils.nanohttp.NanoHTTPD$ClientHandler");
        Field socket = viewer && Build.VERSION.SDK_INT == 19 ? acceptedSocket(worker) : null;
        // Each connection has a dedicated Thread. Handler() needs a queue even
        // during synchronous request processing. Never quit a caller's queue.
        DexposedBridge.hookMethod(worker.getDeclaredMethod("run"), new XC_MethodHook() {
            private final ThreadLocal<MethodHookParam> owner = new ThreadLocal<>();

            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (socket != null) {
                    try {
                        sendImmediately((Socket) socket.get(param.thisObject));
                    } catch (IllegalAccessException | RuntimeException unavailable) {
                        // Still prepare the server's queue.
                    }
                }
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

    private static Field acceptedSocket(Class<?> worker) {
        try {
            Field field = worker.getDeclaredField("acceptSocket");
            if (field.getType() != Socket.class) return null;
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    // The reader writes headers and a small body separately. A delayed ACK
    // for the headers can hold up the WebView's next local document.
    static void sendImmediately(Socket socket) {
        InetAddress peer = socket == null ? null : socket.getInetAddress();
        if (peer == null || !peer.isLoopbackAddress()) return;
        try {
            socket.setTcpNoDelay(true);
        } catch (SocketException ignored) {
            // A cancelled request may have closed the connection.
        }
    }

    static boolean localIdentity(Object peer, Object encoding) {
        // These WebView lists allow identity. Preserve negotiation for
        // weighted preferences, wildcards and unknown encodings.
        return ("127.0.0.1".equals(peer) || "::1".equals(peer) || "0:0:0:0:0:0:0:1".equals(peer))
                && ("gzip, deflate".equals(encoding) || "gzip".equals(encoding)
                    || "gzip,deflate".equals(encoding));
    }

    static void installLocalEncoding(ClassLoader loader) throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 19) return;
        Class<?> server = loader.loadClass("kr.co.millie.core.utils.nanohttp.NanoHTTPD");
        Class<?> session = loader.loadClass(server.getName() + "$HTTPSession");
        Class<?> response = loader.loadClass(server.getName() + "$Response");
        Method execute = session.getDeclaredMethod("execute");
        Method headers = session.getDeclaredMethod("getHeaders");
        Method remote = session.getDeclaredMethod("getRemoteIpAddress");
        Method gzip = server.getDeclaredMethod("useGzipWhenAccepted", response);
        // A keep-alive connection serves multiple requests. Inspect the
        // current request only after the server has parsed its headers.
        ThreadLocal<Object> current = new ThreadLocal<>();
        XC_MethodHook context = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                current.set(param.thisObject);
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                current.remove();
            }
        };
        XC_MethodHook encoding = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !Boolean.TRUE.equals(param.getResult())) return;
                Object request = current.get();
                if (request == null) return;
                try {
                    Object map = headers.invoke(request);
                    if (map instanceof Map && localIdentity(remote.invoke(request),
                            ((Map<?, ?>) map).get("accept-encoding"))) param.setResult(Boolean.FALSE);
                } catch (ReflectiveOperationException | RuntimeException unavailable) {
                    // Preserve the server's original decision.
                }
            }
        };
        XC_MethodHook.Unhook registration = DexposedBridge.hookMethod(execute, context);
        try {
            DexposedBridge.hookMethod(gzip, encoding);
        } catch (RuntimeException | Error failed) {
            registration.unhook();
            throw failed;
        }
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
