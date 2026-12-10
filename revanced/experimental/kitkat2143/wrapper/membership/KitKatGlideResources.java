package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.content.res.Resources;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Glide's pre-21 resource path retains the request theme for the data fetcher. */
final class KitKatGlideResources {
    static void install(ClassLoader loader) throws ReflectiveOperationException {
        String glide = "com.bumptech.glide.";
        Class<?> direct = loader.loadClass(glide + "load.model.DirectResourceLoader");
        Class<?> opener = loader.loadClass(direct.getName() + "$ResourceOpener");
        Class<?> options = loader.loadClass(glide + "load.Options");
        Method getOption = options.getMethod("get", loader.loadClass(glide + "load.Option"));
        Field themeOption = loader.loadClass(glide + "load.resource.drawable.ResourceDrawableDecoder")
                .getDeclaredField("THEME");
        themeOption.setAccessible(true);
        Field context = direct.getDeclaredField("context");
        Field resourceOpener = direct.getDeclaredField("resourceOpener");
        context.setAccessible(true);
        resourceOpener.setAccessible(true);
        Constructor<?> fetcher = loader.loadClass(direct.getName() + "$ResourceDataFetcher")
                .getDeclaredConstructor(Resources.Theme.class, Resources.class, opener, int.class);
        fetcher.setAccessible(true);
        Constructor<?> key = loader.loadClass(glide + "signature.ObjectKey").getConstructor(Object.class);
        Constructor<?> loadData = loader.loadClass(glide + "load.model.ModelLoader$LoadData")
                .getConstructor(loader.loadClass(glide + "load.Key"), loader.loadClass(glide + "load.data.DataFetcher"));

        Method build = direct.getDeclaredMethod("buildLoadData", Integer.class, int.class, int.class, options);
        DexposedBridge.hookMethod(build, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                Object id = param.args[0];
                Resources resources = ((Context) context.get(param.thisObject)).getResources();
                try {
                    Object theme = getOption.invoke(param.args[3], themeOption.get(null));
                    Object source = fetcher.newInstance(theme, resources, resourceOpener.get(param.thisObject), id);
                    return loadData.newInstance(key.newInstance(id), source);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        });
    }
}
