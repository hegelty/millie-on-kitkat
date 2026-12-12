package me.hegelty.kitkatwrapper;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Limit the number of chapters competing with input on a single KitKat core. */
final class EpubLayoutBatch {
    // The inline reader groups a tenth of the spine, clamped to 1..5.
    // Bundled and downloaded copies have different minified variable names.
    private static final Pattern LAYOUT_BATCH = Pattern.compile(
            "Math\\.min\\(Math\\.max\\(Math\\.floor\\(([a-zA-Z_$])\\.length/10\\),1\\),(5)\\)");
    private static final Pattern INIT = Pattern.compile(
            "Promise\\.all\\(this\\.spine\\.map\\(function\\(([a-zA-Z_$])\\)\\{return \\1\\._init\\(\\)\\}\\)\\)");
    private static final Pattern SCOPE = Pattern.compile(
            "var ([a-zA-Z_$])=[a-zA-Z_$]\\.ownerNode\\.dataset\\.title;if\\(\\1\\)\\{var [^;]{1,140};"
                    + "for\\(var ([a-zA-Z_$]) in ([a-zA-Z_$])\\)\\{var ([a-zA-Z_$])=\\3\\[\\2\\],([a-zA-Z_$])=\\4\\.style;");
    private static final Pattern IMAGE = Pattern.compile(
            "([a-zA-Z_$][a-zA-Z0-9_$]*)\\(([a-zA-Z_$][a-zA-Z0-9_$]*)\\.getAttribute\\(\"src\"\\)\\)");
    private static final Pattern APPEND = Pattern.compile(
            "new Promise\\(function\\(([\\w$]+),[\\w$]+\\)\\{var ([\\w$]+)=([\\w$]+)\\.DOM\\.contents;\\3\\.queue\\.enqueue\\(");
    private static final Pattern AFTER_LINKS = Pattern.compile(
            "Array\\.from\\(([\\w$]+)\\.querySelectorAll\\(\"a\"\\)\\)\\.forEach\\(function\\(([\\w$]+)\\)\\{"
                    + "return \\2\\.setAttribute\\(\"tabIndex\",\"-1\"\\)\\}\\),(setTimeout\\(([\\w$]+),1\\));case ");
    private EpubLayoutBatch() {}

    // All locations refer to the input. Each intermediate copy of a real
    // reader used to create another ~810 KiB UTF-16 string on Dalvik.
    private static final class Edits {
        private final TreeMap<Integer, String> insertions = new TreeMap<>();

        void insert(int position, String text) {
            insertions.put(position, text);
        }

        String apply(String source, int bound) {
            StringBuilder out = new StringBuilder(source.length() + 512);
            insertions.put(bound, "1");
            int from = 0;
            for (Map.Entry<Integer, String> entry : insertions.entrySet()) {
                int to = entry.getKey();
                out.append(source, from, to).append(entry.getValue());
                // Only the single digit limiting the batch replaces input.
                from = to == bound ? to + 1 : to;
            }
            return out.append(source, from, source.length()).toString();
        }
    }

    static String rewrite(String source) {
        Matcher batch = LAYOUT_BATCH.matcher(source);
        if (!batch.find()) return source;
        int bound = batch.start(2);
        String order = batch.group(1);
        int formula = batch.start(), formulaEnd = batch.end();
        int spine = source.lastIndexOf(batch.group(1) + "=this.spine.items.slice()", batch.start());
        if (spine < 0 || batch.start() - spine > 256) return source;
        if (batch.find()) return source;
        Edits edits = new Edits();
        Matcher init = INIT.matcher(source);
        if (!init.find()) return edits.apply(source, bound);
        int start = init.start(), end = init.end();
        int container = source.lastIndexOf("._initContainer(", start);
        if (container < 0 || start - container > 160 || end > spine || init.find()) return edits.apply(source, bound);
        // Keep the viewer's actual sorted order for the bounded read-ahead.
        edits.insert(start, "(this.kitkatPrepareSpine&&this.kitkatPrepareSpine()||");
        edits.insert(end, ")");
        edits.insert(formula, "(this.kitkatPlan&&this.kitkatPlan(" + order + "),");
        edits.insert(formulaEnd, ")");
        reuseImage(source, edits);
        Matcher scope = SCOPE.matcher(source);
        if (!scope.find()) return edits.apply(source, bound);
        int at = scope.end();
        int method = source.lastIndexOf("key:\"_scopedLinks\"", at);
        String call = "if(this.kitkatScope&&this.kitkatScope(" + scope.group(4) + "," + scope.group(1) + "))continue;";
        if (method >= 0 && at - method <= 650 && !scope.find()) edits.insert(at, call);
        return edits.apply(source, bound);
    }

    private static void reuseImage(String source, Edits edits) {
        int append = source.indexOf("key:\"_appendContents\"");
        int insert = source.indexOf("insertAdjacentHTML(\"beforeend\",", append);
        int img = source.indexOf("querySelectorAll(\"img\")", insert);
        if (append < 0 || insert < append || img < insert || img - append > 5000) return;
        int limit = source.indexOf("querySelectorAll(\"a\")", img);
        if (limit < 0 || limit - img > 550 || source.indexOf("key:\"_appendContents\"", append + 1) >= 0) return;
        Matcher match = IMAGE.matcher(source).region(img, limit);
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
        Matcher promise = APPEND.matcher(source).region(append, bodyInsert);
        Matcher links = AFTER_LINKS.matcher(source).region(img, Math.min(source.length(), limit + 200));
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
