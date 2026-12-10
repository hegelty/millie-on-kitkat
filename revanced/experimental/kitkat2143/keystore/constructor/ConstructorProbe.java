package me.hegelty.fixtures.keystore;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.security.InvalidKeyException;
import java.security.KeyStore;

public final class ConstructorProbe extends Instrumentation {
    private static final String ALIAS = FixtureAgent.Companion.ALIAS;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static class Calls extends XC_MethodHook {
        int entered;
        int returned;
        int rejected;
        Object receiver;
        Throwable lastFailure;

        @Override protected void beforeHookedMethod(MethodHookParam param) {
            entered++;
            receiver = param.thisObject;
        }

        @Override protected void afterHookedMethod(MethodHookParam param) {
            if (param.hasThrowable()) {
                rejected++;
                lastFailure = param.getThrowable();
            } else {
                returned++;
            }
        }
    }

    private void runChecks(Bundle out) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        require(!store.containsAlias(ALIAS), "Expected fresh fixture alias");
        require(DexposedBridge.canDexposed(getTargetContext()), "Dalvik bridge unavailable");
        Calls constructor = new Calls();
        Calls companion = new Calls();
        Calls policy = new Calls();
        DexposedBridge.hookMethod(FixtureAgent.class.getDeclaredConstructor(Context.class),
                constructor);
        DexposedBridge.hookMethod(FixtureAgent.Companion.class.getDeclaredMethod(
                "onConstruction", Context.class), companion);
        DexposedBridge.hookMethod(LazyKeyAgent.class.getDeclaredMethod("checkedEntry", boolean.class), policy);

        Context context = getTargetContext();
        try {
            new FixtureAgent(context);
            throw new IllegalStateException("Eager construction unexpectedly returned");
        } catch (InvalidKeyException expected) {
            require(policy.lastFailure == expected && companion.lastFailure == expected
                    && constructor.lastFailure == expected, "Original eager exception lost");
        }

        require(FixtureAgent.Companion.application == null, "Eager failure published constructor state");
        FixtureAgent.Companion.eagerControl = false;
        FixtureAgent agent = new FixtureAgent(context);
        require(agent.getClass() == FixtureAgent.class && agent == constructor.receiver
                && FixtureAgent.Companion.application == context.getApplicationContext(), "Receiver or required constructor state lost");
        require(companion.receiver == FixtureAgent.Companion, "Companion identity changed");
        FixtureAgent other = new FixtureAgent(context);
        require(other != agent && other == constructor.receiver
                && FixtureAgent.Companion.application == context.getApplicationContext(), "Second receiver lost state");
        require(constructor.entered == 3 && constructor.returned == 2 && constructor.rejected == 1,
                "Unexpected constructor callbacks");
        require(companion.entered == 3 && companion.returned == 2 && companion.rejected == 1,
                "Unexpected companion callbacks");
        require(policy.entered == 1 && !store.containsAlias(ALIAS), "Deferred construction touched the key");
        try {
            agent.encrypt(new byte[]{1});
            throw new IllegalStateException("Encryption unexpectedly returned");
        } catch (InvalidKeyException expected) {
            require(policy.lastFailure == expected, "Encryption lost the original rejection");
        }
        try {
            other.decrypt(new byte[256]);
            throw new IllegalStateException("Decryption unexpectedly returned");
        } catch (InvalidKeyException expected) {
            require(policy.lastFailure == expected, "Decryption lost the original rejection");
        }
        require(policy.entered == 3 && policy.rejected == 3 && policy.returned == 0
                && !store.containsAlias(ALIAS), "Policy failure created a key or returned an entry");
        out.putString("verified", "constructor=3 companion=3 policy-rejections=3 alias=absent");
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            runChecks(out);
            finish(Activity.RESULT_OK, out);
        } catch (Exception | LinkageError failure) {
            out.putString("failure", failure.toString());
            finish(Activity.RESULT_CANCELED, out);
        }
    }
}
