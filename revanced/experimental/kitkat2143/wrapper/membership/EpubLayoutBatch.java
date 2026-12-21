package me.hegelty.kitkatwrapper;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Limit the number of chapters competing with input on a single KitKat core. */
final class EpubLayoutBatch {
    // The bundled marker needs no regular expressions. Keep compilation
    // off the UI thread unless a full inline script actually arrives.
    private static final class InlinePatterns {
        private static final String NAME = "[a-zA-Z_$][\\w$]{0,3}";
        private static final String ID = "(" + NAME + ")";
        // The renderer referenced by updateRoot must drain the same lazy
        // queue we check. The ticker must register that root as its listener.
        // Capture time, root, renderer, ticker, deadline, options and first child.
        static final Pattern TICK = Pattern.compile(
                "\\.updateRoot=function\\(" + ID + "\\)\\{if\\(" + ID + "\\._ts&&\\(" + ID + "\\(\\2,"
                + NAME + "\\(\\1,\\2\\)\\)," + NAME + "=" + ID + "\\.frame\\),\\4\\.frame>=" + ID
                + "\\)\\{\\5\\+=" + ID + "\\.autoSleep\\|\\|120;var " + ID + "=\\2\\._first;"
                + "if\\(\\(!\\7\\|\\|!\\7\\._ts\\)&&\\6\\.autoSleep&&\\4\\._listeners\\.length<2\\)\\{"
                + "for\\(;\\7&&!\\7\\._ts;\\)\\7=\\7\\._next;\\7\\|\\|\\4\\.sleep\\(\\)\\}\\}\\}");
        // Capture the renderer, its first argument and the lazy queue.
        static final Pattern RENDER = Pattern.compile(
                "," + ID + "=function\\(" + ID + "," + NAME + "," + NAME + "," + NAME
                + "\\)\\{" + ID + "\\.length&&!" + NAME + "&&" + NAME + "\\(\\),\\2\\.render\\(");
        static final Pattern LISTENER = Pattern.compile("[,;]" + ID + "\\.add\\(" + NAME + "\\.updateRoot\\)");
        // The inline reader groups a tenth of the spine, clamped to 1..5.
        // Bundled and downloaded copies have different minified variable names.
        static final Pattern LAYOUT_BATCH = Pattern.compile(
                "Math\\.min\\(Math\\.max\\(Math\\.floor\\(([a-zA-Z_$])\\.length/10\\),1\\),(5)\\)");
        static final Pattern INIT = Pattern.compile(
                "Promise\\.all\\(this\\.spine\\.map\\(function\\(([a-zA-Z_$])\\)\\{return \\1\\._init\\(\\)\\}\\)\\)");
        static final Pattern PROGRESS_TOTAL = Pattern.compile(
                "function\\(\\)\\{([\\w$]+)\\.locations\\.totalPage=(\\1\\.locations\\._getTotalPage\\(\\))\\}");
        static final Pattern SCOPE = Pattern.compile(
                "var ([a-zA-Z_$])=([a-zA-Z_$])\\.ownerNode\\.dataset\\.title;if\\(\\1\\)\\{var ([^;]{1,140});"
                        + "for\\(var ([a-zA-Z_$]) in ([a-zA-Z_$])\\)\\{var ([a-zA-Z_$])=\\5\\[\\4\\],[a-zA-Z_$]=\\6\\.style;");
        static final Pattern IMAGE = Pattern.compile(
                "([a-zA-Z_$][a-zA-Z0-9_$]*)\\(([a-zA-Z_$][a-zA-Z0-9_$]*)\\.getAttribute\\(\"src\"\\)\\)");
        static final Pattern LINE_HEIGHT = Pattern.compile(
                "([\\w$]+)\\[([\\w$]+)\\.selectorText\\]\\|\\|\\(\\1\\[\\2\\.selectorText\\]=([\\w$]+)\\.lineHeight\\);"
                        + "var ([\\w$]+)=\\1\\[\\2\\.selectorText\\];\\4&&\\([^;{}]{1,450}\\);"
                        + "(var )([\\w$]+)=parseFloat\\(\\4\\)\\+parseFloat\\([\\w$]+\\)/[\\w$]+;"
                        + "\\3\\.setProperty\\(\"line-height\",\"\"\\.concat\\(\\6\\),"
                        + "\\3\\.getPropertyPriority\\(\"line-height\"\\)\\)\\}\\)");
        static final Pattern APPEND = Pattern.compile(
                "new Promise\\(function\\(([\\w$]+),[\\w$]+\\)\\{var ([\\w$]+)=([\\w$]+)\\.DOM\\.contents;\\3\\.queue\\.enqueue\\(");
        static final Pattern AFTER_LINKS = Pattern.compile(
                "Array\\.from\\(([\\w$]+)\\.querySelectorAll\\(\"a\"\\)\\)\\.forEach\\(function\\(([\\w$]+)\\)\\{"
                        + "return \\2\\.setAttribute\\(\"tabIndex\",\"-1\"\\)\\}\\),(setTimeout\\(([\\w$]+),1\\));case ");
        static final Pattern BLOCKS = Pattern.compile(
                ",value:function\\(\\)\\{var ([\\w$]+)=[\\w$]+\\.spine\\.get\\(this\\.index\\)\\.DOM\\.contents,"
                + "([\\w$]+)=(Array\\.from\\(\\1\\.childNodes\\)\\.filter\\(function\\(([\\w$]+)\\)\\{"
                + "return \\4\\.nodeType!==Node\\.ELEMENT_NODE\\|\\|!([\\w$]+)\\(\\4,\"epub-ignore\"\\)\\}\\)),"
                + "[\\w$]+=this\\._getElementInViewport\\(\\2,function\\(");
        static final Pattern JOIN = Pattern.compile(
                "\\(\\)\\{for\\(var ([a-zA-Z_$])=\\[\\],([a-zA-Z_$])=0,([a-zA-Z_$])=arguments\\.length;"
                + "\\2<\\3;\\2\\+\\+\\)(\\1=\\1\\.concat\\(arguments\\[\\2\\]\\.split\\(\"/\"\\)\\))"
                + ";var ([a-zA-Z_$])=\\[\\];for\\(\\2=0,\\3=\\1\\.length;\\2<\\3;\\2\\+\\+\\)\\{"
                + "var ([a-zA-Z_$])=\\1\\[\\2\\];\\6&&\"\\.\"!==\\6&&\\(\"\\.\\.\"===\\6\\?"
                + "\\5\\.pop\\(\\):\\5\\.push\\(\\6\\)\\)\\}return\"\"===\\1\\[0\\]&&\\5\\.unshift\\(\"\"\\),"
                + "\\(\\5\\.join\\(\"/\"\\)\\|\\|\\(\\5\\.length\\?\"/\":\"\\.\"\\)\\)\\.replace\\(\":/\",\"://\"\\)\\}");
        static final Pattern GET_CHAPTER = Pattern.compile(
                "key:\"get\",value:function\\(([a-zA-Z_$])\\)\\{return [\\w$]+\\(\\1\\)\\?this\\.items\\[\\1\\]:"
                + "[\\w$]+\\(\\1\\)\\?(this\\.items\\.find\\(function\\(([a-zA-Z_$])\\)\\{"
                + "var ([a-zA-Z_$])=\\3\\.href,([a-zA-Z_$])=\\3\\.idref;return "
                + "\\4===\\1\\|\\|\\5===\\1\\|\\|\\4\\.split\\(\"/\"\\)\\[1\\]===\\1\\}\\))"
                + ":[\\w$]+\\(\\1\\)\\?this\\.items\\[0\\]:null\\}");
        static final Pattern SCHEDULE = Pattern.compile(
                "function\\(([\\w$]+),([\\w$]+)\\)\\{var [\\w$,]+;\\2&&\\(this\\._pendingEvent=\\2\\);"
                + "var [\\w$,]+=Math\\.min\\(null!==\\([\\w$]+=this\\._updateDeadline\\)"
                + "[^;{}]{1,80},null!==\\([\\w$]+=this\\._scrollDeadline\\)[^;{}]{1,80}\\),"
                + "([\\w$]+)=Date\\.now\\(\\)\\+(250);return \\1\\?this\\._scrollDeadline=\\3:"
                + "null!==\\([\\w$]+=this\\._updateDeadline\\)[^;{}]{1,48}\\|\\|\\(this\\._updateDeadline="
                + "Math\\.min\\(null!==\\([\\w$]+=this\\._scrollDeadline\\)[^;{}]{1,48}:\\3,\\3\\)\\),"
                + "null!==this\\.timeoutId&&[\\w$]+===Math\\.min\\([^;{}]{1,180}\\)"
                + "\\|\\|this\\._armRelocated\\(\\),this\\.pendingRelocated\\}");
        static final Pattern FAMILY_SET = Pattern.compile(
                "key:\"_initScopedStyle\",value:function\\(\\)\\{var ([\\w$]+)=this,"
                + "[\\w$]+=this\\.options\\.defaultFontScale,([\\w$]+)=new Set,");
        static final Pattern FAMILY_SPREAD = Pattern.compile(
                "\\.split\\(\",\"\\)\\.forEach\\(function\\(([\\w$]+)\\)\\{return ([\\w$]+)\\.add\\(\\1\\.trim\\(\\)\\)\\}\\),"
                + "([\\w$]+)\\.resource\\.families=function\\(([\\w$]+)\\)\\{return function\\(([\\w$]+)\\)\\{"
                + "if\\(Array\\.isArray\\(\\5\\)\\)return [\\w$]+\\(\\5\\)\\}\\(\\4\\)\\|\\|function\\(([\\w$]+)\\)\\{"
                + "if\\(\"undefined\"!=typeof Symbol&&null!=\\6\\[Symbol\\.iterator\\]\\|\\|null!=\\6\\[\"@@iterator\"\\]\\)"
                + "return (Array\\.from\\(\\6\\))\\}\\(\\4\\)\\|\\|[\\w$]+\\(\\4\\)\\|\\|function\\(\\)\\{"
                + "throw new TypeError\\(\"[^\"{}]{1,240}\"\\)\\}\\(\\)\\}\\(\\2\\)\\),!\\3\\.layout\\.isFixed");
        static final Pattern NODE_LIST = Pattern.compile(
                "(Array\\.from)\\([\\w$]+\\.querySelectorAll\\((\"img\"|\"script\"|\"style\"|\"a\"|'\\[role=\"dialog\"\\]')\\)\\)");
        static final Pattern LINK_LIST = Pattern.compile(
                "var ([\\w$]+)=[\\w$]+\\.querySelectorAll\\(\"link\"\\);"
                + "(Array\\.from)\\(\\1\\)\\.map\\(function\\(([\\w$]+)\\)\\{return \\3\\.href\\}\\),"
                + "(Array\\.from)\\(\\1\\)\\.forEach\\(");
    }

