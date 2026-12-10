package me.hegelty.fixtures.keystore;

import android.content.Context;
import android.security.KeyPairGeneratorSpec;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Calendar;
import javax.security.auth.x500.X500Principal;

/** Opens an app-owned RSA keypair. A pre-existing, incompatible entry is an error. */
public final class KeyStoreCompat {
    private static final String PROVIDER = "AndroidKeyStore";

    public static synchronized KeyPair openOrCreate(Context context, String alias)
            throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        if (!store.containsAlias(alias)) {
            Calendar start = Calendar.getInstance();
            Calendar end = (Calendar) start.clone();
            end.add(Calendar.YEAR, 25);
            KeyPairGeneratorSpec spec = new KeyPairGeneratorSpec.Builder(context)
                    .setAlias(alias).setKeyType("RSA").setKeySize(2048)
                    .setAlgorithmParameterSpec(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
                    .setSubject(new X500Principal("CN=KitKat synthetic fixture"))
                    .setSerialNumber(BigInteger.ONE)
                    .setStartDate(start.getTime()).setEndDate(end.getTime()).build();
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", PROVIDER);
            generator.initialize(spec);
            generator.generateKeyPair();
        }
        return readPair(store, alias);
    }

    public static KeyPair openExisting(String alias) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        if (!store.containsAlias(alias)) throw new java.security.InvalidKeyException("Missing fixture key");
        return readPair(store, alias);
    }

    private static KeyPair readPair(KeyStore store, String alias) throws GeneralSecurityException {
        KeyStore.Entry entry = store.getEntry(alias, null);
        if (!(entry instanceof KeyStore.PrivateKeyEntry)) {
            throw new GeneralSecurityException("Expected a private key entry");
        }
        KeyStore.PrivateKeyEntry pair = (KeyStore.PrivateKeyEntry) entry;
        PublicKey publicKey = pair.getCertificate().getPublicKey();
        if (!(publicKey instanceof RSAPublicKey) ||
                ((RSAPublicKey) publicKey).getModulus().bitLength() != 2048 ||
                !RSAKeyGenParameterSpec.F4.equals(((RSAPublicKey) publicKey).getPublicExponent())) {
            throw new GeneralSecurityException("Expected an RSA-2048 key with exponent F4");
        }
        return new KeyPair(publicKey, pair.getPrivateKey());
    }
}
