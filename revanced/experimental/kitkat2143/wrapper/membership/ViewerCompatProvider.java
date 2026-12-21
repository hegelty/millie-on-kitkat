package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.view.accessibility.AccessibilityNodeInfo;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import me.crema.millietls.ApkResourceInstaller;

/** API 19 viewer build. Its UI superclass is selected by prepare_viewer.py. */
public final class ViewerCompatProvider extends UiCompatProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader lookup) {
        ApkResourceInstaller.install(context);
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
        installed |= installIfPresent("EPUB touch", () -> KitKatDecorContent.installTouch(lookup));
        installed |= installIfPresent("EPUB model mapper", () -> EpubMapper.install(lookup, context));
        installed |= installIfPresent("KitKat default transport", () -> KitKatTransport.install(lookup));
        installed |= installIfPresent("KitKat file client", () -> KitKatTransport.installFileClient(lookup));
        installed |= installIfPresent("KitKat server worker looper", () -> KitKatTransport.installServerLooper(lookup));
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
}
