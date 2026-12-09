package androidx.appcompat.app;

import java.util.Locale;

public final class LocaleFixtureBridge {
    private LocaleFixtureBridge() {}

    public static String readTag(Locale locale) {
        return AppCompatDelegateImpl.Api21Impl.toLanguageTag(locale);
    }
}
