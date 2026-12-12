package me.hegelty.kitkatwrapper;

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
    private static final int LIMIT = 1;

    private EpubLayoutBatch() {}

    static String rewrite(String source) {
        Matcher batch = LAYOUT_BATCH.matcher(source);
        if (!batch.find()) return source;
        int bound = batch.start(2);
        String order = batch.group(1);
        int formula = batch.start(), formulaEnd = batch.end();
        int spine = source.lastIndexOf(batch.group(1) + "=this.spine.items.slice()", batch.start());
        if (spine < 0 || batch.start() - spine > 256) return source;
        if (batch.find()) return source;
        String result = source.substring(0, bound) + LIMIT + source.substring(bound + 1);
        Matcher init = INIT.matcher(result);
        if (!init.find()) return result;
        int start = init.start(), end = init.end();
        int container = result.lastIndexOf("._initContainer(", start);
        if (container < 0 || start - container > 160 || end > spine || init.find()) return result;
        // Keep the viewer's actual sorted order for the bounded read-ahead.
        result = result.substring(0, start) + "(this.kitkatPrepareSpine&&this.kitkatPrepareSpine()||"
                + result.substring(start, end) + ")" + result.substring(end, formula)
                + "(this.kitkatPlan&&this.kitkatPlan(" + order + "),"
                + result.substring(formula, formulaEnd) + ")" + result.substring(formulaEnd);
        result = reuseImage(result);
        Matcher scope = SCOPE.matcher(result);
        if (!scope.find()) return result;
        int at = scope.end();
        int method = result.lastIndexOf("key:\"_scopedLinks\"", at);
        String call = "if(this.kitkatScope&&this.kitkatScope(" + scope.group(4) + "," + scope.group(1) + "))continue;";
        if (method < 0 || at - method > 650 || scope.find()) return result;
        return result.substring(0, at) + call + result.substring(at);
    }

    private static String reuseImage(String source) {
        int append = source.indexOf("key:\"_appendContents\"");
        int insert = source.indexOf("insertAdjacentHTML(\"beforeend\",", append);
        int img = source.indexOf("querySelectorAll(\"img\")", insert);
        if (append < 0 || insert < append || img < insert || img - append > 5000) return source;
        int limit = source.indexOf("querySelectorAll(\"a\")", img);
        if (limit < 0 || limit - img > 550 || source.indexOf("key:\"_appendContents\"", append + 1) >= 0) return source;
        Matcher match = IMAGE.matcher(source).region(img, limit);
        if (!match.find()) return source;
        int start = match.start(), end = match.end();
        String image = match.group(2), helper = image + ".ownerDocument.kitkatImage";
        if (match.find()) return source;
        return source.substring(0, start) + "(" + helper + "&&" + helper + "(" + image + ")||"
                + source.substring(start, end) + ")" + source.substring(end);
    }
}