    private EpubLayoutBatch() {}

    // All locations refer to the input. Each intermediate copy of a real
    // reader used to create another ~810 KiB UTF-16 string on Dalvik.
    private static final class Change {
        final int end;
        final String text;
        Change(int end, String text) { this.end = end; this.text = text; }
    }

    private static final class Edits {
        private final TreeMap<Integer, Change> insertions = new TreeMap<>();

        void insert(int position, String text) {
            replace(position, position, text);
        }

        void replace(int start, int end, String text) {
            insertions.put(start, new Change(end, text));
        }

        String apply(String source) {
            if (insertions.isEmpty()) return source;
            int length = source.length();
            for (Map.Entry<Integer, Change> entry : insertions.entrySet()) {
                Change edit = entry.getValue();
                length += edit.text.length() - (edit.end - entry.getKey());
            }
            StringBuilder out = new StringBuilder(length);
            int from = 0;
            for (Map.Entry<Integer, Change> entry : insertions.entrySet()) {
                int to = entry.getKey();
                Change edit = entry.getValue();
                out.append(source, from, to).append(edit.text);
                from = edit.end;
            }
            return out.append(source, from, source.length()).toString();
        }
    }

    private static final String SELECTION = "key:\"_onSelStart\"";
    static final String TOUCH_TIMER =
            "this._isTouchStart?this._longPressTimer=setTimeout(i.bind(this),300):i()";
    // The CSS plugin wakes the ticker at startup. Only sleep an empty root
    // with no lazy work and no other listeners. Preserve the normal wake
    // path and the periodic idle check on all subsequent frames.
    static String idleTick(String ticker, String due, String options, String root, String lazy, String listener) {
        return ticker + ".frame===2&&" + due + "===30&&" + options + ".autoSleep===120&&!" + root
                + "._first&&!" + lazy + ".length&&" + ticker + "._listeners.length===1&&" + ticker
                + "._listeners[0]===" + listener + "&&" + ticker + ".sleep(),";
    }

