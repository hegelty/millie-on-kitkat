package me.hegelty.kitkatwrapper;

import java.lang.reflect.Method;

public final class DexposedLaunchActivity extends LaunchActivity {
    @Override protected void beforeSplash(Class<?> target) throws ReflectiveOperationException {
        Method method = LocaleHook.install(this, target);
        if (method != null) LocaleHook.verifyDirectCall(method);
    }
}
