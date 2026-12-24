package me.hegelty.kitkatwrapper;

public final class EpubLayoutBatchTest {
    private static void inlineTicker(String document, String base, EpubLayoutBatch.TouchRewrite touch,
                                     boolean emit) {
        String setup = "var xr,Br={autoSleep:120,force3D:'auto'},xi=[],Ei=30,ji=function(){(x._lazy=0)},"
                + "Bi=function(t,e,n,r){xi.length&&!xr&&ji(),t.render(e,n,r)};";
        String root = "oa.updateRoot=function(t){if(Tr._ts&&(Bi(Tr,to(t,Tr)),kr=Go.frame),"
                + "Go.frame>=Ei){Ei+=Br.autoSleep||120;var e=Tr._first;"
                + "if((!e||!e._ts)&&Br.autoSleep&&Go._listeners.length<2){"
                + "for(;e&&!e._ts;)e=e._next;e||Go.sleep()}}};";
        String reader = setup + root + "Go.add(oa.updateRoot),start();";
        String guard = EpubLayoutBatch.idleTick("Go", "Ei", "Br", "Tr", "xi", "kkTickRoot");
        String input = document.replace("<script>", "<script>" + reader);
        String normal = EpubLayoutBatch.rewriteViewer(document, 300, touch, base);
        String patched = reader.replace("updateRoot=function(", "updateRoot=function kkTickRoot(")
                .replace("Go.frame>=", guard + "Go.frame>=");
        String output = EpubLayoutBatch.rewriteViewer(input, 300, touch, base);
        if (!output.equals(normal.replace("<script>", "<script>" + patched))
                || EpubLayoutBatch.rewriteViewer(output, 300, touch, base) != output) {
            throw new AssertionError("inline ticker");
        }
        String renamed = input.replace(",Bi=function", ",xf=function(e){return e},Bi=function")
                .replace("Go", "$t").replace("Br", "C").replace("oa", "rA")
                .replace("xi", "q1").replace("Ei", "E2").replace("Tr", "Rt");
        String renamedGuard = EpubLayoutBatch.idleTick("$t", "E2", "C", "Rt", "q1", "kkTickRoot");
        String result = EpubLayoutBatch.rewriteViewer(renamed, 300, touch, base);
        if (!result.contains(renamedGuard)) {
            throw new AssertionError("renamed ticker");
        }
        if (emit) {
            for (String html : new String[]{renamed, result}) {
                int start = html.indexOf("var xr,");
                System.out.println(html.substring(start, html.indexOf("start();", start) + "start();".length()));
            }
        }
        for (String variant : new String[] {reader + root, setup + reader, reader + "Go.add(oa.updateRoot)",
                reader.replace("Br={", "Dr={"), reader.replace("Bi=function", "Xi=function"),
                reader.replace("Go.add", "Xo.add"), reader.replace("oa.updateRoot)", "oa.tick)"),
                reader.replace("xi=[]", "zi=[]"), reader.replace("xi.length", "zi.length"),
                reader.replace("Ei=30", "Ei=60"), reader.replace("Go.sleep()", "Go.pause()"),
                reader.replace("xi=[]", "axi=[]"), reader.replace("xi", "e"),
                reader.replace("xi", "t"),
                reader.replace(",Bi=", ",Bi=function(t,e,n,r){xi.length&&!xr&&ji(),t.render(e)},Bi=")}) {
            String changed = input.replace(reader, variant);
            String expected = normal.replace("<script>", "<script>" + variant);
            if (!EpubLayoutBatch.rewriteViewer(changed, 300, touch, base).equals(expected)) {
                throw new AssertionError("unknown ticker");
            }
        }
        for (String url : new String[] {null, "https://example.org/", base + "other/"}) {
            if (EpubLayoutBatch.rewriteViewer(input, 300, touch, url).contains(guard)) {
                throw new AssertionError("non-local ticker");
            }
        }
    }

