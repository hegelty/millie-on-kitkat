package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.VisibilityParameters;
import android.util.Log;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.KeyPairGenerator;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

final class PlatformContractProbe {
    private static final String TAG = "MilliePlatform";
    private static final String PROVIDER = "AndroidKeyStore";

    static void inspect(Context context, ClassLoader lookup) throws ClassNotFoundException {
        ClassLoader agent = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, lookup).getClassLoader();
        ClassLoader wrapper = PlatformContractProbe.class.getClassLoader();
        Log.i(TAG, "agent=" + agent.getClass().getSimpleName() + " wrapper=" + wrapper.getClass().getSimpleName()
                + " agentIsWrapperParent=" + (agent == wrapper.getParent()));
        for (String name : new String[]{VisibilityParameters.class.getName(),
                "android.security.keystore.KeyGenParameterSpec", "android.security.keystore.KeyGenParameterSpec$Builder",
                "android.security.KeyPairGeneratorSpec", "androidx.core.app.KitKatNotificationBuilder"}) {
            Log.i(TAG, name + " agentLookup=" + resolve(name, agent, agent, wrapper)
                    + " wrapperLookup=" + resolve(name, wrapper, agent, wrapper));
        }
        try {
            testGenerator(context);
        } catch (GeneralSecurityException e) {
            Log.e(TAG, "JCA probe failed: " + e.getClass().getSimpleName());
        }
    }

    private static String resolve(String name, ClassLoader lookup, ClassLoader agent, ClassLoader wrapper) {
        try {
            ClassLoader defining = Class.forName(name, false, lookup).getClassLoader();
            if (defining == agent) return "agent";
            if (defining == wrapper) return "wrapper";
            return defining == null ? "bootstrap" : defining.getClass().getSimpleName();
        } catch (ClassNotFoundException e) {
            return "absent";
        } catch (LinkageError e) {
            return e.getClass().getSimpleName();
        }
    }

    private static void testGenerator(Context context) throws GeneralSecurityException {
        KeyPairGenerator probe = KeyPairGenerator.getInstance("RSA", PROVIDER);
        Log.i(TAG, "provider=" + probe.getProvider().getName());
        try {
            probe.initialize(new VisibilityParameters());
            Log.i(TAG, "foreign spec accepted at initialize");
        } catch (InvalidAlgorithmParameterException expected) {
            Log.i(TAG, "foreign spec rejected at initialize: " + expected.getClass().getSimpleName());
        }
        KeyPairGeneratorSpec legacy = new KeyPairGeneratorSpec.Builder(context)
                .setAlias("compat-initialize-only").setKeyType("RSA").setKeySize(2048)
                .setSubject(new X500Principal("CN=Compatibility probe")).setSerialNumber(BigInteger.ONE)
                .setStartDate(new Date(0)).setEndDate(new Date(4102444800000L)).build();
        KeyPairGenerator.getInstance("RSA", PROVIDER).initialize(legacy);
        Log.i(TAG, "legacy spec accepted at initialize");
    }
}
