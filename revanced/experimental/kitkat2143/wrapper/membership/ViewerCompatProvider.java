package me.hegelty.kitkatwrapper;

import android.content.Context;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodReplacement;
import me.crema.millietls.ApkResourceInstaller;

/** API 19 viewer build. Its UI superclass is selected by prepare_viewer.py. */
public final class ViewerCompatProvider extends UiCompatProvider {
    @Override protected boolean registerHooks(Context context, ClassLoader lookup) {
        ApkResourceInstaller.install(context);
        boolean installed = super.registerHooks(context, lookup);
        installed |= installIfPresent("KitKat decor content", KitKatDecorContent::install);
        installed |= installIfPresent("EPUB full screen", () -> KitKatDecorContent.installViewer(lookup));
        installed |= installIfPresent("EPUB touch", () -> KitKatDecorContent.installTouch(lookup));
        installed |= installIfPresent("EPUB model mapper", () -> EpubMapper.install(lookup, context));
        installed |= installIfPresent("KitKat default transport", () -> KitKatTransport.install(lookup));
        installed |= installIfPresent("KitKat server worker looper", () -> KitKatTransport.installServerLooper(lookup));
        installed |= installIfPresent("Room tracker", () -> RoomCompatProvider.installTracker(lookup));
        installed |= installIfPresent("Glide resource loader", () -> KitKatGlideResources.install(lookup));
        installed |= installIfPresent("Glide HTTPS", () -> KitKatGlideResources.installHttps(lookup));
        installed |= installIfPresent("Hangul fallback", () -> KitKatHangul.install(context));
        installed |= installIfPresent("AppCompat image rendering", () -> DexposedBridge.hookMethod(
                lookup.loadClass("androidx.appcompat.widget.AppCompatImageHelper")
                        .getDeclaredMethod("hasOverlappingRendering"), XC_MethodReplacement.returnConstant(true)));
        installed |= installIfPresent("AndroidKeyStore", () -> ReaderKeyCompat.install(context, lookup));
        return installed;
    }
}