    // Only the pinned library is bundled with app_eink.js. Downloaded
    // readers still arrive as full inline scripts without this assignment.
    static final String BUNDLED = "/*! For license information please see ePub.js.LICENSE.txt */\n"
            + "window.__kkEpub2143=300;";
    private static final String INLINE = "<script>" + BUNDLED + "</script>";

    interface TouchRewrite {
        String apply(String source);
    }

    static String rewriteViewer(String source, int wait, TouchRewrite touch) {
        return rewriteViewer(source, wait, touch, null);
    }

    static String rewriteViewer(String source, int wait, TouchRewrite touch, String baseUrl) {
        if (source == null) return null;
        if (source.length() < 2048 && source.contains(INLINE)) {
            if (wait <= 300 || source.indexOf(INLINE) != source.lastIndexOf(INLINE)
                    || source.contains(SELECTION)) return source;
            return source.replace(INLINE, INLINE.replace("=300;", "=" + wait + ";"));
        }
        int selection = source.indexOf(SELECTION);
        if (selection < 0) return source;
        Edits edits = new Edits();
        // Both supported focus helpers have exactly one .focus(), sequence.
        // Use the existing runtime to validate the whole function. Delegate
        // ambiguous inputs to that runtime with its normal duplicate checks.
        int focus = source.indexOf(".focus(),");
        if (focus < 0) return source;
        int start = source.lastIndexOf("(){", focus);
        int end = source.indexOf('}', focus) + 1;
        if (start >= 0 && end > focus && end - start <= 512 && source.indexOf(".focus(),", focus + 1) < 0) {
            String sample = SELECTION + source.substring(start, end);
            if (!(SELECTION + "(){}").equals(touch.apply(sample))) return source;
            edits.replace(start, end, "(){}");
            if (baseUrl != null) inlineBridge(source, baseUrl, selection, start, end, edits);
        } else {
            String rewritten = touch.apply(source);
            if (rewritten == source) return source;
            source = rewritten;
        }
        // A queued touch-up can arrive after the reader's 300 ms timer.
        int at = wait > 300 ? source.indexOf(TOUCH_TIMER) : -1;
        if (at >= 0 && source.indexOf(TOUCH_TIMER, at + 1) < 0) {
            edits.replace(at, at + TOUCH_TIMER.length(), TOUCH_TIMER.replace("300", String.valueOf(wait)));
        }
        return rewrite(source, edits);
    }

