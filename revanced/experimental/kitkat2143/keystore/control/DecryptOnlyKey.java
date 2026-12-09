package me.hegelty.fixtures.keystore;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;

/** Loaded only where AndroidKeyStore exposes purpose and padding authorizations. */
final class DecryptOnlyKey {
    static synchronized KeyStore.PrivateKeyEntry open(String alias, boolean create)
            throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (create && !store.containsAlias(alias)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                    .build());
            generator.generateKeyPair();
        }

        KeyStore.Entry entry = store.getEntry(alias, null);
        if (!(entry instanceof KeyStore.PrivateKeyEntry)) {
            throw new InvalidKeyException("Missing or incompatible private key entry");
        }
        KeyStore.PrivateKeyEntry pair = (KeyStore.PrivateKeyEntry) entry;
        PublicKey publicKey = pair.getCertificate().getPublicKey();
        if (!(publicKey instanceof RSAPublicKey) || ((RSAPublicKey) publicKey).getModulus().bitLength() != 2048
                || !"RSA".equals(pair.getPrivateKey().getAlgorithm())) {
            throw new InvalidKeyException("Expected RSA-2048");
        }
        KeyInfo info = KeyFactory.getInstance("RSA", "AndroidKeyStore")
                .getKeySpec(pair.getPrivateKey(), KeyInfo.class);
        String[] padding = info.getEncryptionPaddings();
        if (info.getKeySize() != 2048 || info.getPurposes() != KeyProperties.PURPOSE_DECRYPT
                || padding.length != 1 || !KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1.equals(padding[0])
                || info.getSignaturePaddings().length != 0) {
            throw new InvalidKeyException("Key does not meet the required decrypt-only policy");
        }
        return pair;
    }
}
