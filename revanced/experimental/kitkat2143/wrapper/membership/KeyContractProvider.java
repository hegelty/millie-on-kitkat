package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** Observe the original 2.14.3 injection contract and first factory failure on API 19. */
public final class KeyContractProvider extends UiCompatProvider {
    private static final String TAG = "MillieKeyContract";

    @Override protected boolean registerHooks(Context context, ClassLoader loader) {
        installIfPresent("key injection type probe", () -> inspectTypes(loader));
        installIfPresent("ViewModel factory observer", () -> observeFactory(loader));
        boolean installed = super.registerHooks(context, loader);
        installIfPresent("platform spec visibility", () -> PlatformContractProbe.inspect(context, loader));
        return installed;
    }

    private static void inspectTypes(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> key = Class.forName("kr.co.millie.core.crypto.KeyStoreAgent", false, loader);
        describeDeclarations(key);
        describeDeclarations(Class.forName(key.getName() + "$Companion", false, loader));
        Method provider = loader.loadClass("kr.co.millie.eink.di.AppModule")
                .getDeclaredMethod("provideKeyStoreAgent", Context.class);
        Log.i(TAG, "final=" + Modifier.isFinal(key.getModifiers()) + " interfaces=" + key.getInterfaces().length
                + " concreteFactoryReturn=" + (provider.getReturnType() == key));
        for (String name : new String[]{"kr.co.millie.eink.core.data.datasource.UserLocalDataSource",
                "kr.co.millie.eink.core.data.repository.user.UserRepositoryImpl"}) {
            Class<?> consumer = Class.forName(name, false, loader);
            for (Constructor<?> constructor : consumer.getDeclaredConstructors()) {
                for (Class<?> type : constructor.getParameterTypes()) {
                    if (type == key) Log.i(TAG, "Concrete constructor parameter " + name);
                }
            }
        }
    }

    // Report ABI shapes only. Looking up declarations neither reads static fields
    // nor invokes the class initializer or application methods.
    private static void describeDeclarations(Class<?> type) {
        String owner = type.getSimpleName();
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Log.i(TAG, owner + " constructor " + Modifier.toString(constructor.getModifiers())
                    + " " + Arrays.toString(constructor.getParameterTypes()));
        }
        for (Field field : type.getDeclaredFields()) {
            Log.i(TAG, owner + " field " + Modifier.toString(field.getModifiers())
                    + " " + field.getType().getName());
        }
        for (Method method : type.getDeclaredMethods()) {
            String name = method.isSynthetic() ? "<synthetic>" : method.getName();
            Log.i(TAG, owner + " method " + Modifier.toString(method.getModifiers()) + " "
                    + name + Arrays.toString(method.getParameterTypes()) + " -> " + method.getReturnType().getName());
        }
    }

    private static void observeFactory(ClassLoader loader) throws ReflectiveOperationException {
        Method create = loader.loadClass("dagger.hilt.android.internal.lifecycle.HiltViewModelFactory")
                .getDeclaredMethod("create", Class.class, loader.loadClass("androidx.lifecycle.viewmodel.CreationExtras"));
        DexposedBridge.hookMethod(create, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Throwable failure = param.getThrowable();
                if (failure == null) return;
                StackTraceElement[] frames = failure.getStackTrace();
                Log.i(TAG, failure.getClass().getName() + (frames.length == 0 ? "" : " at " + frames[0]));
            }
        });
    }
}
