import android.os.Build
import androidx.core.os.LocaleListCompat
import java.util.Locale

fun Locale.toCompatLanguageTag(): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        return this.toLanguageTag()
    }
    val language = when (this.language) {
        "iw" -> "he"
        "ji" -> "yi"
        "in" -> "id"
        "" -> "und"
        else -> this.language
    }
    val country = this.country
    val variant = this.variant
    return buildString {
        append(language)
        if (country.isNotEmpty()) append("-").append(country)
        if (variant.isNotEmpty()) append("-").append(variant)
    }
}

private fun directPlatform(locale: Locale): String = locale.toLanguageTag()

private fun checkCase(label: String, input: Locale, expectedKotlin: String, expectedAndroidX: String) {
    val kotlin = input.toCompatLanguageTag()
    val androidX = LocaleListCompat.create(input).toLanguageTags()
    println("$label | '$kotlin' | '$androidX'")
    check(kotlin == expectedKotlin && androidX == expectedAndroidX) { "Mismatch for $label" }
}

@Suppress("UNUSED_PARAMETER")
fun main(args: Array<String>) {
    check(Build.VERSION.SDK_INT == 19)
    checkCase("Korean", Locale.KOREA, "ko-KR", "ko-KR")
    checkCase("Hebrew", Locale("iw", "IL"), "he-IL", "iw-IL")
    checkCase("Yiddish", Locale("ji"), "yi", "ji")
    checkCase("Indonesian", Locale("in", "ID"), "id-ID", "in-ID")
    checkCase("German variant", Locale("de", "DE", "1901"), "de-DE-1901", "de-DE")
    checkCase("Multiple variants", Locale("sl", "SI", "rozaj_biske"), "sl-SI-rozaj_biske", "sl-SI")
    checkCase("Legacy Nynorsk", Locale("no", "NO", "NY"), "no-NO-NY", "no-NO")
    checkCase("Root", Locale.ROOT, "und", "")
    checkCase("Missing language", Locale("", "US"), "und-US", "-US")
    val current = Locale.getDefault()
    println("Device default | '${current.toCompatLanguageTag()}' | '${LocaleListCompat.create(current).toLanguageTags()}'")
    try {
        directPlatform(Locale.KOREA)
        error("Platform call unexpectedly resolved on API 19")
    } catch (expected: NoSuchMethodError) {
        println("Original direct call | NoSuchMethodError")
    }
    println("KitKat Kotlin/AndroidX comparison passed")
}