    // A full inline reader already supplies ePub. Only this local template
    // can use the smaller bridge. Keep the original script for the bundled
    // marker, alternate templates and ambiguous selection helpers.
    private static void inlineBridge(String source, String baseUrl, int selection, int start, int end, Edits edits) {
        String tag = "<script src=\"./app_eink.js\"></script>";
        if (!"file:///android_asset/epubViewer/dist/".equals(baseUrl)
                || source.length() < 2048 || !source.startsWith("<!DOCTYPE html>")) return;
        int at = source.lastIndexOf(tag);
        if (at < end || source.length() - at > 128 || source.indexOf(tag) != at
                || source.contains("__kkEpub2143")) return;
        int open = source.indexOf("<script>");
        if (open < 0 || open > 2048 || open >= Math.min(start, selection)
                || open != source.lastIndexOf("<script>") || source.lastIndexOf(SELECTION) != selection
                || !source.startsWith(SELECTION + ",value:", selection)) return;
        // The library itself contains HTML fragments, including "<base".
        String head = source.substring(0, open).toLowerCase(java.util.Locale.US);
        String closing = "</script>";
        int close = source.indexOf("</", open);
        while (close >= 0 && !source.regionMatches(true, close, "</script", 0, 8)) {
            close = source.indexOf("</", close + 2);
        }
        if (head.contains("<base") || head.contains("<script") || close < end || close <= selection
                || !source.startsWith(closing, close)
                || close + closing.length() > at || at - close > 32
                || !source.substring(close + closing.length(), at).trim().isEmpty()
                || !source.substring(at + tag.length()).trim().replace("\n", "").equals("</body></html>")) return;
        int append = source.indexOf(MethodOffsets.APPEND_KEY, open);
        int spine = source.indexOf("=this.spine.items.slice()", open);
        if (append < 0 || append >= close || spine < 0 || spine >= close) return;
        sleepIdleTicker(source, open, close, edits);
        edits.replace(at, at + tag.length(), "<script src=\"./app_eink_inline.js\"></script>");
    }

