import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class AddLocaleProvider {
    public static void main(String[] args) throws Exception {
        AndroidManifestBlock manifest = new AndroidManifestBlock();
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            manifest.readBytes(input);
        }
        ResXmlElement application = manifest.getApplicationElement();
        // On KitKat the JIT-enabled startup trial died in dalvik-jit-code-cache.
        application.getOrCreateAndroidAttribute("vmSafeMode", 0x010102b8).setValueAsBoolean(true);
        ResXmlElement provider = application.newElement("provider");
        String providerName = "--dexposed-upper".equals(args[2]) ? "UpperLocaleProvider" : "LocaleProvider";
        if ("--dexposed-ui".equals(args[2])) providerName = "UiCompatProvider";
        if ("--dexposed-viewer".equals(args[2])) providerName = "ViewerCompatProvider";
        if ("--dexposed-room".equals(args[2])) providerName = "RoomCompatProvider";
        if ("--dexposed-key-contract".equals(args[2])) providerName = "KeyContractProvider";
        if ("--dexposed-key-request".equals(args[2])) {
            providerName = "KeyRequestProvider";
            application.getOrCreateAndroidAttribute("testOnly", 0x01010272).setValueAsBoolean(true);
            ResXmlElement probe = application.newElement("activity");
            probe.getOrCreateAndroidAttribute("name", 0x01010003)
                    .setValueAsString("me.hegelty.kitkatwrapper.KeyFailureActivity");
            probe.getOrCreateAndroidAttribute("exported", 0x01010010).setValueAsBoolean(true);
            probe.getOrCreateAndroidAttribute("permission", 0x01010006).setValueAsString("android.permission.DUMP");
        }
        if ("--dexposed-legacy".equals(args[2])) providerName = "LegacyAppCompatProvider";
        if ("--dexposed-room".equals(args[2]) || "--dexposed-legacy".equals(args[2])) {
            manifest.getManifestElement().getElement("uses-sdk")
                    .searchAttributeByResourceId(0x0101020c).setData(19);
        }
        provider.getOrCreateAndroidAttribute("name", 0x01010003)
                .setValueAsString("me.hegelty.kitkatwrapper." + providerName);
        provider.getOrCreateAndroidAttribute("authorities", 0x01010018)
                .setValueAsString("kr.co.millie.eink.kitkat.locale");
        provider.getOrCreateAndroidAttribute("exported", 0x01010010).setValueAsBoolean(false);
        manifest.refresh();
        try (OutputStream output = Files.newOutputStream(Path.of(args[1]))) {
            manifest.writeBytes(output);
        }
    }
}
