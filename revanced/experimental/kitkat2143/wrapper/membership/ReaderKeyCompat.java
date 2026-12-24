package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.security.KeyPairGeneratorSpec;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.math.BigInteger;
import java.security.InvalidAlgorithmParameterException;
import java.security.KeyPairGenerator;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Arrays;
import java.util.Calendar;
import javax.security.auth.x500.X500Principal;

/** API 19 experimental reader only. No key material or account data is inspected. */
final class ReaderKeyCompat {
    static void install(Context context, ClassLoader lookup, KitKatAdapters adapters)
            throws ReflectiveOperationException {
        String name = "android.security.keystore.KeyGenParameterSpec";
        ClassLoader owner = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, lookup)
                .getClassLoader();
        Class<?> builder = adapters.load(context, owner, name, name + "$Builder");
        Class<?> spec = Class.forName(name, false, owner);
        if (builder.getClassLoader() != owner || spec.getClassLoader() != owner)
            throw new ClassNotFoundException("Unexpected key request loader");

        DexposedBridge.hookMethod(KeyPairGenerator.class.getMethod("initialize", AlgorithmParameterSpec.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Object request = param.args[0];
                        if (!spec.isInstance(request)) return;
                        try {
                            KeyPairGenerator generator = (KeyPairGenerator) param.thisObject;
                            validate(generator.getAlgorithm(), generator.getProvider().getName(),
                                    (Integer) spec.getMethod("getPurposes").invoke(request),
                                    spec.getMethod("getAlgorithmParameterSpec").invoke(request),
                                    (String[]) spec.getMethod("getDigests").invoke(request),
                                    (String[]) spec.getMethod("getEncryptionPaddings").invoke(request));
                            String alias = (String) spec.getMethod("getKeystoreAlias").invoke(request);
                            Calendar start = Calendar.getInstance();
                            Calendar end = (Calendar) start.clone();
                            end.add(Calendar.YEAR, 25);
                            // Let the original initialize call run and propagate provider errors.
                            param.args[0] = new KeyPairGeneratorSpec.Builder(context)
                                    .setAlias(alias).setKeyType("RSA").setKeySize(2048)
                                    .setSubject(new X500Principal("CN=Millie KitKat key"))
                                    .setSerialNumber(BigInteger.ONE)
                                    .setStartDate(start.getTime()).setEndDate(end.getTime()).build();
                        } catch (ReflectiveOperationException | RuntimeException | java.security.GeneralSecurityException e) {
                            param.setThrowable(new InvalidAlgorithmParameterException("Unsupported KitKat key request", e));
                        }
                    }
                });
    }

    // These checks identify the one tested request. KitKat cannot enforce its use restrictions.
    static void validate(String algorithm, String provider, int purposes, Object parameters,
                         String[] digests, String[] paddings) throws InvalidAlgorithmParameterException {
        if (!"RSA".equalsIgnoreCase(algorithm) || !"AndroidKeyStore".equals(provider) || purposes != 2
                || !(parameters instanceof RSAKeyGenParameterSpec)
                || ((RSAKeyGenParameterSpec) parameters).getKeysize() != 2048
                || !RSAKeyGenParameterSpec.F4.equals(((RSAKeyGenParameterSpec) parameters).getPublicExponent())
                || digests == null || digests.length != 2 || !Arrays.asList(digests).contains("SHA-256")
                || !Arrays.asList(digests).contains("SHA-512")
                || !Arrays.equals(paddings, new String[]{"PKCS1Padding"}))
            throw new InvalidAlgorithmParameterException("Unexpected key policy");
    }
}
