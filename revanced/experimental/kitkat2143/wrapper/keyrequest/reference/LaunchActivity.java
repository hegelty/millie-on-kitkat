package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.KeyStore;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Diagnostic launcher for a fresh API 24 reference install with synthetic data only. */
public final class LaunchActivity extends Activity {
    private static final String TAG = "MillieAgentRef";
    private static final String SAMPLE = "fixture-account-id-2143";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT == 24 && state == null) {
            try {
                if (getIntent().getBooleanExtra("transportReference", false)) {
                    NetworkTransportReference.measure(this);
                } else if (getIntent().getBooleanExtra("storageDeclarations", false)) {
                    describeStorage();
                } else if (getIntent().getBooleanExtra("syntheticStorage", false)) {
                    Class<?> type = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, getClassLoader());
                    UserIdStorageProbe.start(this, type.getConstructor(Context.class).newInstance(this));
                } else {
                    run();
                }
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "phase failed: " + e.getClass().getSimpleName());
            }
        }
    }

    private void run() throws Exception {
        SharedPreferences prefs = getSharedPreferences("agent-reference", MODE_PRIVATE);
        String saved = prefs.getString("fixture-ciphertext", null);
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        Set<String> before = new HashSet<>(Collections.list(store.aliases()));
        Class<?> type = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, getClassLoader());
        Object agent = type.getConstructor(Context.class).newInstance(this);
        Method decrypt = type.getMethod("decrypt", String.class);
        Set<String> added = new HashSet<>(Collections.list(store.aliases()));
        added.removeAll(before);
        Log.i(TAG, "new entries=" + added.size() + " reopen=" + (saved != null));
        // The original Application can initialize its agent before this Activity.
        if (saved != null && !added.isEmpty()) throw new IllegalStateException("Unexpected new entry on reopen");
        if (saved == null) {
            String ciphertext = (String) type.getMethod("encrypt", String.class).invoke(agent, SAMPLE);
            boolean distinct = ciphertext != null && !ciphertext.isEmpty() && !SAMPLE.equals(ciphertext);
            Log.i(TAG, "encrypt produced distinct nonempty output=" + distinct);
            if (!distinct || !SAMPLE.equals(decrypt.invoke(agent, ciphertext))) {
                throw new IllegalStateException("Original agent round trip failed");
            }
            if (!prefs.edit().putString("fixture-ciphertext", ciphertext).commit()) {
                throw new IllegalStateException("Could not persist fixture");
            }
            Log.i(TAG, "original encrypt/decrypt round trip matched; ciphertext saved");
            describeIdMethods("kr.co.millie.eink.core.data.datasource.UserLocalDataSource");
            describeIdMethods("kr.co.millie.eink.core.data.repository.user.UserRepositoryImpl");
        } else {
            if (!SAMPLE.equals(decrypt.invoke(agent, saved))) {
                throw new IllegalStateException("Reopened agent could not read fixture");
            }
            Log.i(TAG, "original decrypt matched across process restart");
            try {
                Object result = decrypt.invoke(agent, "AA==");
                Log.i(TAG, "short ciphertext returned: null=" + (result == null)
                        + " empty=" + "".equals(result) + " inputUnchanged=" + "AA==".equals(result));
            } catch (InvocationTargetException e) {
                Log.i(TAG, "short ciphertext threw " + e.getCause().getClass().getName());
            }
        }
    }

    private void describeIdMethods(String name) throws ClassNotFoundException {
        for (Method method : Class.forName(name, false, getClassLoader()).getDeclaredMethods()) {
            String lower = method.getName().toLowerCase(Locale.US);
            if (lower.contains("userid") || lower.contains("encrypt") || lower.contains("decrypt")) {
                Log.i(TAG, "declaration " + name + "." + method.getName() + " argc=" + method.getParameterTypes().length);
            }
        }
    }

    /** Declarations only. Do not instantiate the repository or open its user database. */
    private void describeStorage() throws ClassNotFoundException {
        String core = "kr.co.millie.eink.core.";
        for (String name : new String[]{"data.repository.user.UserRepositoryImpl",
                "data.datasource.UserLocalDataSource", "database.UserStorage",
                "database.dao.UserInfoDao", "database.entity.UserInfoEntity"}) {
            Class<?> type = Class.forName(core + name, false, getClassLoader());
            Set<String> signatures = new TreeSet<>();
            for (Method method : type.getDeclaredMethods()) {
                String lower = method.getName().toLowerCase(Locale.ROOT);
                if (!(lower.contains("user") || lower.contains("insert") || lower.contains("save")
                        || lower.contains("update") || lower.contains("encrypt") || lower.contains("decrypt"))) continue;
                StringBuilder signature = new StringBuilder(type.getSimpleName()).append('.')
                        .append(method.getName()).append('(');
                for (Class<?> parameter : method.getParameterTypes()) {
                    if (signature.charAt(signature.length() - 1) != '(') signature.append(',');
                    signature.append(parameter.getSimpleName());
                }
                signatures.add(signature.append(") -> ").append(method.getReturnType().getSimpleName()).toString());
            }
            for (String signature : signatures) Log.i(TAG, "storage declaration " + signature);
        }
    }
}
