package me.hegelty.morphe.locale

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val delegate = "Landroidx/appcompat/app/AppCompatDelegateImpl;"
private const val configuration = "Landroid/content/res/Configuration;"
private const val localeList = "Landroidx/core/os/LocaleListCompat;"
private const val localeType = "Ljava/util/Locale;"
private const val api21 = "Landroidx/appcompat/app/AppCompatDelegateImpl\$Api21Impl;"
private const val sdkField = "Landroid/os/Build\$VERSION;->SDK_INT:I"

val configurationLocalesPatch = patch(
    name = "Restore KitKat configuration locales",
    default = false,
    description = "Restore the API 19 locale path in an editable AppCompat getConfigurationLocales method.",
) {
    execute {
        val target = mutableClassDefByOrNull(delegate) ?: error("Missing $delegate in the input DEX")
        val method = target.methods.singleOrNull {
            it.name == "getConfigurationLocales" && it.parameterTypes == listOf(configuration) &&
                it.returnType == localeList && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: error("Missing getConfigurationLocales(Configuration): LocaleListCompat")
        val body = checkNotNull(method.implementation) { "Missing method body" }
        val calls = body.instructions.mapNotNull {
            (it as? ReferenceInstruction)?.reference as? MethodReference
        }
        check(calls.none {
            it.definingClass == localeList && it.name == "create" && it.parameterTypes == listOf("[$localeType") &&
                it.returnType == localeList
        }) { "The method already contains the single-locale fallback" }
        check(calls.any {
            it.name == "toLanguageTag" && it.returnType == "Ljava/lang/String;" &&
                ((it.definingClass == localeType && it.parameterTypes.isEmpty()) ||
                 (it.definingClass == api21 && it.parameterTypes == listOf(localeType)))
        } && calls.any {
            it.definingClass == localeList && it.name == "forLanguageTags" &&
                it.parameterTypes == listOf("Ljava/lang/String;") && it.returnType == localeList
        }) { "Unrecognized AppCompat language-tag conversion" }
        // v0 and v1 are locals. The last two registers hold the receiver and Configuration.
        check(body.registerCount >= 4) { "Expected two scratch registers before the parameters" }
        method.addInstructions(0, """
            sget v0, $sdkField
            const/16 v1, 0x15
            if-ge v0, v1, :original
            move-object/from16 v0, p1
            iget-object v0, v0, $configuration->locale:$localeType
            filled-new-array {v0}, [$localeType
            move-result-object v0
            invoke-static {v0}, $localeList->create([$localeType)$localeList
            move-result-object v0
            return-object v0
        """.trimIndent(), ExternalLabel("original", body.instructions.first()))
    }
}
