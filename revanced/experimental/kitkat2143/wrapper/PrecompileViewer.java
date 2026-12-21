package me.hegelty.kitkatwrapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

/** Host only. Move the bundled inline library out of the Dalvik HTML path. */
public final class PrecompileViewer {
    private static final String ORIGINAL = "782a01c2f04992d27b11f2c2e5b124645fe5fe0654570c1ec52bde322c000ca1";

    private static String replaceOnce(String text, String from, String to) {
        int at = text.indexOf(from);
        if (at < 0 || at != text.lastIndexOf(from)) throw new IllegalStateException("Unexpected bundled EPUB initialization");
        return text.substring(0, at) + to + text.substring(at + from.length());
    }

    // The pinned reader constructs resource.links before creating the iframe.
    // Keep the original request function, the ordered allSettled results and
    // the point at which those results are consumed by the CSS parser.
    static String overlapStyles(String reader) {
        String read = "x({url:e,headers:t.options.headers})";
        String batch = "Promise.allSettled(u.map(function(e){return t._fileUrls.push(e)," + read + "}))";
        String start = "return t._initFrame()";
        String styles = "t.kitkatPrepareSpine&&t.kitkatPrepareSpine.styles";
        reader = replaceOnce(reader, start, "if(" + styles
                + ")t.kitkatPrepareSpine.styles.start(function(e){return " + read + "});" + start);
        return replaceOnce(reader, batch, "(" + styles + "&&t.kitkatPrepareSpine.styles.take(u)||" + batch + ")");
    }

    // The bundled reader schedules an independent silent update and a
    // debounced scroll callback. Leave the real scroll listener intact.
    static String coalesceOpening(String reader) {
        String delayed = "this._relocate(),setTimeout(function(){return t._relocated()},250)";
        reader = replaceOnce(reader, delayed,
                "this._relocate();var kk=t.kitkatOpeningScan,"
                + "pending=typeof kk===\"function\"&&kk.locations===t&&kk();"
                + "setTimeout(function(){if(!pending||!pending())return t._relocated()},250)");
        String end = "delete t.isPrepend,delete t.startIndex}";
        return replaceOnce(reader, end + ",250)", end
                + ",t.locations&&typeof t.locations.kitkatReady===\"function\""
                + "&&t.locations.kitkatReady.locations===t.locations&&t.locations.kitkatReady(true)?0:250)");
    }

    // The pinned reader starts its animation ticker while installing
    // the CSS plugin. On the second tick let an empty root sleep. Keep
    // the normal wake path and the periodic sleep check for all later
    // frames. A custom listener can also drive updateRoot manually.
    static String sleepIdleTicker(String reader) {
        return replaceOnce(reader, "kr=Go.frame),Go.frame>=Ei){Ei+=Br.autoSleep||120;",
                "kr=Go.frame),Go.frame===2&&Ei===30&&Br.autoSleep===120"
                + "&&!Tr._first&&!xi.length&&Go._listeners.length===1"
                + "&&Go._listeners[0]===oa.updateRoot&&Go.sleep(),"
                + "Go.frame>=Ei){Ei+=Br.autoSleep||120;");
    }

    // A busy KitKat WebView can deliver touchstart, mousedown, mouseup
    // without a touchend. The reader starts a selection immediately on
    // mousedown, even for a short tap. Keep the original down and the
    // actual release, cancelling only the matching pending long press.
    static String pairTap(String reader) {
        String start = "key:\"_onSelStart\",value:function(t){";
        String down = "this._isPressDown=!0,this._startX=r.clientX;";
        String end = "key:\"_onSelEnd\",value:function(t){";
        reader = replaceOnce(reader, start, start
                + "var kkDown=this._kkDown;this._kkDown=null;"
                + "if(kkDown&&t.type==='mousedown'&&t.button===0&&this._isPressDown&&this._isTouchStart"
                + "&&t.target===kkDown.node&&Math.abs(t.clientX-kkDown.x)<2&&Math.abs(t.clientY-kkDown.y)<2){"
                + "var kkAge=Date.now()-kkDown.time;"
                + "if(kkAge>=0&&kkAge<900){clearTimeout(this._longPressTimer);return;}}");
        reader = replaceOnce(reader, down, down
                + "if(this._isTouchStart&&t.touches&&t.touches.length===1&&this._touchType!=='stylus')"
                + "this._kkDown={node:t.target,x:r.clientX,y:r.clientY,time:Date.now()};");
        return replaceOnce(reader, end, end + "this._kkDown=null;");
    }

