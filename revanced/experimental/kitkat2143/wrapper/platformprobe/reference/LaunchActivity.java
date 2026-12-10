package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.util.Log;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Fresh API 24 reference only. Report policy for the new entry, never a pre-existing account key. */
public final class LaunchActivity extends Activity {
    private static final String TAG = "MilliePolicyRef";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT == 24 && state == null) {
            try {
                measure();
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Measurement failed: " + e.getClass().getSimpleName());
            }
        }
        finish();
    }

    private void measure() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        Set<String> before = new HashSet<>(Collections.list(store.aliases()));
        Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, getClassLoader())
                .getConstructor(Context.class).newInstance(this);
        Set<String> added = new HashSet<>(Collections.list(store.aliases()));
        added.removeAll(before);
        if (added.size() != 1) {
            Log.i(TAG, "Expected one new entry; observed " + added.size());
            return;
        }
        String alias = added.iterator().next();
        if (!store.entryInstanceOf(alias, KeyStore.PrivateKeyEntry.class)) {
            Log.i(TAG, "New entry was not an asymmetric key pair");
            return;
        }
        X509Certificate certificate = (X509Certificate) store.getCertificate(alias);
        RSAPublicKey pub = (RSAPublicKey) certificate.getPublicKey();
        KeyInfo info = KeyFactory.getInstance(pub.getAlgorithm(), "AndroidKeyStore")
                .getKeySpec(store.getKey(alias, null), KeyInfo.class);
        Log.i(TAG, "algorithm=" + pub.getAlgorithm() + " bits=" + info.getKeySize()
                + " exponentF4=" + RSAKeyGenParameterSpec.F4.equals(pub.getPublicExponent())
                + " purposes=" + info.getPurposes() + " generated=" + (info.getOrigin() == KeyProperties.ORIGIN_GENERATED)
                + " hardware=" + info.isInsideSecureHardware());
        Log.i(TAG, "digests=" + Arrays.toString(info.getDigests()) + " modes=" + Arrays.toString(info.getBlockModes())
                + " encryptionPadding=" + Arrays.toString(info.getEncryptionPaddings())
                + " signaturePadding=" + Arrays.toString(info.getSignaturePaddings()));
        Log.i(TAG, "keyStartBound=" + (info.getKeyValidityStart() != null)
                + " originationEndBound=" + (info.getKeyValidityForOriginationEnd() != null)
                + " consumptionEndBound=" + (info.getKeyValidityForConsumptionEnd() != null)
                + " requiresUserAuth=" + info.isUserAuthenticationRequired()
                + " authDuration=" + info.getUserAuthenticationValidityDurationSeconds()
                + " hardwareUserAuth=" + info.isUserAuthenticationRequirementEnforcedBySecureHardware()
                + " onBody=" + info.isUserAuthenticationValidWhileOnBody()
                + " invalidatedOnEnrollment=" + info.isInvalidatedByBiometricEnrollment());
    }
}