    // Match only short windows of the local viewer. A different minifier
    // can rename the bindings, so validate their uses before inserting code.
    private static void sleepIdleTicker(String source, int open, int close, Edits edits) {
        int root = source.indexOf(".updateRoot=function(", open);
        int lazy = source.indexOf("._lazy=0)},", open);
        int listener = source.indexOf(".updateRoot)", open);
        if (lazy < 0 || lazy >= root || root >= listener || listener + ".updateRoot)".length() > close
                || source.indexOf(".updateRoot=function(", root + 1) >= 0
                || source.indexOf("._lazy=0)},", lazy + 1) >= 0
                || source.indexOf(".updateRoot)", listener + 1) >= 0) return;
        Matcher tick = InlinePatterns.TICK.matcher(source.substring(root, Math.min(root + 320, listener)));
        // Some builds put an unrelated helper between the two functions.
        Matcher render = InlinePatterns.RENDER.matcher(source.substring(lazy, Math.min(lazy + 160, root)));
        Matcher add = InlinePatterns.LISTENER.matcher(
                source.substring(Math.max(root, listener - 16), listener + ".updateRoot)".length()));
        if (!tick.lookingAt() || !render.find() || !add.find()
                || !tick.group(3).equals(render.group(1)) || !tick.group(4).equals(add.group(1))) return;
        String ticker = tick.group(4), due = tick.group(5), options = tick.group(6);
        String queue = render.group(3);
        // The parameter and hoisted first-child variable can shadow a free
        // queue reference even when its use in the renderer is unambiguous.
        if (queue.equals(tick.group(1)) || queue.equals(tick.group(7)) || render.find()) return;
        int config = source.indexOf("," + options + "={autoSleep:120,", open);
        int pending = source.indexOf("," + queue + "=[],", config);
        int deadline = source.indexOf("," + due + "=30,", pending);
        if (config < 0 || config >= pending || pending >= deadline || deadline >= lazy) return;
        int at = source.indexOf(ticker + ".frame>=", root);
        // Compare with this function itself. A sole custom listener could
        // delegate to updateRoot, or the export could be renamed or shadowed.
        edits.insert(root + ".updateRoot=function".length(), " kkTickRoot");
        edits.insert(at, idleTick(ticker, due, options, tick.group(2), queue, "kkTickRoot"));
    }

    static String rewrite(String source) {
        return rewrite(source, new Edits());
    }

    // Find unique method markers in one forward scan of the reader.
    // Each rewrite still checks the corresponding method body separately.
    private static final class MethodOffsets {
        static final String APPEND_KEY = "key:\"_appendContents\"";
        static final String LINKS = "key:\"_initLinkStyles\",value:function(){";
        static final String RELOCATED = "key:\"_scheduleRelocated\",value:";
        int append = -1, appendValue = -1, links = -1, scopedStyle = -1, relocated = -1;
        int firstCfi = -1, lastCfi = -1;

        MethodOffsets(String source) {
            String prefix = "key:\"_";
            for (int at = source.indexOf(prefix); at >= 0; at = source.indexOf(prefix, at + prefix.length())) {
                if (source.startsWith(APPEND_KEY, at)) {
                    append = record(append, at);
                    // Only the node snapshot requires the ",value:" suffix.
                    if (source.startsWith(",value:", at + APPEND_KEY.length())) {
                        appendValue = record(appendValue, at);
                    }
                } else if (source.startsWith(LINKS, at)) {
                    links = record(links, at);
                } else if (source.startsWith("key:\"_initScopedStyle\"", at)) {
                    scopedStyle = record(scopedStyle, at);
                } else if (source.startsWith(RELOCATED, at)) {
                    relocated = record(relocated, at);
                } else if (source.startsWith("key:\"_getEpubCFI\"", at)) {
                    firstCfi = record(firstCfi, at);
                } else if (source.startsWith("key:\"_getLastCfi\"", at)) {
                    lastCfi = record(lastCfi, at);
                }
            }
        }

        private static int record(int previous, int at) {
            return previous == -1 ? at : -2; // A duplicate stays ambiguous on subsequent matches.
        }
    }