    private static void combinedRewrite(boolean emit) {
        String anchor = "key:\"_onSelStart\"";
        String focus = "(){x.focus(),x.blur()}";
        String timer = "this._isTouchStart?this._longPressTimer=setTimeout(i.bind(this),300):i()";
        String batch = "(i=this.spine.items.slice()),n=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String bounded = batch.replace(",5)", ",1)");
        EpubLayoutBatch.TouchRewrite touch = s -> {
            if (!s.contains(anchor) || !s.contains(focus) || s.indexOf(focus) != s.lastIndexOf(focus)) return s;
            return s.replace(focus, "(){}");
        };
        String reader = anchor + timer + focus + batch;
        String inline = "<script>" + EpubLayoutBatch.BUNDLED + "</script>";
        String html = "<body>" + inline + "\n<script src=\"./app_eink.js\"></script></body>";
        String base = "file:///android_asset/epubViewer/dist/";
        String tag = "<script src=\"./app_eink.js\"></script>";
        String document = "<!DOCTYPE html>\n<html><body><script>var fragment='<base>';"
                + new String(new char[2050]).replace('\0', ' ')
                + "key:\"_appendContents\",value:function(){};" + reader.replace(anchor, anchor + ",value:")
                + "</script>\n" + tag + "\n</body>\n</html>";
        inlineTicker(document, base, touch, emit);
        for (int wait : new int[] {200, 300, 500, 1250}) {
            String marker = html.replace("=300;", "=" + Math.max(wait, 300) + ";");
            if (!marker.equals(EpubLayoutBatch.rewriteViewer(html, wait, touch))
                    || EpubLayoutBatch.rewriteViewer(marker, wait, touch) != marker) {
                throw new AssertionError("bundled reader timeout");
            }
            String press = timer.replace("300", String.valueOf(Math.max(wait, 300)));
            String expected = anchor + press + "(){}" + bounded;
            String full = document.replace(timer, press).replace(focus, "(){}").replace(batch, bounded);
            String direct = full.replace("app_eink.js", "app_eink_inline.js");
            if (!direct.equals(EpubLayoutBatch.rewriteViewer(document, wait, touch, base))
                    || EpubLayoutBatch.rewriteViewer(direct, wait, touch, base) != direct
                    || !marker.equals(EpubLayoutBatch.rewriteViewer(html, wait, touch, base))) {
                throw new AssertionError("local inline bridge");
            }
            for (String url : new String[]{null, "", "https://example.org/", base + "other/"}) {
                if (!full.equals(EpubLayoutBatch.rewriteViewer(document, wait, touch, url))) {
                    throw new AssertionError("unexpected script base");
                }
            }
            for (String ambiguous : new String[]{document.replace(tag, tag + tag),
                    document.replace(focus, focus + focus), document.replace(anchor, "window.__kkEpub2143=500;" + anchor),
                    document.replace(anchor, "/*" + anchor + "*/other"),
                    document.replace(anchor, anchor + ",value:" + anchor),
                    document.replace("_appendContents", "_another"), document.replace("this.spine", "other.spine"),
                    document.replace(anchor, "</ScRiPt><base href=\"other/\"><script defer>" + anchor),
                    document.replace("<body>", "<body><base href=\"other/\">"),
                    document.replace("<body>", "<body><BASE href=\"other/\">"),
                    document.replace("<body>", "<body><script src=\"other.js\"></script>"),
                    document.replace(anchor, "</script>" + anchor),
                    document.replace(tag, "<script></script>" + tag), document.replace(tag, "unknown" + tag),
                    document.replace("</body>", "<div></div></body>"), document.replace(focus, "(){other()}"),
                    document.replace("<script>", "<!--"), document.replace("</script>", ""),
                    document.replace(tag, "<script src=\"./other.js\"></script>")}) {
                if (!EpubLayoutBatch.rewriteViewer(ambiguous, wait, touch).equals(
                        EpubLayoutBatch.rewriteViewer(ambiguous, wait, touch, base))) {
                    throw new AssertionError("ambiguous document");
                }
            }
            String actual = EpubLayoutBatch.rewriteViewer(reader, wait, sample -> {
                if (!sample.equals(anchor + focus)) throw new AssertionError("copied the whole viewer");
                return touch.apply(sample);
            });
            if (!expected.equals(actual) || EpubLayoutBatch.rewriteViewer(actual, wait, touch) != actual) {
                throw new AssertionError("combined viewer");
            }
            String other = "other.focus(),";
            if (!(other + expected).equals(EpubLayoutBatch.rewriteViewer(other + reader, wait, touch))
                    || !(anchor + timer + "(){}" + bounded + timer).equals(
                            EpubLayoutBatch.rewriteViewer(reader + timer, wait, touch))
                    || !(anchor + "(){}" + press).equals(
                            EpubLayoutBatch.rewriteViewer(anchor + focus + timer, wait, touch))) {
                throw new AssertionError("ambiguous or missing viewer markers");
            }
        }
        for (String s : new String[]{null, "", inline + inline, inline + anchor, html.replace("2143", "2144"),
                EpubLayoutBatch.BUNDLED, reader + focus, timer + focus + batch, anchor + batch,
                reader.replace("x.blur()", "y.blur()"), anchor + "(){x.focus(),"}) {
            if (EpubLayoutBatch.rewriteViewer(s, 500, touch) != s) throw new AssertionError("unknown viewer");
        }
    }

    private static void pathSegments(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String staged = EpubLayoutBatch.rewrite(spine);
        for (String id : new String[]{"e", "$", "_"}) {
            String arg = "arguments[" + id + "]";
            String concat = "t=t.concat(" + arg + ".split(\"/\"))";
            String join = "function join(){for(var t=[]," + id + "=0,n=arguments.length;" + id + "<n;" + id
                    + "++)" + concat + ";var r=[];for(" + id + "=0,n=t.length;" + id + "<n;" + id
                    + "++){var i=t[" + id + "];i&&\".\"!==i&&(\"..\"===i?r.pop():r.push(i))}"
                    + "return\"\"===t[0]&&r.unshift(\"\"),(r.join(\"/\")||(r.length?\"/\":\".\")).replace(\":/\",\"://\")}";
            String loop = "if(typeof " + arg + "===\"string\"){var kkParts=" + arg + ".split(\"/\");"
                    + "for(var kkI=0;kkI<kkParts.length;kkI++)t.push(kkParts[kkI])}else " + concat;
            String actual = EpubLayoutBatch.rewrite(join + spine);
            if (!actual.equals(join.replace(concat, loop) + staged) || EpubLayoutBatch.rewrite(actual) != actual) {
                throw new AssertionError("path join");
            }
            if (printFixture && "e".equals(id)) {
                System.out.println(join);
                System.out.println(actual.substring(0, actual.length() - staged.length()));
            }
            for (String other : new String[]{join + join, join.replace("t=[]", "t=[1]"),
                    join.replace("t=t.concat", "t=x.concat"), join.replace("t[0]", "t[1]"),
                    join.replace("r.pop()", "z.pop()"), join.replace(".split(\"/\")", ".split(\"-\")"),
                    join.replace("r.join", "t.join"), join.replace("r.push(i)", "r.push(i),later()")}) {
                if (!EpubLayoutBatch.rewrite(other + spine).equals(other + staged)) {
                    throw new AssertionError("unknown path function");
                }
            }
        }
    }

    private static void families(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String staged = EpubLayoutBatch.rewrite(spine);
        String prefix = "key:\"_initScopedStyle\",value:";
        String suffix = "},{key:\"next\"";
        for (String id : new String[]{"n", "$", "_set"}) {
            String fn = "function(){var t=this,o=this.options.defaultFontScale," + id + "=new Set,l=0;"
                    + "this.rules.forEach(function(d){if(d&&(d.split(\",\").forEach(function(t){return "
                    + id + ".add(t.trim())}),t.resource.families=function(v){return function(q){"
                    + "if(Array.isArray(q))return fn(q)}(v)||function(z){if(\"undefined\"!=typeof Symbol&&"
                    + "null!=z[Symbol.iterator]||null!=z[\"@@iterator\"])return Array.from(z)}(v)"
                    + "||other(v)||function(){throw new TypeError(\"not iterable\")}()}(" + id
                    + ")),!t.layout.isFixed)l++});return l}";
            String source = prefix + fn + suffix;
            String result = EpubLayoutBatch.rewrite(source + spine);
            if (!result.endsWith(suffix + staged) || result.contains("Array.from(z)")
                    || EpubLayoutBatch.rewrite(result) != result) throw new AssertionError("family copy");
            if (printFixture && id.equals("n")) {
                System.out.println(fn);
                System.out.println(result.substring(prefix.length(), result.length() - suffix.length() - staged.length()));
            }
            for (String other : new String[]{source + source, source.replace("new Set", "new Map"),
                    source.replace("_initScopedStyle", "setup"), source.replace(".trim()", ".toUpperCase()"),
                    source.replace(".add(t", ".add(x"), source.replace("t.resource.", "k.resource."),
                    source.replace("Array.from(z)", "Array.from(z).reverse()"),
                    source.replace("Array.from(z)", "Array.from(v)"),
                    source.replace("}(" + id + ")),!", "}(a)),!"), source.replace(".families=", ".fonts="),
                    source.replace("this.rules.", "},{key:\"other\",value:this.rules.")}) {
                if (!EpubLayoutBatch.rewrite(other + spine).equals(other + staged))
                    throw new AssertionError("unrecognized family conversion");
            }
        }
    }

    private static void locationDelay(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String staged = EpubLayoutBatch.rewrite(spine);
        String prefix = "key:\"_scheduleRelocated\",value:";
        String suffix = "},{key:\"other\"";
        String earlier = "Math.min(null!==(i=this._updateDeadline)&&void 0!==i?i:1/0,"
                + "null!==(j=this._scrollDeadline)&&void 0!==j?j:1/0)";
        String schedule = "function(scroll,event){var i,j;event&&(this._pendingEvent=event);"
                + "var a,b,old=" + earlier + ",end=Date.now()+250;return scroll?this._scrollDeadline=end:"
                + "null!==(a=this._updateDeadline)&&void 0!==a||(this._updateDeadline="
                + "Math.min(null!==(b=this._scrollDeadline)&&void 0!==b?b:end,end)),"
                + "null!==this.timeoutId&&old===" + earlier + "||this._armRelocated(),this.pendingRelocated}";
        String source = prefix + schedule + suffix;
        String changed = EpubLayoutBatch.rewrite(source + spine);
        if (!changed.contains("scroll===false") || !changed.contains("this.kitkatReady()?0:250")
                || !changed.endsWith(suffix + staged) || EpubLayoutBatch.rewrite(changed) != changed) {
            throw new AssertionError("location update delay");
        }
        if (printFixture) {
            System.out.println(schedule);
            System.out.println(changed.substring(prefix.length(), changed.length() - suffix.length() - staged.length()));
        }
        for (String other : new String[]{source + source, source + source + source, source.replace("250", "350"),
                source.replace("return scroll?", "return event?"), source.replace("=end:", "=other:"),
                source.replace("_pendingEvent", "another"), source.replace("_armRelocated", "_move"),
                source.replace("_scrollDeadline", "_deadline"), source.replace("pendingRelocated", "result")}) {
            if (!EpubLayoutBatch.rewrite(other + spine).equals(other + staged)) throw new AssertionError("scheduler");
        }
    }

    private static void spineLookup(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String staged = EpubLayoutBatch.rewrite(spine);
        String prefix = "key:\"get\",value:";
        String suffix = "},{key:\"next\"";
        String get = "function(t){return s(t)?this.items[t]:a(t)?this.items.find(function(e){"
                + "var n=e.href,r=e.idref;return n===t||r===t||n.split(\"/\")[1]===t}):u(t)?this.items[0]:null}";
        String variant = get.replaceAll("\\bt\\b", "\\$").replaceAll("\\be\\b", "_")
                .replaceAll("\\bn\\b", "h").replaceAll("\\br\\b", "i")
                .replace("s($)", "f($)").replace("a($)", "g($)").replace("u($)", "j($)");
        for (String fn : new String[]{get, variant}) {
            String changed = EpubLayoutBatch.rewrite(prefix + fn + suffix + spine);
            String arg = fn.equals(get) ? "t" : "$";
            if (!changed.startsWith(prefix) || !changed.endsWith(suffix + staged)
                    || !changed.contains("this.kitkatFind(" + arg + ")")
                    || !changed.contains("this.items.find(function(")
                    || EpubLayoutBatch.rewrite(changed) != changed) {
                throw new AssertionError("spine lookup");
            }
            if (printFixture && fn.equals(get)) {
                System.out.println(fn);
                System.out.println(changed.substring(prefix.length(), changed.length() - suffix.length() - staged.length()));
            }
        }
        String source = prefix + get + suffix;
        for (String other : new String[]{source + source, source + "q.split(\"/\")[1]===x",
                source.replace("\"get\"", "\"other\""), source.replace("items[t]", "items[1]"),
                source.replace("a(t)", "a(i)"), source.replace("items.find", "items.filter"),
                source.replace("e.href", "x.href"), source.replace("e.idref", "e.id"),
                source.replace("r===t", "r===i"), source.replace("n.split", "r.split"),
                source.replace("[1]", "[2]"), source.replace("===t})", "===t||extra()})"),
                source.replace("items[0]", "items[1]"), source.replace(":null}", ":void 0}")}) {
            if (!EpubLayoutBatch.rewrite(other + spine).equals(other + staged)) {
                throw new AssertionError("unknown spine lookup: " + other);
            }
        }
    }

    private static void chapterLists(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String staged = EpubLayoutBatch.rewrite(spine);
        String query = "Array.from(n.querySelectorAll(";
        StringBuilder calls = new StringBuilder();
        for (String tag : new String[]{"\"img\"", "\"script\"", "\"script\"", "\"style\"",
                "'[role=\"dialog\"]'", "\"img\"", "\"a\""}) {
            calls.append(query).append(tag).append(")),");
        }
        String body = "key:\"_appendContents\",value:(z=w(r().mark(function x(){var h,n,i,b=this;"
                + "return r().wrap(function(t){for(;;)switch(t.prev=t.next){case 0:for("
                + "h=this.xml.querySelector(\"head\"),n=this.xml.querySelector(\"body\"),"
                + calls + "i=0;i<1;i++){}return}},x,this)})))},{";
        String links = "key:\"_initLinkStyles\",value:function(){var a=this,e=this.xml.querySelector(\"head\");"
                + "if(e){var $=e.querySelectorAll(\"link\");Array.from($).map(function(t){return t.href}),"
                + "Array.from($).forEach(cb)}}},{key:\"end\"";
        String local = "var kkNodes=this.api&&this.api.kitkatScope&&this.api.kitkatScope.nodes;";
        String fast = body.replace("var h", local + "var h").replace("Array.from", "(kkNodes||Array.from)");
        String result = EpubLayoutBatch.rewrite(body + links + spine);
        String expected = fast + links.replace("var a", local + "var a").replace("Array.from", "(kkNodes||Array.from)");
        if (!result.equals(expected + staged) || EpubLayoutBatch.rewrite(result) != result) {
            throw new AssertionError("chapter node snapshots");
        }
        // Image reuse matches the bare key. Only the value method qualifies for node snapshots.
        String image = "key:\"_appendContents\",f.insertAdjacentHTML(\"beforeend\",x),"
                + "f.querySelectorAll(\"img\"),S(i.getAttribute(\"src\")),f.querySelectorAll(\"a\");";
        String noise = "key:\"_appendContentsExtra\",value:0},{key:\"_initLinkStyles\",value:function(x){}";
        if (!EpubLayoutBatch.rewrite(image + noise + body + links + spine).equals(image + noise + expected + staged)
                || !EpubLayoutBatch.rewrite(body + links + image + spine).equals(expected + image + staged)) {
            throw new AssertionError("ambiguous image key obscured a unique chapter method");
        }
        // A different generator helper should not disable the same DOM queries.
        String variant = body.replace("r().mark(", "r().m(").replace("r().wrap(", "r().w(");
        String rewritten = expected.replace("r().mark(", "r().m(").replace("r().wrap(", "r().w(");
        if (!EpubLayoutBatch.rewrite(variant + links + spine).equals(rewritten + staged)) {
            throw new AssertionError("chapter generator variant");
        }
        if (printFixture) {
            System.out.println("[{" + body + links + "}]");
            System.out.println("[{" + result.substring(0, result.length() - staged.length()) + "}]");
        }
        for (String other : new String[]{body + body, body + body + body, body + "kkNodes",
                body.replace("style", "head"), body.replace("b=this", "b=other"), body.replace("this.xml", "other.xml"),
                body.replace(query, "other("), body.replace("querySelectorAll", "querySelector")}) {
            if (!EpubLayoutBatch.rewrite(other + links + spine).equals(other + links + staged)) {
                throw new AssertionError("unknown chapter queries");
            }
        }
        for (String other : new String[]{links + links, links.replace("t.href", "t.src"),
                links.replace("($).map", "(e).map"), links.replace("link", "style")}) {
            if (!EpubLayoutBatch.rewrite(body + other + spine).equals(fast + other + staged)) {
                throw new AssertionError("unknown chapter links");
            }
        }
    }

    private static String oneSelectorRead(String guarded) {
        return guarded.replace("var n=e.style;", "var kkLineSelector;var n=e.style;")
                .replace("zn[e.selectorText]||", "zn[kkLineSelector=e.selectorText]||")
                .replace("zn[e.selectorText]", "zn[kkLineSelector]");
    }

    private static void blockSnapshots(boolean printFixture) {
        String spine = "a._initContainer(e)}),t.next=4,Promise.all(this.spine.map(function(i){return i._init()}));"
                + "(i=this.spine.items.slice()).sort(comparator),m=Math.min(Math.max(Math.floor(i.length/10),1),5)";
        String first = "{key:\"_getEpubCFI\",value:function(){var t=Bt.spine.get(this.index).DOM.contents,"
                + "e=Array.from(t.childNodes).filter(function(t){return t.nodeType!==Node.ELEMENT_NODE||!y(t,\"epub-ignore\")}),"
                + "n=this._getElementInViewport(e,function(t){return true},false);return n}}";
        String last = first.replace("_getEpubCFI", "_getLastCfi").replace("},false", "},true");
        String source = "[" + first + "," + last + "]";
        String result = EpubLayoutBatch.rewrite(source + spine);
        String methods = result.substring(0, result.indexOf("]a._initContainer") + 1);
        if (methods.split("this.kitkatBlocks\\(", -1).length != 3) throw new AssertionError("missing snapshots");
        for (String pair : new String[]{first, last, first + source, source + last,
                first + last.replace("!y(", "!z("), first + last.replace("epub-ignore", "other"),
                first + last.replace("Viewport(e,", "Viewport(t,")}) {
            if (EpubLayoutBatch.rewrite(pair + spine).contains("kitkatBlocks")) {
                throw new AssertionError("different reader");
            }
        }
        if (printFixture) {
            System.out.println(source);
            System.out.println(methods);
        }
    }

    public static void main(String[] args) {
        blockSnapshots(args.length == 1 && "--block-fixture".equals(args[0]));
        spineLookup(args.length == 1 && "--find-fixture".equals(args[0]));
        chapterLists(args.length == 1 && "--nodes-fixture".equals(args[0]));
        locationDelay(args.length == 1 && "--schedule-fixture".equals(args[0]));
        families(args.length == 1 && "--family-fixture".equals(args[0]));
        combinedRewrite(args.length == 1 && "--ticker-fixture".equals(args[0]));
        pathSegments(args.length == 1 && "--path-fixture".equals(args[0]));
        for (String id : new String[] {"y", "x", "$"}) {
            String prefix = "(" + id + "=this.spine.items.slice()).sort(comparator),m=";
            String formula = "Math.min(Math.max(Math.floor(" + id + ".length/10),1),5)";
            String original = prefix + formula + ",next()";
            String result = EpubLayoutBatch.rewrite(original);
            if (!result.equals(original.replace(",5)", ",1)"))) throw new AssertionError(id);
            String container = id + "._initContainer(e)}),t.next=4,";
            String init = "Promise.all(this.spine.map(function(" + id + "){return " + id + "._init()}))";
            String staged = EpubLayoutBatch.rewrite(container + init + ";" + original);
            String expected = container + "(this.kitkatPrepareSpine&&this.kitkatPrepareSpine()||"
                    + init + ");" + prefix + "(this.kitkatPlan&&this.kitkatPlan(" + id + "),"
                    + formula.replace(",5)", ",1)") + "),next()";
            if (!staged.equals(expected) || EpubLayoutBatch.rewrite(staged) != staged) {
                throw new AssertionError("invalid spine transformation");
            }
            String load = "S(" + id + ".getAttribute(\"src\"))";
            String images = "key:\"_appendContents\",f.insertAdjacentHTML(\"beforeend\",x),"
                    + "f.querySelectorAll(\"img\")," + load + ",f.querySelectorAll(\"a\");";
            String helper = id + ".ownerDocument.kitkatImage";
            String reuse = "(" + helper + "&&" + helper + "(" + id + ")||" + load + ")";
            String stagedSource = container + init + ";" + original;
            String measure = id + ".locations._getTotalPage()";
            String progress = "function(){" + id + ".locations.totalPage=" + measure + "}";
            String method = "key:\"_initRender\",value:function(){var update=";
            String cached = "(" + id + ".kitkatTotal&&" + id + ".kitkatTotal()||" + measure + ")";
            String head = container + init + ";" + method;
            String tail = "}" + measure;
            if (!EpubLayoutBatch.rewrite(head + progress + ";" + original + tail).equals(
                    expected.replace(prefix, method + progress.replace(measure, cached) + ";" + prefix) + tail)) {
                throw new AssertionError("progress-only page total");
            }
            for (String invalid : new String[]{progress + progress, progress.replace(measure, "other." + measure),
                    "},{key:\"other\"," + progress, progress.replace("totalPage=", "other=")}) {
                if (!EpubLayoutBatch.rewrite(head + invalid + original).equals(
                        expected.replace(prefix, method + invalid + prefix))) {
                    throw new AssertionError("ambiguous page total");
                }
            }
            String line = "lineSpacing:function(t){this._repeatStyleRules(function(e){"
                    + "var n=e.style;zn[e.selectorText]||(zn[e.selectorText]=n.lineHeight);"
                    + "var " + id + "=zn[e.selectorText];" + id + "&&(" + id + "=convert(" + id + "));"
                    + "var a=parseFloat(" + id + ")+parseFloat(t)/i;"
                    + "n.setProperty(\"line-height\",\"\".concat(a),n.getPropertyPriority(\"line-height\"))})}";
            String fast = line.replace("var a=parseFloat", "if(" + id + "===\"\")return;var a=parseFloat");
            String style = "var n=e.style;";
            String fallback = style + "n||(n=e.parentStyleSheet.ownerNode.style),";
            for (String prefixStyle : new String[]{style, fallback}) {
                String source = line.replace(style, prefixStyle);
                String before = fast.replace(style, prefixStyle);
                String changed = EpubLayoutBatch.rewrite(source + stagedSource);
                if (!changed.equals(oneSelectorRead(before) + expected)
                        || EpubLayoutBatch.rewrite(changed) != changed) {
                    throw new AssertionError("single selector read with empty line-height guard");
                }
                if (args.length == 1 && "--line-fixture".equals(args[0]) && id.equals("y")
                        && prefixStyle.equals(fallback)) {
                    System.out.println("({" + before + "}).lineSpacing");
                    System.out.println("({" + changed.substring(0, changed.length() - expected.length())
                            + "}).lineSpacing");
                }
            }
            for (String other : new String[]{line + "var kkLineSelector;", line.replace(style, style + "before();"),
                    line.replace(style, "var n=o.style;"), line.replace("function(e)", "function(q)"),
                    line.replace(style, fallback.replace("e.parentStyleSheet", "q.parentStyleSheet"))}) {
                String guardOnly = other.replace("var a=parseFloat", "if(" + id + "===\"\")return;var a=parseFloat");
                if (!EpubLayoutBatch.rewrite(other + stagedSource).equals(guardOnly + expected)) {
                    throw new AssertionError("unexpected selector rewrite for unknown callback or local");
                }
            }
            String sideEffect = ")),changed()," + id + "=adjust(" + id + ");var a=";
            String more = line.replace("));var a=", sideEffect);
            String guarded = more.replace("var a=parseFloat", "if(" + id + "===\"\")return;var a=parseFloat");
            if (!EpubLayoutBatch.rewrite(more + stagedSource).equals(oneSelectorRead(guarded) + expected)) {
                throw new AssertionError("skipped another expression before the line-height calculation");
            }
            for (String other : new String[]{line + line, fast, line.replace("lineSpacing", "other"),
                    line.replace("zn[e.selectorText];", "other[e.selectorText];"),
                    line.replace("n.lineHeight", "n.height"), line.replace("parseFloat(t)", "extra()"),
                    line.replace("n.setProperty", "o.setProperty"), line.replace("line-height", "height"),
                    line.replace("))})}", "));after()})}")}) {
                if (!EpubLayoutBatch.rewrite(other + stagedSource).equals(other + expected)) {
                    throw new AssertionError("unexpected CSS change");
                }
            }
            if (!EpubLayoutBatch.rewrite(images + stagedSource).equals(images.replace(load, reuse) + expected)) {
                throw new AssertionError("image wait missing");
            }
            String links = "Array.from(f.querySelectorAll(\"a\")).forEach(function(i){"
                    + "return i.setAttribute(\"tabIndex\",\"-1\")}),";
            String timer = "setTimeout(" + id + ",1)";
            String body = "key:\"_appendContents\",h.insertAdjacentHTML(\"beforeend\",css);"
                    + "new Promise(function(" + id + ",e){var f=b.DOM.contents;b.queue.enqueue(function(){"
                    + "f.insertAdjacentHTML(\"beforeend\",n.innerHTML),f.querySelectorAll(\"img\"),"
                    + load + "," + links + timer + ";case 21:";
            String ready = "f.ownerDocument.kitkatPageSizesReady";
            String resolved = "(" + ready + "&&" + ready + "()?" + id + "():" + timer + ")";
            String rewritten = EpubLayoutBatch.rewrite(body + stagedSource);
            if (!rewritten.equals(body.replace(load, reuse).replace(timer, resolved) + expected)
                    || EpubLayoutBatch.rewrite(rewritten) != rewritten) {
                throw new AssertionError("saved chapter timer");
            }
            for (String other : new String[]{body.replace(timer, "setTimeout(other,1)"),
                    body.replace(timer, "setTimeout(" + id + ",100)"), body.replace("b.queue", "c.queue"),
                    body.replace("var f=", "var g="), body.replace("f.insert", "g.insert"),
                    body.replace(links, links.replace("f.query", "g.query")), body.replace("tabIndex", "target")}) {
                if (!EpubLayoutBatch.rewrite(other + stagedSource).equals(other.replace(load, reuse) + expected)) {
                    throw new AssertionError("unrecognized append timer");
                }
            }
            for (String invalid : new String[]{images + images, images.replace(load, load + "," + load),
                    images.replace("_appendContents", "other"), images.replace("\"a\"", "\"b\"")}) {
                if (!EpubLayoutBatch.rewrite(invalid + stagedSource).equals(invalid + expected)) {
                    throw new AssertionError("unexpected image rewrite");
                }
            }
            if (!EpubLayoutBatch.rewrite(original + container + init).equals(result + container + init)) {
                throw new AssertionError("out of order initialization");
            }
            String css = "key:\"_scopedLinks\",value:function(){var a=b.ownerNode.dataset.title;"
                    + "if(a){var c=rules;for(var i in c){var r=c[i],s=r.style;}}}";
            String call = "if(this.kitkatScope&&this.kitkatScope(r,a))continue;";
            String combined = EpubLayoutBatch.rewrite(css + container + init + ";" + original);
            if (!combined.equals(css.replace("s=r.style;", "s=r.style;" + call) + expected)) {
                throw new AssertionError("CSS optimization outside the rule loop");
            }
            String from = "Array.from(b.rules)";
            String live = css.replace("c=rules", "c=b.rules?" + from + ":Array.from(b.ownerNode.style)");
            String snapshot = "this.kitkatScope&&this.kitkatScope.snapshot?this.kitkatScope.snapshot(b.rules):";
            String fastCss = live.replace(from, snapshot + from).replace("s=r.style;", "s=r.style;" + call);
            String resultCss = EpubLayoutBatch.rewrite(live + stagedSource);
            if (!resultCss.equals(fastCss + expected) || EpubLayoutBatch.rewrite(resultCss) != resultCss) {
                throw new AssertionError("live CSS rule list snapshot");
            }
            for (String other : new String[]{live.replace("b.rules?", "q.rules?"), live.replace("c=b", "q=b"),
                    live.replace(from, "Array.from(q.rules)"), live.replace(from, from + ".reverse()"),
                    live.replace("b.ownerNode.style", "q.ownerNode.style")}) {
                if (!EpubLayoutBatch.rewrite(other + stagedSource).equals(
                        other.replace("s=r.style;", "s=r.style;" + call) + expected)) {
                    throw new AssertionError("unrecognized CSS snapshot");
                }
            }
            for (String other : new String[]{css + css, css.replace("_scopedLinks", "other"),
                    live + live, live.replace("_scopedLinks", "other")}) {
                if (!EpubLayoutBatch.rewrite(other + container + init + ";" + original).equals(other + expected)) {
                    throw new AssertionError("ambiguous CSS loop changed");
                }
            }
            for (String prefixOnly : new String[]{init, container + init + init,
                    container + init.replace("._init()", "._init(1)")}) {
                if (!EpubLayoutBatch.rewrite(prefixOnly + original).equals(prefixOnly + result)) {
                    throw new AssertionError("unrecognized initialization changed");
                }
            }
            for (String other : new String[] {
                    formula, original + original, original.replace("spine", "other"),
                    original.replace("/10", "/11"), original.replace(id + ".length", "z.length"),
                    prefix + new String(new char[257]) + formula, result
            }) {
                if (EpubLayoutBatch.rewrite(other) != other) throw new AssertionError("unexpected change");
            }
        }
    }
}
