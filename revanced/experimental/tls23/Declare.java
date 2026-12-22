import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import com.reandroid.arsc.value.ValueType;
import java.nio.file.*;
import java.io.*;

public final class Declare {
    public static void main(String[] args) throws Exception {
        AndroidManifestBlock xml = new AndroidManifestBlock();
        try (InputStream in = Files.newInputStream(Path.of(args[0]))) { xml.readBytes(in); }
        ResXmlElement provider = xml.getApplicationElement().newElement("provider");
        provider.getOrCreateAndroidAttribute("name", 0x01010003).setValueAsString("me.hegelty.kitkattls.TlsProvider");
        provider.getOrCreateAndroidAttribute("exported", 0x01010010).setValueAsBoolean(false);
        provider.getOrCreateAndroidAttribute("authorities", 0x01010018).setValueAsString("kr.co.millie.eink.kitkattls23");
        // Android starts higher ordered providers first within the same process.
        var order = provider.getOrCreateAndroidAttribute("initOrder", 0x0101001a);
        order.setValueType(ValueType.DEC);
        order.setData(100);
        xml.refresh();
        try (OutputStream out = Files.newOutputStream(Path.of(args[1]))) { xml.writeBytes(out); }
    }
}