    private static String rewrite(String source, Edits edits) {
        Matcher batch = InlinePatterns.LAYOUT_BATCH.matcher(source);
        if (!batch.find()) return edits.apply(source);
        int bound = batch.start(2);
        String order = batch.group(1);
        int formula = batch.start(), formulaEnd = batch.end();
        int spine = source.lastIndexOf(batch.group(1) + "=this.spine.items.slice()", batch.start());
        if (spine < 0 || batch.start() - spine > 256 || batch.find()) return edits.apply(source);
        edits.replace(bound, bound + 1, "1");
        Matcher init = InlinePatterns.INIT.matcher(source);
        if (!init.find()) return edits.apply(source);
        int start = init.start(), end = init.end();
        int container = source.lastIndexOf("._initContainer(", start);
        if (container < 0 || start - container > 160 || end > spine || init.find()) return edits.apply(source);
        // Keep the viewer's actual sorted order for the bounded read-ahead.
        edits.insert(start, "(this.kitkatPrepareSpine&&this.kitkatPrepareSpine()||");
        edits.insert(end, ")");
        edits.insert(formula, "(this.kitkatPlan&&this.kitkatPlan(" + order + "),");
        edits.insert(formulaEnd, ")");
        scopeProgressTotal(source, spine, edits);
        MethodOffsets methods = new MethodOffsets(source);
        reuseImage(source, methods.append, edits);
        skipEmptyLineHeight(source, edits);
        appendSegments(source, edits);
        lookupChapter(source, edits);
        snapshotFamilies(source, methods.scopedStyle, edits);
        finishLocation(source, methods.relocated, edits);
        chapterBlocks(source, methods, edits);
        snapshotNodes(source, methods.appendValue, methods.links, edits);
        Matcher scope = InlinePatterns.SCOPE.matcher(source);
        if (!scope.find()) return edits.apply(source);
        int at = scope.end();
        int method = source.lastIndexOf("key:\"_scopedLinks\"", at);
        if (method < 0 || at - method > 650) return edits.apply(source);
        String call = "if(this.kitkatScope&&this.kitkatScope(" + scope.group(6) + "," + scope.group(1) + "))continue;";
        String sheet = scope.group(2);
        String prefix = scope.group(5) + "=" + sheet + ".rules?";
        String expected = prefix + "Array.from(" + sheet + ".rules):Array.from(" + sheet + ".ownerNode.style)";
        int copy = expected.equals(scope.group(3)) ? scope.start(3) + prefix.length() : -1;
        if (scope.find()) return edits.apply(source);
        // deleteRule/insertRule mutate the live list. Only change how the
        // snapshot is made, not the loop's keys or the owner style fallback.
        if (copy >= 0) edits.insert(copy, "this.kitkatScope&&this.kitkatScope.snapshot?"
                + "this.kitkatScope.snapshot(" + sheet + ".rules):");
        edits.insert(at, call);
        return edits.apply(source);
    }

    // These two paths take the same filtered snapshot, then search in
    // opposite directions. Keep the reader's own class predicate and
    // viewport logic. The reverse search is allowed to mutate its array.
    private static Matcher blockRead(String source, int offset) {
        int start = source.indexOf(',', offset);
        if (start < 0 || start - offset > 24) return null;
        Matcher match = InlinePatterns.BLOCKS.matcher(source).region(start, Math.min(source.length(), start + 400));
        return match.lookingAt() ? match : null;
    }

    private static void chapterBlocks(String source, MethodOffsets methods, Edits edits) {
        if (methods.firstCfi < 0 || methods.lastCfi < 0) return;
        Matcher first = blockRead(source, methods.firstCfi), last = blockRead(source, methods.lastCfi);
        if (first == null || last == null || !first.group(5).equals(last.group(5))) return;
        for (Matcher read : new Matcher[] {first, last}) {
            String list = read.group(1) + ".childNodes";
            String copy = "Array.from(" + list + ")";
            String snapshot = "(arguments[0]?arguments[0](" + list + "):" + copy + ")";
            edits.insert(read.start(3), "typeof this.kitkatBlocks===\"function\"?this.kitkatBlocks("
                    + read.group(1) + ",function(){return " + snapshot
                    + read.group(3).substring(copy.length()) + "}):");
        }
    }

    // Only the chapter loop's private progress callback can reuse a total.
    // Leave the actual location, navigation and final width reads alone.
    private static void scopeProgressTotal(String source, int spine, Edits edits) {
        String method = "key:\"_initRender\"";
        int start = source.lastIndexOf(method, spine);
        if (start < 0 || spine - start > 3200 || source.lastIndexOf("},{key:", spine) > start) return;
        Matcher match = InlinePatterns.PROGRESS_TOTAL.matcher(source).region(start, spine);
        if (!match.find()) return;
        String owner = match.group(1);
        int before = match.start(2), after = match.end(2);
        if (match.find()) return;
        edits.insert(before, "(" + owner + ".kitkatTotal&&" + owner + ".kitkatTotal()||");
        edits.insert(after, ")");
    }

    // The viewer caches line heights by selector. Check the resolved value,
    // since a preceding rule can supply a height for an otherwise empty rule.
    // parseFloat("") yields NaN and CSSOM ignores line-height: NaN.
    private static void skipEmptyLineHeight(String source, Edits edits) {
        String method = "lineSpacing:function(";
        int start = source.indexOf(method);
        if (start < 0 || source.indexOf(method, start + 1) >= 0) return;
        int loop = source.indexOf("._repeatStyleRules(function(", start);
        if (loop < 0 || loop - start > 500) return;
        Matcher match = InlinePatterns.LINE_HEIGHT.matcher(source).region(loop, Math.min(loop + 1000, source.length()));
        if (!match.find()) return;
        int at = match.start(5), first = match.start(), end = source.indexOf(';', match.end(4));
        String rule = match.group(2), style = match.group(3), value = match.group(4);
        if (match.find()) return;
        edits.insert(at, "if(" + value + "===\"\")return;");
        reuseLineSelector(source, edits, loop, first, end, rule, style);
    }

