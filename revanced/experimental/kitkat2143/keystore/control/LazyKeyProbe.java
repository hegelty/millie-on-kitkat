package me.hegelty.fixtures.keystore;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.security.InvalidKeyException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.BadPaddingException;
import javax.crypto.IllegalBlockSizeException;

public final class LazyKeyProbe extends Instrumentation {
    private static final byte[] SAMPLE = {19, 24, 1};
    private static final String EAGER = "fixture-eager";
    private static final String LAZY = "fixture-lazy";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private interface Operation {
        void run() throws Exception;
    }

    private static void expectKeyFailure(Operation operation) throws Exception {
        try {
            operation.run();
        } catch (InvalidKeyException expected) {
            return;
        }
        throw new IllegalStateException("Expected key policy or missing key rejection");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private void probe(Bundle result) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        check(!store.containsAlias(EAGER) && !store.containsAlias(LAZY), "Expected clean fixture");
        LazyKeyAgent eager = new LazyKeyAgent(EAGER);
        LazyKeyAgent lazy = new LazyKeyAgent(LAZY);
        check(!store.containsAlias(LAZY), "Constructor created an alias");

        if (Build.VERSION.SDK_INT < 23) {
            expectKeyFailure(eager::prepare);
            expectKeyFailure(() -> lazy.encrypt(SAMPLE));
            expectKeyFailure(() -> lazy.decrypt(new byte[256]));
            check(!store.containsAlias(EAGER) && !store.containsAlias(LAZY), "Policy failure created a key");
            KeyStoreCompat.openOrCreate(getTargetContext(), LAZY);
            expectKeyFailure(() -> lazy.decrypt(new byte[256]));
            result.putString("policy", "eager startup and lazy operations rejected on API 19");
        } else {
            eager.prepare();
            check(store.containsAlias(EAGER) && !store.containsAlias(LAZY), "Unexpected startup key state");
            expectKeyFailure(() -> lazy.decrypt(new byte[256]));
            check(!store.containsAlias(LAZY), "Missing decryption key was regenerated");
            byte[] ciphertext = lazy.encrypt(SAMPLE);
            check(Arrays.equals(SAMPLE, lazy.decrypt(ciphertext)), "Round trip failed");
            try {
                lazy.decrypt(new byte[256]); // RSA zero cannot contain a PKCS#1 v1.5 padding block.
                throw new IllegalStateException("Invalid ciphertext accepted");
            } catch (BadPaddingException | IllegalBlockSizeException expected) {
                result.putString("invalidCiphertext", "rejected");
            }
            store.deleteEntry(LAZY);
            expectKeyFailure(() -> lazy.decrypt(ciphertext));
            check(!store.containsAlias(LAZY), "Deleted decryption key was regenerated");
            // Replace the fixture key with a legacy RSA key that also permits signing.
            KeyStoreCompat.openOrCreate(getTargetContext(), LAZY);
            expectKeyFailure(() -> lazy.encrypt(SAMPLE));
            expectKeyFailure(() -> lazy.decrypt(ciphertext));
            result.putString("policy", "round trip passed; missing and overprivileged keys rejected");
        }
        result.putString("phase", "lazy");
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            probe(result);
            finish(Activity.RESULT_OK, result);
        } catch (Exception failure) {
            result.putString("failure", failure.getClass().getName() + ": " + failure.getMessage());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