    // CFI indices count a pre-order walk. The bundled recursion copies
    // every child's result into a spread temporary and then into its parent.
    // Visit ignored elements in order and skip their descendants. The
    // outer call still returns a fresh array for its observer.
    static String collectCfiNodes(String reader) {
        String site = "key:\"getChildNodes\",value:function(t){";
        String original = "if(t){for(var e=[],n=t.childNodes.length,r=0;r<n;r++){var i=t.childNodes[r];"
                + "(i.nodeType!==Node.TEXT_NODE||i.nodeType===Node.TEXT_NODE&&/\\S+/g.test(i.textContent))&&e.push(i),"
                + "i.nodeType===Node.ELEMENT_NODE&&(y(i,\"epub-ignore\")||e.push.apply(e,Ot(this.getChildNodes(i))))}"
                + "return e}}";
        String single = "if(!t)return;var e=[];function read(n){"
                + "for(var r=n.childNodes,i=0,o=r.length;i<o;i++){var a=r[i],s=a.nodeType;"
                + "if(s===Node.TEXT_NODE&&!/\\S/.test(a.textContent))continue;e.push(a);"
                + "if(s===Node.ELEMENT_NODE&&!y(a,\"epub-ignore\"))read(a)}}read(t);return e}";
        return replaceOnce(reader, site + original, site + single);
    }

    // The downloaded library is already running in this document. Keep the
    // bridge in the same scope, with the same conservative polyfill selection.
    static String inlineBridge(String bridge) {
        return "(function(kkBundled2143){\n" + bridge + "\n}).call(this,false);\n";
    }

    public static void main(String[] args) throws Exception {
        Path library = Paths.get(args[0]), app = Paths.get(args[1]);
        byte[] bytes = Files.readAllBytes(library);
        StringBuilder hash = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hash.append(String.format("%02x", b));
        if (!ORIGINAL.contentEquals(hash)) throw new IllegalArgumentException("Unknown bundled EPUB reader");

        // The digest pins the entire focus helper. Only the on-device
        // rewrite of downloaded scripts needs Android's EpubTouchCompat.
        String source = new String(bytes, StandardCharsets.UTF_8);
        String reader = EpubLayoutBatch.rewriteViewer(source, 300, sample -> {
            if (!sample.startsWith("key:\"_onSelStart\"(){") || !sample.contains(".focus(),")) {
                throw new IllegalStateException("Unexpected selection helper");
            }
            return "key:\"_onSelStart\"(){}";
        });
        reader = pairTap(collectCfiNodes(reader));
        String timer = EpubLayoutBatch.TOUCH_TIMER;
        if (!reader.contains("kitkatPrepareSpine") || reader.contains(".focus(),")
                || !reader.contains(timer) || reader.indexOf(timer) != reader.lastIndexOf(timer)
                || reader.contains("kkPress")) {
            throw new IllegalStateException("Bundled EPUB adaptation failed");
        }
        // Capture the timeout per document. Do not run this library when
        // the app supplied an updated inline reader instead of the marker.
        String bridge = new String(Files.readAllBytes(app), StandardCharsets.UTF_8);
        String script = "(function(kkBundled2143){if(kkBundled2143){"
                + "(function(kkPress){delete window.__kkEpub2143;\n"
                + sleepIdleTicker(coalesceOpening(overlapStyles(reader))).replace(timer, timer.replace("300", "kkPress"))
                + "\n}).call(this,window.__kkEpub2143);}\n"
                + bridge
                + "\n}).call(this,typeof window.__kkEpub2143===\"number\");\n";
        Files.write(app, script.getBytes(StandardCharsets.UTF_8));
        if (args.length == 3) {
            Files.write(Paths.get(args[2]), inlineBridge(bridge).getBytes(StandardCharsets.UTF_8));
        }
        Files.write(library, EpubLayoutBatch.BUNDLED.getBytes(StandardCharsets.UTF_8));
    }
}