    // The three CSSOM reads use a single rule synchronously before any
    // style writes. Keep the key local to that visit. A later visit can
    // observe a new selector, even when the rule object is the same.
    private static void reuseLineSelector(String source, Edits edits, int loop, int first, int end,
                                          String rule, String style) {
        if (source.contains("kkLineSelector")) return;
        String callback = "._repeatStyleRules(function(" + rule + "){";
        String read = callback + "var " + style + "=" + rule + ".style;";
        String fallback = style + "||(" + style + "=" + rule + ".parentStyleSheet.ownerNode.style),";
        String prefix = source.substring(loop, first);
        if (!prefix.equals(read) && !prefix.equals(read + fallback)) return;
        String key = rule + ".selectorText";
        int at = source.indexOf(key, first);
        edits.insert(loop + callback.length(), "var kkLineSelector;");
        edits.insert(at, "kkLineSelector=");
        // The exact match ends at the assignment from the selector cache.
        int rest = at + key.length();
        edits.replace(rest, end, source.substring(rest, end).replace("[" + key + "]", "[kkLineSelector]"));
    }

    // The reader joins split path segments, then resolves "." and "..".
    // Keep the normalization code intact. Concatenating the entire prefix
    // for each argument is particularly expensive with KitKat's JS polyfill.
    private static void appendSegments(String source, Edits edits) {
        String marker = ".concat(arguments[";
        int at = source.indexOf(marker);
        if (at < 0 || source.indexOf(marker, at + 1) >= 0) return;
        Matcher join = InlinePatterns.JOIN.matcher(source).region(Math.max(0, at - 90), Math.min(at + 350, source.length()));
        if (!join.find()) return;
        String arg = "arguments[" + join.group(2) + "]";
        String loop = "if(typeof " + arg + "===\"string\"){var kkParts=" + arg + ".split(\"/\");"
                + "for(var kkI=0;kkI<kkParts.length;kkI++)" + join.group(1) + ".push(kkParts[kkI])}"
                + "else " + join.group(4);
        edits.replace(join.start(4), join.end(4), loop);
    }

    // Only replace the path search. Let the reader classify numeric, text
    // and missing targets, and keep its original find as the fallback.
    private static void lookupChapter(String source, Edits edits) {
        String split = ".split(\"/\")[1]===";
        int at = source.indexOf(split);
        if (at < 0 || source.indexOf(split, at + 1) >= 0) return;
        int start = source.lastIndexOf("key:\"get\",value:", at);
        if (start < 0 || at - start > 220) return;
        Matcher get = InlinePatterns.GET_CHAPTER.matcher(source).region(start, Math.min(source.length(), at + 96));
        if (!get.lookingAt()) return;
        edits.insert(get.start(2), "(typeof this.kitkatFind===\"function\"&&this.kitkatFind.owner===this"
                + "&&this.kitkatFind.items===this.items&&this.items.find===Array.prototype.find"
                + "?this.kitkatFind(" + get.group(1) + "):");
        edits.insert(get.end(2), ")");
    }

    // A downloaded reader shares one scheduler for scroll and non-scroll
    // updates. Change only the delay in its idle, measured update. Preserve
    // pending events, deadline merging, timer arming and the returned promise.
    private static void finishLocation(String source, int at, Edits edits) {
        if (at < 0) return;
        int start = at + MethodOffsets.RELOCATED.length();
        Matcher m = InlinePatterns.SCHEDULE.matcher(source).region(start, Math.min(start + 768, source.length()));
        if (!m.lookingAt()) return;
        String flag = m.group(1);
        edits.replace(m.start(4), m.end(4), "(" + flag + "===false&&typeof this.kitkatReady===\"function\""
                + "&&this.kitkatReady.locations===this&&this.kitkatReady()?0:250)");
    }

    // The reader spreads a private Set after each font declaration. Its
    // iterator shim is costly on KitKat. Keep the assignment and a fresh
    // ordered array on every pass, including duplicate declarations.
    private static void snapshotFamilies(String source, int start, Edits edits) {
        if (start < 0) return;
        int end = source.indexOf("},{key:", start);
        if (end < 0 || end - start > 6000) return;
        Matcher set = InlinePatterns.FAMILY_SET.matcher(source).region(start, end);
        if (!set.lookingAt()) return;
        Matcher spread = InlinePatterns.FAMILY_SPREAD.matcher(source).region(set.end(), end);
        if (!spread.find() || !set.group(1).equals(spread.group(3))
                || !set.group(2).equals(spread.group(2))) return;
        int from = spread.start(7), to = spread.end(7);
        String argument = spread.group(6);
        if (!spread.find()) edits.replace(from, to, "(function(s){"
                + "if(!(s instanceof Set)||typeof Symbol===\"undefined\"||!Symbol.iterator"
                + "||s[Symbol.iterator]!==Set.prototype.values||s.forEach!==Set.prototype.forEach)"
                + "return Array.from(s);var a=[];s.forEach(function(v){a.push(v)});return a})("
                + argument + ")");
    }

