package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.content.ContextWrapper;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** API 24 diagnostic only. Give the original predicate synthetic transport inputs. */
final class NetworkTransportReference {
    static void measure(Context context) throws ReflectiveOperationException {
        Class<?> type = Class.forName("kr.co.millie.eink.core.common.network.NetworkInfo", true, context.getClassLoader());
        Field field = type.getDeclaredField("Companion");
        Object companion = field.get(null);
        Method predicate = companion.getClass().getDeclaredMethod("isNetworkConnected", Context.class);
        Class<?> binder = Class.forName("android.net.IConnectivityManager");
        Network network = Network.class.getConstructor(int.class).newInstance(123);
        Method add = NetworkCapabilities.class.getMethod("addTransportType", int.class);
        // getActiveNetwork and getNetworkCapabilities are the only service calls in the official trace.
        NetworkCapabilities[] answer = new NetworkCapabilities[1];
        Object service = Proxy.newProxyInstance(binder.getClassLoader(), new Class<?>[]{binder}, (p, method, args) -> {
            switch (method.getName()) {
                case "getActiveNetwork": return answer[0] == null ? null : network;
                case "getNetworkCapabilities": return answer[0];
                default: throw new UnsupportedOperationException(method.getName());
            }
        });
        // The hidden API 24 constructor updates sInstance; restore it even if the measurement fails.
        Field singleton = ConnectivityManager.class.getDeclaredField("sInstance");
        singleton.setAccessible(true);
        Object previous = singleton.get(null);
        try {
            ConnectivityManager manager = ConnectivityManager.class.getConstructor(Context.class, binder)
                    .newInstance(context, service);
            Context input = new ContextWrapper(context) {
                @Override public Object getSystemService(String name) {
                    return CONNECTIVITY_SERVICE.equals(name) ? manager : super.getSystemService(name);
                }
            };
            // API 24 transports: cellular, Wi-Fi, Bluetooth, Ethernet and VPN.
            for (int transport = -2; transport <= 4; transport++) {
                answer[0] = transport == -2 ? null : new NetworkCapabilities();
                if (transport >= 0) add.invoke(answer[0], transport);
                Log.i("MillieAgentRef", "reference transport=" + transport + " connected=" + predicate.invoke(companion, input));
            }
        } finally {
            singleton.set(null, previous);
        }
    }
}
