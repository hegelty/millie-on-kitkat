import android.R;
import com.reandroid.arsc.chunk.xml.ResXmlAttribute;
import com.reandroid.arsc.chunk.xml.ResXmlDocument;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import com.reandroid.arsc.value.ValueType;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/** Set the KitKat input defaults at inflation time, before any activity callbacks. */
public final class LoginLayout {
    private static void value(ResXmlElement view, String name, int id, ValueType type, int data) {
        ResXmlAttribute attr = view.getOrCreateAndroidAttribute(name, id);
        attr.setValueType(type);
        attr.setData(data);
    }

    private static void editor(ResXmlElement field, int expectedType) {
        if (!"EditText".equals(field.getName())
                || field.searchAttributeByResourceId(R.attr.inputType).getData() != expectedType) {
            throw new IllegalArgumentException("Unexpected login editor");
        }
        field.getOrCreateAndroidAttribute("focusable", R.attr.focusable).setValueAsBoolean(true);
        field.getOrCreateAndroidAttribute("focusableInTouchMode", R.attr.focusableInTouchMode).setValueAsBoolean(true);
        field.getOrCreateAndroidAttribute("clickable", R.attr.clickable).setValueAsBoolean(true);
        field.getOrCreateAndroidAttribute("cursorVisible", R.attr.cursorVisible).setValueAsBoolean(true);
        value(field, "background", R.attr.background, ValueType.REFERENCE, R.drawable.edit_text);
        value(field, "textColor", R.attr.textColor, ValueType.COLOR_ARGB8, 0xff000000);
        value(field, "textColorHint", R.attr.textColorHint, ValueType.COLOR_ARGB8, 0xff505050);
    }

    public static void main(String[] args) throws Exception {
        ResXmlDocument layout = new ResXmlDocument();
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            layout.readBytes(input);
        }
        ResXmlElement root = layout.getDocumentElement();
        value(root, "background", R.attr.background, ValueType.COLOR_ARGB8, 0xffffffff);
        Set<Integer> required = new HashSet<>(Set.of(
                0x7f09017b, 0x7f0902cd, 0x7f0902ce, 0x7f0900b8, 0x7f0900b9, 0x7f09017a));
        Iterator<?> children = root.getElements();
        while (children.hasNext()) {
            ResXmlElement view = (ResXmlElement) children.next();
            ResXmlAttribute id = view.searchAttributeByResourceId(R.attr.id);
            if (id == null || !required.remove(id.getData())) continue;
            switch (id.getData()) {
                case 0x7f0902cd: // Identifier
                    editor(view, 0x61);
                    // Fall through to use the same 12dp gap as the logo.
                case 0x7f09017b:
                    value(view, "layout_marginTop", R.attr.layout_marginTop, ValueType.DIMENSION, (12 << 8) | 1);
                    break;
                case 0x7f0902ce: // Password
                    editor(view, 0x81);
                    break;
                case 0x7f0900b8: // Submit
                    value(view, "background", R.attr.background, ValueType.COLOR_ARGB8, 0xff101010);
                    value(view, "textColor", R.attr.textColor, ValueType.COLOR_ARGB8, 0xffffffff);
                    break;
                case 0x7f0900b9: // Guide and footer can overlap the editors on small displays.
                case 0x7f09017a:
                    value(view, "visibility", R.attr.visibility, ValueType.DEC, 2);
                    break;
            }
        }
        if (!required.isEmpty()) throw new IllegalArgumentException("Missing login views " + required);
        layout.refresh();
        try (OutputStream output = Files.newOutputStream(Path.of(args[1]))) {
            layout.writeBytes(output);
        }
    }
}
