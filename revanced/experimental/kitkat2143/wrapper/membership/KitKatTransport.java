package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;

final class KitKatTransport {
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
