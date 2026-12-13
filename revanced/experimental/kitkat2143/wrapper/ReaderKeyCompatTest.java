package me.hegelty.kitkatwrapper;

import java.security.InvalidAlgorithmParameterException;
import java.security.spec.RSAKeyGenParameterSpec;

/** Verify the allowed request shape without generating keys or using an account. */
public final class ReaderKeyCompatTest {
    private static final RSAKeyGenParameterSpec RSA =
            new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4);
    private static final String[] DIGESTS = {"SHA-256", "SHA-512"};
    private static final String[] PADDING = {"PKCS1Padding"};

    private static void reject(String provider, int purposes, Object spec, String[] hashes, String[] pads) {
        try {
            ReaderKeyCompat.validate("RSA", provider, purposes, spec, hashes, pads);
            throw new AssertionError("Unexpected request accepted");
        } catch (InvalidAlgorithmParameterException expected) {
            // Expected rejection.
        }
    }

    public static void main(String[] args) throws Exception {
        String store = "AndroidKeyStore";
        ReaderKeyCompat.validate("RSA", store, 2, RSA, DIGESTS, PADDING);
        reject("other", 2, RSA, DIGESTS, PADDING);
        reject(store, 6, RSA, DIGESTS, PADDING);
        reject(store, 2, null, DIGESTS, PADDING);
        reject(store, 2, new RSAKeyGenParameterSpec(1024, RSAKeyGenParameterSpec.F4), DIGESTS, PADDING);
        reject(store, 2, new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F0), DIGESTS, PADDING);
        reject(store, 2, RSA, new String[]{"SHA-256", "SHA-256"}, PADDING);
        reject(store, 2, RSA, DIGESTS, new String[]{"NoPadding"});
    }
}
