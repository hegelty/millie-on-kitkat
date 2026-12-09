import com.ibm.icu.util.ULocale;
import java.util.Locale;

/** Runs in an isolated Android VM with ICU4J on the same classpath. */
public final class LocaleCompatProbe {
    private static String direct(Locale locale) {
        return locale.toLanguageTag();
    }

    private static void check(boolean reference, String label, Locale locale, String expected) {
        String tag = reference ? direct(locale) : ULocale.forLocale(locale).toLanguageTag();
        System.out.println(label + " -> " + tag);
        if (!expected.equals(tag)) {
            throw new AssertionError(label + " expected " + expected);
        }
    }

    public static void main(String[] args) {
        boolean reference = args.length == 1 && "reference".equals(args[0]);
        if (!reference) checkPlatformMethod();
        check(reference, "Korea", Locale.KOREA, "ko-KR");
        check(reference, "US", Locale.US, "en-US");
        check(reference, "German variant", new Locale("de", "DE", "1901"), "de-DE-1901");
        check(reference, "Hebrew legacy language", new Locale("iw", "IL"), "he-IL");
        check(reference, "Root", Locale.ROOT, "und");
        System.out.println("Locale checks passed");
    }

    private static void checkPlatformMethod() {
        if (android.os.Build.VERSION.SDK_INT != 19) throw new AssertionError("Needs API 19");
        try {
            direct(Locale.US);
            throw new AssertionError("Expected missing method on API 19");
        } catch (NoSuchMethodError e) {
            System.out.println("java.util.Locale.toLanguageTag -> NoSuchMethodError");
        }
    }
}
