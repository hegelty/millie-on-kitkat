@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches

import app.revanced.patcher.patch.PatchType
import app.revanced.patcher.patch.ResourcePatchBuilder
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool

private object PublicAppCompat

val primaryAppCompatPatch = ResourcePatchBuilder(PatchType.RAW_RESOURCE).let { builder ->
    builder.compatibleWith("kr.co.millie.eink" to setOf("2.14.3.0"))
    builder.dependsOn(millie2143KitKatPatch)
    builder.apply {
        val opcodes = Opcodes.forApi(19)
        val primary = get("classes.dex")
        val original = DexBackedDexFile(opcodes, primary.readBytes()).classes
        val payload = checkNotNull(PublicAppCompat::class.java.getResourceAsStream("/kitkat2143/appcompat19.bin"))
        val library = payload.use { DexBackedDexFile(opcodes, it.readBytes()).classes }
        val combined = original.toList() + library.toList()
        check(combined.map { it.type }.distinct().size == combined.size) { "Duplicate primary DEX class" }
        val output = MemoryDataStore()
        try {
            DexPool.writeTo(output, ImmutableDexFile(opcodes, combined))
            primary.writeBytes(output.data)
        } finally {
            output.close()
        }
    }
    builder.build("Millie e-ink 2.14.3 primary AppCompat experiment",
        "Local API 19 experiment with the public AppCompat library in the primary DEX.", false)
}
