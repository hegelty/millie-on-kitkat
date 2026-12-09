package me.hegelty.fixtures.keystore;

import android.os.Build;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyStore;
import javax.crypto.Cipher;

/** Independent fixture. Construction does not open the store or create a key. */
final class LazyKeyAgent {
    private final String alias;

    LazyKeyAgent(String alias) {
        this.alias = alias;
    }

    // Shared by the eager control (called at startup) and lazy public-key encryption.
    void prepare() throws GeneralSecurityException, IOException {
        checkedEntry(true);
    }

    byte[] encrypt(byte[] message) throws GeneralSecurityException, IOException {
        KeyStore.PrivateKeyEntry entry = checkedEntry(true);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, entry.getCertificate().getPublicKey());
        return cipher.doFinal(message);
    }

    byte[] decrypt(byte[] ciphertext) throws GeneralSecurityException, IOException {
        KeyStore.PrivateKeyEntry entry = checkedEntry(false);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, entry.getPrivateKey());
        return cipher.doFinal(ciphertext);
    }

    private KeyStore.PrivateKeyEntry checkedEntry(boolean create) throws GeneralSecurityException, IOException {
        if (Build.VERSION.SDK_INT < 23) {
            throw new InvalidKeyException("System-enforced decrypt-only RSA requires API 23");
        }
        return DecryptOnlyKey.open(alias, create);
    }
}
