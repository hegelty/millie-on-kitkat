package me.hegelty.kitkatwrapper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** API 19 implementation of the process-wide default network subscription. */
public final class KitKatNetworkWatcher extends BroadcastReceiver {
    private final Method renewAll;
    private final Set<Object> listeners = new LinkedHashSet<>();
    private ConnectivityManager connectivity;
    private List<String> lastNetwork;

    private KitKatNetworkWatcher(Method renewAll) {
        this.renewAll = renewAll;
    }

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        String pkg = "kr.co.millie.eink.core.network.connection.";
        Class<?> watcher = Class.forName(pkg + "DefaultNetworkWatcher", false, loader);
        Class<?> reset = Class.forName(pkg + "NetworkSwitchConnectionReset", false, loader);
        KitKatNetworkWatcher receiver = new KitKatNetworkWatcher(reset.getMethod("renewAll"));
        Method watch = watcher.getDeclaredMethod("watch", Context.class, reset);
        DexposedBridge.hookMethod(watch, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                receiver.watch((Context) param.args[0], param.args[1]);
                return null;
            }
        });
    }

    private synchronized void watch(Context context, Object listener) {
        if (connectivity == null) {
            Context app = context.getApplicationContext();
            ConnectivityManager manager =
                    (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            lastNetwork = activeNetwork(manager);
            app.registerReceiver(this, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
            connectivity = manager;
            Log.i("MillieNetwork", "Watching default connection on API 19");
        }
        listeners.add(listener);
    }

    // KitKat exposes the transport and extra info (e.g. APN) but no Network handle.
    private static List<String> activeNetwork(ConnectivityManager manager) {
        NetworkInfo info = manager.getActiveNetworkInfo();
        if (info == null || !info.isConnected()) return null;
        return Arrays.asList(String.valueOf(info.getType()), info.getExtraInfo());
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!ConnectivityManager.CONNECTIVITY_ACTION.equals(intent.getAction())) return;
        Object[] snapshot;
        synchronized (this) {
            List<String> current = activeNetwork(connectivity);
            if (current == null ? lastNetwork == null : current.equals(lastNetwork)) return;
            lastNetwork = current;
            snapshot = listeners.toArray();
        }
        for (Object listener : snapshot) {
            try {
                renewAll.invoke(listener);
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("Could not renew network clients", e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        Log.i("MillieNetwork", "Default connection changed; renewed " + snapshot.length + " listeners");
    }
}
