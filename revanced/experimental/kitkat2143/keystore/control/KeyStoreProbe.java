package me.hegelty.fixtures.keystore;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Process;
import android.util.Base64;
import java.security.Key;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.Arrays;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;

public final class KeyStoreProbe extends Instrumentation {
    private static final byte[] MESSAGE = {19, 42, 7, 0, -1};
    private String phase;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args.getString("phase");
        start();
    }

    private static byte[] transform(int mode, Key key, byte[] input) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(mode, key);
        return cipher.doFinal(input);
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new IllegalStateException(label);
    }

    private void runPhase(Bundle result) throws Exception {
        Context ctx = getTargetContext();
        SharedPreferences prefs = ctx.getSharedPreferences("fixture", Context.MODE_PRIVATE);
        KeyPair main = KeyStoreCompat.openOrCreate(ctx, "fixture-primary");
        String publicDigest = Base64.encodeToString(
                MessageDigest.getInstance("SHA-256").digest(main.getPublic().getEncoded()), Base64.NO_WRAP);
        check(main.getPrivate().getEncoded() == null, "Unexpected private key encoding");
        int pid = Process.myPid();
        if ("create".equals(phase)) {
            byte[] ciphertext = transform(Cipher.ENCRYPT_MODE, main.getPublic(), MESSAGE);
            check(Arrays.equals(MESSAGE, transform(Cipher.DECRYPT_MODE, main.getPrivate(), ciphertext)),
                    "Initial decrypt mismatch");
            check(prefs.edit().putString("digest", publicDigest).putInt("pid", pid)
                    .putString("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP)).commit(),
                    "Could not store fixture");
        } else if ("reopen".equals(phase)) {
            check(prefs.contains("pid") && prefs.getInt("pid", -1) != pid, "Expected new process");
            check(publicDigest.equals(prefs.getString("digest", null)), "Public key changed");
            byte[] ciphertext = Base64.decode(prefs.getString("ciphertext", ""), Base64.NO_WRAP);
            check(Arrays.equals(MESSAGE, transform(Cipher.DECRYPT_MODE, main.getPrivate(), ciphertext)),
                    "Persisted ciphertext decrypt mismatch");
            KeyPair other = KeyStoreCompat.openOrCreate(ctx, "fixture-other");
            check(!Arrays.equals(main.getPublic().getEncoded(), other.getPublic().getEncoded()),
                    "Expected distinct keys");
            int exceptions = 0;
            int empty = 0;
            for (int i = 0; i < 16; i++) {
                byte[] sample = transform(Cipher.ENCRYPT_MODE, main.getPublic(), MESSAGE);
                try {
                    byte[] wrong = transform(Cipher.DECRYPT_MODE, other.getPrivate(), sample);
                    if (wrong != null && wrong.length != 0) {
                        throw new IllegalStateException("Wrong key returned " + wrong.length + " bytes");
                    }
                    empty++;
                } catch (BadPaddingException | IllegalBlockSizeException expected) {
                    exceptions++;
                }
            }
            result.putInt("wrongKeyExceptions", exceptions);
            result.putInt("wrongKeyNoPlaintext", empty);
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(main.getPrivate());
            signature.update(MESSAGE);
            byte[] signed = signature.sign();
            signature.initVerify(main.getPublic());
            signature.update(MESSAGE);
            check(signature.verify(signed), "Legacy RSA signature did not verify");
            result.putString("legacySigning", "permitted");
        } else {
            throw new IllegalArgumentException("Expected create or reopen");
        }
        result.putInt("pid", pid);
        result.putString("privateEncoding", "null");
        result.putString("phase", phase);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            runPhase(result);
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("failure", e.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
