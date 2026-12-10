package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.KeyStore;

/** Shell-invoked synthetic check in the API 19 diagnostic APK, outside the ordinary launcher. */
public final class KeyFailureActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT == 19 && state == null) {
            try {
                KeyStore store = KeyStore.getInstance("AndroidKeyStore");
                store.load(null);
                int before = store.size();
                Class<?> key = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, getClassLoader());
                Object agent = key.getConstructor(Context.class).newInstance(this);
                if (!KeyRequestProvider.refusedMissingEntry) throw new IllegalStateException("Expected provider refusal");
                String phase = getIntent().getStringExtra("candidate");
                if (phase != null) {
                    KitKatIdCandidate.start(this, agent, phase);
                    finish();
                    return;
                }
                if (getIntent().getBooleanExtra("syntheticStorage", false)) {
                    UserIdStorageProbe.start(this, agent);
                }
                measure(key.getMethod("encrypt", String.class), agent, "fixture-account-id-2143");
                measure(key.getMethod("decrypt", String.class), agent, "AA==");
                Log.i("MillieKeyFailure", "entry count unchanged=" + (store.size() == before));
            } catch (Exception | LinkageError e) {
                Log.e("MillieKeyFailure", "check failed: " + e.getClass().getSimpleName());
            }
        }
        finish();
    }

    private static void measure(Method method, Object agent, String input) throws IllegalAccessException {
        try {
            Object result = method.invoke(agent, input);
            Log.i("MillieKeyFailure", method.getName() + " null=" + (result == null)
                    + " empty=" + "".equals(result) + " inputUnchanged=" + input.equals(result));
        } catch (InvocationTargetException e) {
            Log.i("MillieKeyFailure", method.getName() + " threw " + e.getCause().getClass().getName());
        }
    }
}
