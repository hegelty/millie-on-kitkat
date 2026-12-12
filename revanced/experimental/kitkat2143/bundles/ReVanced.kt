@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.hegelty.kitkat2143

import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.PatchType
import app.revanced.patcher.patch.ResourcePatchBuilder
import app.revanced.patcher.patch.bytecodePatch

private val raw = ResourcePatchBuilder(PatchType.RAW_RESOURCE).let { builder ->
    builder.compatibleWith("kr.co.millie.eink" to setOf("2.14.3.0"))
    builder.apply {
        try {
            require(!get("classes3.dex").exists())
            val changes = update { name ->
                get(name).takeIf { it.isFile }?.also { require(it.length() <= 8_388_608) }?.readBytes()
            }
            // CLI 6 excludes binary XML from the raw input directory.
            // Stage classes.dex after getting the raw output for the final pass.
            val output = if (stock) checkNotNull(get().otherResources) else null
            Delta.verifyPrimary(get("classes.dex"))
            changes.forEach { (path, data) ->
                val dest = output?.resolve(path) ?: get(path, false)
                dest.parentFile.mkdirs()
                dest.writeBytes(data)
            }
        } catch (problem: Exception) {
            throw PatchException("Millie EPUB update failed: ${problem.message}", problem)
        }
    }
    builder.build(null, null, false)
}

// CLI 6 compiles a second copy of the APK classes even in raw mode.
// Once both raw DEX files are staged, omit only the redundant compiler input.
val epubPatch = bytecodePatch(patchName, description, false) {
    compatibleWith("kr.co.millie.eink" to setOf("2.14.3.0"))
    dependsOn(raw)
    apply { classDefs.clear() }
}
