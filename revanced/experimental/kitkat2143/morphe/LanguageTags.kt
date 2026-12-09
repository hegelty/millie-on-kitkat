@file:JvmName("LanguageTags")

package me.hegelty.compat.locale

import android.os.Build
import java.util.Locale

/** The KitKat fallback matches the proposed Kotlin extension, including variant spelling. */
fun Locale.toCompatLanguageTag(): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) return toLanguageTag()
    val language = when (this.language) {
        "iw" -> "he"
        "ji" -> "yi"
        "in" -> "id"
        "" -> "und"
        else -> this.language
    }
    return buildString {
        append(language)
        if (country.isNotEmpty()) append("-").append(country)
        if (variant.isNotEmpty()) append("-").append(variant)
    }
}
