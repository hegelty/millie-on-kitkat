package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import me.crema.millietls.ApkResourceInstaller;

/** API 19 viewer build. Its UI superclass is selected by prepare_viewer.py. */
public final class ViewerCompatProvider extends UiCompatProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader lookup) {
        if (Build.VERSION.SDK_INT != 19 || !ViewerResources.install(context, lookup)) {
            ApkResourceInstaller.install(context);
        }
        boolean installed = super.registerHooks(context, lookup);
        installed |= installIfPresent("Glide descriptor", () -> KitKatCalls.rewind(lookup));
        installed |= installIfPresent("KitKat insets builder", () -> KitKatWidgets.installInsets(lookup));
        installed |= installIfPresent("Core 1.13 KitKat widgets", () -> KitKatWidgets.install(context, lookup, adapters));
        installed |= installIfPresent("KitKat activity options", () -> KitKatWidgets.installOptions(lookup));
        installed |= installIfPresent("KitKat notification options", () -> KitKatWidgets.installNotifications(lookup));
        installed |= installIfPresent("KitKat language tags", () -> KitKatWidgets.installLocales(lookup));
        installed |= installIfPresent("KitKat scrolling", () -> KitKatWidgets.installScroll(lookup));
        installed |= installIfPresent("KitKat menus", () -> KitKatWidgets.installPopup(lookup));
        installed |= installIfPresent("KitKat progress and text", () -> KitKatWidgets.installMeasurement(lookup));
        installed |= installIfPresent("KitKat attributes", () -> KitKatWidgets.installAttributes(lookup));
        installed |= installIfPresent("KitKat platform defaults", () -> KitKatWidgets.installPlatformDefaults(lookup));
        installed |= installIfPresent("KitKat SQLite path", () -> KitKatWidgets.installDatabaseDirectory(lookup));
        installed |= installIfPresent("KitKat accessibility metadata", () -> KitKatWidgets.installAccessibility(lookup));
        installed |= installIfPresent("KitKat resource inflation", () -> KitKatCalls.resources(lookup));
        installed |= installIfPresent("KitKat text", () -> KitKatCalls.text(lookup));
        installed |= installIfPresent("KitKat metrics", () -> KitKatCalls.metrics(lookup));
        installed |= installIfPresent("KitKat native libraries", () -> KitKatCalls.libraries(lookup));
        installed |= installIfPresent("KitKat spinner", () -> KitKatCalls.spinner(lookup));
        installed |= installIfPresent("KitKat Glide themes", () -> KitKatCalls.themes(lookup));
        installed |= installIfPresent("KitKat font files", () -> KitKatCalls.fonts(lookup));
        installed |= installIfPresent("KitKat Glide decoders", () -> KitKatCalls.decoders(lookup));
        installed |= installIfPresent("KitKat layout helpers", () -> KitKatCalls.layouts(lookup));
        installed |= installIfPresent("KitKat viewer magnifier", () -> KitKatCalls.magnifier(lookup));
        installed |= installIfPresent("KitKat support utilities", () -> KitKatCalls.support(lookup));
        installed |= installIfPresent("KitKat VP9 capabilities", () -> KitKatCalls.codec(lookup));
        installed |= installIfPresent("KitKat HTTP policy", () -> KitKatCalls.networkPolicy(lookup));
        installed |= installIfPresent("KitKat network label", () -> KitKatCalls.networkLabel(context, lookup));
        installed |= installIfPresent("Certificate error display", () -> KitKatWidgets.installErrors(lookup));
        installed |= installIfPresent("AboutLibraries widgets", () -> adapters.load(context, lookup,
                "com.google.android.material.card.MaterialCardView",
                "com.google.android.material.button.MaterialButton"));
        installed |= installIfPresent("Collection info", () -> installCollection(lookup, false));
        installed |= installIfPresent("Collection item info", () -> installCollection(lookup, true));
        installed |= installIfPresent("KitKat decor content", KitKatDecorContent::install);
        installed |= installIfPresent("EPUB full screen", () -> KitKatDecorContent.installViewer(lookup));
        installed |= installIfPresent("EPUB touch", () -> KitKatDecorContent.installTouch(lookup, true));
        installed |= installIfPresent("EPUB model mapper", () -> EpubMapper.install(lookup, context));
        installed |= installIfPresent("KitKat default transport", () -> KitKatTransport.install(lookup));
        installed |= installIfPresent("KitKat file client", () -> KitKatTransport.installFileClient(lookup));
        installed |= installIfPresent("KitKat server worker looper", () -> KitKatTransport.installServerLooper(lookup, true));
        installed |= installIfPresent("KitKat local encoding", () -> KitKatTransport.installLocalEncoding(lookup));
        installed |= installIfPresent("Room tracker", () -> RoomCompatProvider.installTracker(lookup));
        installed |= installIfPresent("Glide resource loader", () -> KitKatGlideResources.install(lookup));
        installed |= installIfPresent("Glide HTTPS", () -> KitKatGlideResources.installHttps(lookup));
        installed |= installIfPresent("Hangul fallback", () -> KitKatHangul.install(context));
        installed |= installIfPresent("AppCompat image rendering", () -> DexposedBridge.hookMethod(
                lookup.loadClass("androidx.appcompat.widget.AppCompatImageHelper")
                        .getDeclaredMethod("hasOverlappingRendering"), XC_MethodReplacement.returnConstant(true)));
        installed |= installIfPresent("AndroidKeyStore", () -> ReaderKeyCompat.install(context, lookup, adapters));
        return installed;
    }

    // API 19 has collection metadata, but the overloads accepting a selection
    // mode or an item's selected flag were added later. Keep the actual grid.
    private static void installCollection(ClassLoader loader, boolean item) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass("androidx.core.view.accessibility.AccessibilityNodeInfoCompat$"
                + (item ? "CollectionItemInfoCompat" : "CollectionInfoCompat"));
        Method obtain = item
                ? type.getDeclaredMethod("obtain", int.class, int.class, int.class, int.class, boolean.class, boolean.class)
                : type.getDeclaredMethod("obtain", int.class, int.class, boolean.class, int.class);
        Constructor<?> wrapper = type.getDeclaredConstructor(Object.class);
        wrapper.setAccessible(true);
        DexposedBridge.hookMethod(obtain, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                Object[] a = param.args;
                Object info = item ? AccessibilityNodeInfo.CollectionItemInfo.obtain(
                        (Integer) a[0], (Integer) a[1], (Integer) a[2], (Integer) a[3], (Boolean) a[4])
                        : AccessibilityNodeInfo.CollectionInfo.obtain((Integer) a[0], (Integer) a[1], (Boolean) a[2]);
                return wrapper.newInstance(info);
            }
        });
    }

    // In this viewer APK all classes are in DEX. Use the same jar: URL cache
    // for both entry lookup and stream opening, without a URLClassLoader index.
    static final class ViewerResources extends ClassLoader {
        private static final String TAG = "MillieResources";
        private static final String BUILTINS = "kotlin/kotlin.kotlin_builtins";
        private final URL archive;

        ViewerResources(File apk, ClassLoader parent) throws IOException {
            super(parent);
            archive = new URL("jar:" + apk.toURI().toASCIIString() + "!/");
            if (!archive.openConnection().getUseCaches()) throw new IOException("JAR cache disabled");
        }

        static boolean install(Context context, ClassLoader lookup) {
            try {
                ClassLoader base = lookup.getParent();
                if (base == null || Class.forName("kotlin.Unit", false,
                        context.getClassLoader()).getClassLoader() != lookup) return false;
                if (hasBuiltIns(lookup)) return true;
                ViewerResources resources = new ViewerResources(
                        new File(context.getApplicationInfo().sourceDir), base);
                if (!hasBuiltIns(resources)) return false;

                // Preserve the eager checks on both sides of the existing bridge.
                Field parent = ClassLoader.class.getDeclaredField("parent");
                parent.setAccessible(true);
                parent.set(lookup, resources);
                boolean visible = false;
                try {
                    visible = hasBuiltIns(lookup);
                } finally {
                    if (!visible) parent.set(lookup, base);
                }
                if (visible) Log.i(TAG, "APK resources visible via jar URL");
                return visible;
            } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError failure) {
                Log.w(TAG, "Using the shared APK resource installer");
                return false;
            }
        }

        private static boolean hasBuiltIns(ClassLoader loader) throws IOException {
            try (InputStream in = loader.getResourceAsStream(BUILTINS)) {
                return in != null;
            }
        }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> type = getParent().loadClass(name);
            if (resolve) resolveClass(type);
            return type;
        }

        @Override protected URL findResource(String name) {
            try {
                // The URL handler owns cached files. Defaults may change
                // after installation, so release an uncached handle here.
                JarURLConnection jar = (JarURLConnection) archive.openConnection();
                JarFile file = jar.getJarFile();
                JarEntry entry;
                try {
                    entry = file.getJarEntry(name);
                } finally {
                    if (!jar.getUseCaches()) file.close();
                }
                if (entry == null) return null;
                // KitKat treats the entry name literally. Keep Unicode like URLClassLoader.
                String path = new URI(null, null, "/" + entry.getName(), null).getRawPath();
                return new URL(archive.toExternalForm() + path.substring(1));
            } catch (IOException | URISyntaxException missing) {
                return null;
            }
        }

        @Override protected Enumeration<URL> findResources(String name) {
            URL resource = findResource(name);
            return Collections.enumeration(resource == null
                    ? Collections.<URL>emptyList() : Collections.singletonList(resource));
        }
    }
}
