package me.hegelty.morphe.locale

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val owner = "Landroidx/appcompat/app/AppCompatDelegateImpl\$Api21Impl;"
private const val locale = "Ljava/util/Locale;"
private const val string = "Ljava/lang/String;"
private const val extension = "Lme/hegelty/compat/locale/LanguageTags;"

private object BundleResources

val localeCallPatch = patch(
    name = "Backport AppCompat Locale call",
    default = false,
    description = "Redirect the public AppCompat API 21 helper to a KitKat-compatible language tag conversion.",
) {
    extendWith(java.util.function.Supplier {
        checkNotNull(BundleResources::class.java.getResourceAsStream("/locale-extension.dex"))
    })
    execute {
        val target = mutableClassDefByOrNull(owner) ?: error("0 replacements: missing $owner")
        val method = target.methods.singleOrNull {
            it.name == "toLanguageTag" && it.parameterTypes == listOf(locale) &&
                it.returnType == string && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: error("0 replacements: expected one static $owner->toLanguageTag($locale)$string")
        val instructions = method.implementation?.instructions ?: error("0 replacements: no method body")
        val matches = instructions.withIndex().filter { (_, instruction) ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL || instruction !is Instruction35c ||
                instruction.registerCount != 1) return@filter false
            val ref = instruction.reference as? MethodReference ?: return@filter false
            ref.definingClass == locale && ref.name == "toLanguageTag" &&
                ref.parameterTypes.isEmpty() && ref.returnType == string
        }
        check(matches.size == 1) { "0 replacements: expected one direct platform call, found ${matches.size}" }
        val (index, instruction) = matches.single()
        val receiver = (instruction as Instruction35c).registerC
        method.replaceInstruction(index, "invoke-static {v$receiver}, $extension->toCompatLanguageTag($locale)$string")
        println("Locale call replacements: 1 ($owner at instruction $index)")
    }
}
