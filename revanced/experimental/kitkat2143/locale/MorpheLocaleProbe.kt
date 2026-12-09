import app.morphe.patcher.Patcher
import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.currentPatcherVersion
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

fun main(args: Array<String>) {
    val methods = listOf("Landroidx/appcompat/app/AppCompatDelegateImpl;",
        "Landroidx/appcompat/app/AppCompatDelegateImpl\$Api21Impl;")
    val inspect = patch(name = "Inspect public Locale calls") {
        execute {
            val found = methods.map { classDefByOrNull(it) != null }
            var classCount = 0
            var invokeCount = 0
            var inApi21 = 0
            classDefForEach { c ->
                classCount++
                for (m in c.methods) {
                    val instructions = m.implementation?.instructions ?: continue
                    for (ins in instructions) {
                        if (!ins.opcode.toString().startsWith("INVOKE_")) continue
                        val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (ref.definingClass == "Ljava/util/Locale;" && ref.name == "toLanguageTag" &&
                            ref.parameterTypes.isEmpty() && ref.returnType == "Ljava/lang/String;") {
                            invokeCount++
                            if (c.type == methods[1]) inApi21++
                        }
                    }
                }
            }
            println("classes=$classCount delegate=${found[0]} api21=${found[1]} invokes=$invokeCount api21Invokes=$inApi21")
        }
    }
    val tmp = Files.createTempDirectory("morphe-patch-inspect").toFile()
    try {
        println("Patcher=$currentPatcherVersion")
        Patcher(PatcherConfig(File(args.single()), tmp)).use { engine ->
            engine += setOf(inspect)
            runBlocking { engine().collect { result -> result.exception?.let { throw it } } }
        }
    } finally { tmp.deleteRecursively() }
}