    // Keep the chapter's original queries, callbacks and image waits. A
    // native NodeList can use the same indexed snapshot as the style loop.
    private static void snapshotNodes(String source, int start, int linkStart, Edits edits) {
        if (start < 0 || source.contains("kkNodes")) return;
        int end = source.indexOf("},{key:", start);
        if (end < 0 || end - start > 5200) return;
        // The two readers lower their generators differently. Find the
        // chapter receiver and its XML lookup, independent of the iterator.
        int body = source.indexOf("(){var ", start);
        int head = source.indexOf("=this.xml.querySelector(\"head\")", start);
        if (body < 0 || head < body || head - body > 160 || head >= end
                || !source.substring(body, head).contains("=this;return ")) return;

        String[] queries = {"\"img\"", "\"script\"", "\"script\"", "\"style\"",
                "'[role=\"dialog\"]'", "\"img\"", "\"a\""};
        int[] sites = new int[queries.length];
        Matcher call = InlinePatterns.NODE_LIST.matcher(source).region(head, end);
        for (int i = 0; i < sites.length; i++) {
            if (!call.find() || !queries[i].equals(call.group(2))) return;
            sites[i] = call.start(1);
        }
        if (call.find()) return;
        String local = "var kkNodes=this.api&&this.api.kitkatScope&&this.api.kitkatScope.nodes;";
        String copy = "(kkNodes||Array.from)";
        edits.insert(body + "(){".length(), local);
        for (int at : sites) edits.replace(at, at + "Array.from".length(), copy);

        if (linkStart < 0) return;
        end = source.indexOf("},{key:", linkStart);
        if (end < 0 || end - linkStart > 700) return;
        Matcher links = InlinePatterns.LINK_LIST.matcher(source).region(linkStart, end);
        if (!links.find()) return;
        edits.insert(linkStart + MethodOffsets.LINKS.length(), local);
        edits.replace(links.start(2), links.end(2), copy);
        edits.replace(links.start(4), links.end(4), copy);
    }

    private static void reuseImage(String source, int append, Edits edits) {
        if (append < 0) return;
        int insert = source.indexOf("insertAdjacentHTML(\"beforeend\",", append);
        int img = source.indexOf("querySelectorAll(\"img\")", insert);
        if (insert < append || img < insert || img - append > 5000) return;
        int limit = source.indexOf("querySelectorAll(\"a\")", img);
        if (limit < 0 || limit - img > 550) return;
        Matcher match = InlinePatterns.IMAGE.matcher(source).region(img, limit);
        if (!match.find()) return;
        int start = match.start(), end = match.end();
        String image = match.group(2), helper = image + ".ownerDocument.kitkatImage";
        if (match.find()) return;
        edits.insert(start, "(" + helper + "&&" + helper + "(" + image + ")||");
        edits.insert(end, ")");

        // After the actual image waits and link setup, the saved-width path
        // needs no extra timer before _paginated. Match the Promise's own
        // resolve parameter and the same contents node, never a global timer.
        // An earlier insertion may add chapter styles to the document head.
        int bodyInsert = source.lastIndexOf("insertAdjacentHTML(\"beforeend\",", img);
        Matcher promise = InlinePatterns.APPEND.matcher(source).region(append, bodyInsert);
        Matcher links = InlinePatterns.AFTER_LINKS.matcher(source).region(img, Math.min(source.length(), limit + 200));
        if (!promise.find() || !links.find()) return;
        String contents = promise.group(2), resolve = promise.group(1);
        if (!contents.equals(links.group(1)) || !resolve.equals(links.group(4))
                || !source.startsWith(contents + ".", bodyInsert - contents.length() - 1)) return;
        int timer = links.start(3), timerEnd = links.end(3);
        if (promise.find() || links.find()) return;
        String ready = contents + ".ownerDocument.kitkatPageSizesReady";
        edits.insert(timer, "(" + ready + "&&" + ready + "()?" + resolve + "():");
        edits.insert(timerEnd, ")");
    }
}
