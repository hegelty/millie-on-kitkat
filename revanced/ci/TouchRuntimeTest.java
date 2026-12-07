import android.os.Build;
import me.crema.millietls.EpubTouchCompat;

/** Exercise the viewer rewrite on the device's actual Android runtime. */
public final class TouchRuntimeTest {
    private static final String PREFIX = "key:\"_onSelStart\",value:function";
    private static final String BUNDLED = "(){var t=document.createElement(\"input\");"
            + "t.setAttribute(\"type\",\"text\"),t.setAttribute(\"readonly\",\"readonly\"),"
            + "document.querySelector(\"body\").appendChild(t),t.focus(),t.blur(),t.parentNode.removeChild(t)}";
    private static final String DOWNLOADED = "(){var t=arguments.length>0&&void 0!==arguments[0]?arguments[0]:document,"
            + "e=t.createElement(\"input\");e.setAttribute(\"type\",\"text\"),e.setAttribute(\"readonly\",\"readonly\"),"
            + "t.querySelector(\"body\").appendChild(e),e.focus(),e.blur(),e.parentNode.removeChild(e)}";

    private static void expect(String source, String expected) {
        String actual = EpubTouchCompat.rewrite(source);
        if (!expected.equals(actual)) throw new AssertionError("Unexpected viewer rewrite");
    }

    public static void main(String[] args) {
        int sdk = Integer.parseInt(args[0]);
        if (Build.VERSION.SDK_INT != sdk) throw new AssertionError("Unexpected device API");
        for (String body : new String[] { BUNDLED, DOWNLOADED }) {
            String viewer = PREFIX + body;
            expect(viewer, sdk == 19 ? PREFIX + "(){}" : viewer);
            expect(body, body);
            expect(viewer + body, viewer + body);
        }
        String mixed = PREFIX + BUNDLED + DOWNLOADED;
        expect(mixed, mixed);
        expect(PREFIX + "(){}", PREFIX + "(){}");
        if (EpubTouchCompat.rewrite(null) != null) throw new AssertionError("Unexpected null rewrite");
        System.out.println("Touch checks passed on API " + sdk);
    }
}
