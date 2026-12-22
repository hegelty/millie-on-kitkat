import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class MoveLauncher {
    private static final int NAME = 0x01010003;
    private static final int EXPORTED = 0x01010010;

    public static void main(String[] args) throws Exception {
        AndroidManifestBlock manifest = new AndroidManifestBlock();
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            manifest.readBytes(input);
        }
        ResXmlElement splash = manifest.getMainActivity();
        if (!"kr.co.millie.eink.SplashActivity".equals(splash.searchAttributeByResourceId(NAME).getValueAsString())) {
            throw new IllegalStateException("Unexpected launcher");
        }
        ResXmlElement oldFilter = splash.getElement("intent-filter");
        if (!"android.intent.action.MAIN".equals(oldFilter.getElement("action").searchAttributeByResourceId(NAME).getValueAsString()) ||
            !"android.intent.category.LAUNCHER".equals(oldFilter.getElement("category").searchAttributeByResourceId(NAME).getValueAsString())) {
            throw new IllegalStateException("Unexpected launcher filter");
        }
        ResXmlElement wrapper = manifest.getApplicationElement().newElement("activity");
        wrapper.getOrCreateAndroidAttribute("name", NAME).setValueAsString(args.length == 3 ? args[2] : "me.hegelty.kitkatwrapper.LaunchActivity");
        wrapper.getOrCreateAndroidAttribute("exported", EXPORTED).setValueAsBoolean(true);
        wrapper.newElement("intent-filter").merge(oldFilter);
        oldFilter.removeSelf();
        manifest.refresh();
        try (OutputStream output = Files.newOutputStream(Path.of(args[1]))) {
            manifest.writeBytes(output);
        }
    }
}
