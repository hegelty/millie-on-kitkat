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
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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

    @Override public synchronized void onReceive(Context context, Intent intent) {
        if (!ConnectivityManager.CONNECTIVITY_ACTION.equals(intent.getAction())) return;
        List<String> current = activeNetwork(connectivity);
        if (current == null ? lastNetwork == null : current.equals(lastNetwork)) return;
        Object[] snapshot = listeners.toArray();
        // renewAll can close idle OkHttp sockets. Keep the broadcast alive
        // until that work finishes, without running socket I/O on the UI.
        PendingResult result = goAsync();
        try {
            Renewals.QUEUE.execute(() -> {
                try {
                    renew(snapshot);
                } finally {
                    result.finish();
                }
            });
            lastNetwork = current;
        } catch (RuntimeException failure) {
            result.finish();
            Log.w("MillieNetwork", "Could not schedule connection renewal: "
                    + failure.getClass().getName());
        }
    }

    // Only the first actual change needs a worker. Keep transitions in
    // order and release the thread again when the connection is stable.
    private static final class Renewals {
        static final ThreadPoolExecutor QUEUE = new ThreadPoolExecutor(
                0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
    }

    private void renew(Object[] snapshot) {
        int renewed = 0;
        for (Object listener : snapshot) {
            try {
                renewAll.invoke(listener);
                renewed++;
            } catch (InvocationTargetException | IllegalAccessException e) {
                Throwable cause = e instanceof InvocationTargetException ? e.getCause() : e;
                if (cause instanceof Error) throw (Error) cause;
                // A broken listener must not strand the remaining clients.
                Log.w("MillieNetwork", "Could not renew network client: " + cause.getClass().getName());
            }
        }
        Log.i("MillieNetwork", "Default connection changed; renewed " + renewed + " listeners");
    }
}
