package me.hegelty.kitkatwrapper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Limit the number of chapters competing with input on a single KitKat core. */
final class EpubLayoutBatch {
    // The inline reader groups a tenth of the spine, clamped to 1..5.
    // Bundled and downloaded copies have different minified variable names.
    private static final Pattern LAYOUT_BATCH = Pattern.compile(
            "Math\\.min\\(Math\\.max\\(Math\\.floor\\(([a-zA-Z_$])\\.length/10\\),1\\),(5)\\)");
    private static final int LIMIT = 1;

    private EpubLayoutBatch() {}

    static String rewrite(String source) {
        Matcher batch = LAYOUT_BATCH.matcher(source);
        if (!batch.find()) return source;
        int bound = batch.start(2);
        int spine = source.lastIndexOf(batch.group(1) + "=this.spine.items.slice()", batch.start());
        if (spine < 0 || batch.start() - spine > 256) return source;
        if (batch.find()) return source;
        return source.substring(0, bound) + LIMIT + source.substring(bound + 1);
    }
}
