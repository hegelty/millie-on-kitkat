package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.KeyStore;
import java.security.KeyPairGenerator;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Arrays;

/** Observe the unmodified agent and provider in a fresh API 19 install. */
public final class KeyRequestProvider extends UiCompatProvider {
    private static final String TAG = "MillieKeyRequest";

    static boolean refusedMissingEntry;

    @Override protected boolean registerHooks(Context context, ClassLoader lookup) {
        boolean installed = super.registerHooks(context, lookup);
        installed |= installIfPresent("KitKat decor content", KitKatDecorContent::install);
        installed |= installIfPresent("KitKat default transport", () -> KitKatTransport.install(lookup));
        installed |= installIfPresent("Room tracker", () -> RoomCompatProvider.installTracker(lookup));
        installed |= installIfPresent("Glide resource loader", () -> KitKatGlideResources.install(lookup));
        // In AppCompat 1.7.1 the helper's RippleDrawable veto only applies on API 21+.
        // The calling ImageView still combines this result with its superclass's decision.
        installed |= installIfPresent("AppCompat image rendering", () -> DexposedBridge.hookMethod(
                lookup.loadClass("androidx.appcompat.widget.AppCompatImageHelper")
                        .getDeclaredMethod("hasOverlappingRendering"), XC_MethodReplacement.returnConstant(true)));
        installed |= installIfPresent("key request contract", () -> observe(context, lookup));
        return installed;
    }

    private static void observe(Context context, ClassLoader lookup) throws ReflectiveOperationException {
        String name = "android.security.keystore.KeyGenParameterSpec";
        Class<?> agent = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, lookup);
        ClassLoader owner = agent.getClassLoader();
        Class<?> builder = loadAdapters(context, owner, name, name + "$Builder");
        Class<?> spec = Class.forName(name, false, owner);
        if (builder.getClassLoader() != owner || spec.getClassLoader() != owner) {
            throw new ClassNotFoundException("Unexpected key request loader");
        }
        Log.i(TAG, "request and builder defined by agent loader");
        DexposedBridge.hookMethod(builder.getDeclaredMethod("build"), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (param.hasThrowable()) return;
                Object req = param.getResult();
                Object parameters = spec.getMethod("getAlgorithmParameterSpec").invoke(req);
                boolean rsa = parameters instanceof RSAKeyGenParameterSpec;
                RSAKeyGenParameterSpec key = rsa ? (RSAKeyGenParameterSpec) parameters : null;
                String[] digests = (String[]) spec.getMethod("getDigests").invoke(req);
                String[] paddings = (String[]) spec.getMethod("getEncryptionPaddings").invoke(req);
                Log.i(TAG, "purposes=" + spec.getMethod("getPurposes").invoke(req)
                        + " rsa2048=" + (rsa && key.getKeysize() == 2048)
                        + " exponentF4=" + (rsa && RSAKeyGenParameterSpec.F4.equals(key.getPublicExponent()))
                        + " sha256And512=" + (digests.length == 2 && Arrays.asList(digests).contains("SHA-256")
                        && Arrays.asList(digests).contains("SHA-512"))
                        + " pkcs1=" + Arrays.equals(paddings, new String[]{"PKCS1Padding"}));
            }
        });
        DexposedBridge.hookMethod(KeyPairGenerator.class.getMethod("initialize", AlgorithmParameterSpec.class),
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (!spec.isInstance(param.args[0])) return;
                        KeyPairGenerator generator = (KeyPairGenerator) param.thisObject;
                        Throwable failure = param.getThrowable();
                        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
                        store.load(null);
                        String alias = (String) spec.getMethod("getKeystoreAlias").invoke(param.args[0]);
                        refusedMissingEntry = failure instanceof java.security.InvalidAlgorithmParameterException
                                && !store.containsAlias(alias);
                        Log.i(TAG, "refused absent entry=" + refusedMissingEntry);
                        Log.i(TAG, generator.getProvider().getName() + " initialize "
                                + (failure == null ? "returned" : failure.getClass().getSimpleName()));
                    }
                });
        for (Method method : agent.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!method.isSynthetic() || !Modifier.isStatic(method.getModifiers()) || types.length != 1
                    || method.getReturnType() != void.class) continue;
            if (types[0] != boolean.class && types[0] != KeyStore.Entry.class) continue;
            DexposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    Log.i(TAG, types[0] == boolean.class ? "flag assignment=" + param.args[0]
                            : "entry assignment present=" + (param.args[0] != null));
                }
            });
        }
        Method init = Class.forName(agent.getName() + "$Companion", false, owner)
                .getDeclaredMethod("init", Context.class);
        DexposedBridge.hookMethod(init, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Throwable result = param.getThrowable();
                Log.i(TAG, result == null ? "init returned" : "init threw " + result.getClass().getName());
                if (result == null) return;
                for (StackTraceElement frame : result.getStackTrace()) {
                    String type = frame.getClassName();
                    if (type.startsWith("android.security.") || type.startsWith("java.security.")
                            || type.startsWith(agent.getName())) Log.i(TAG, frame.toString());
                }
            }
        });
    }
}
