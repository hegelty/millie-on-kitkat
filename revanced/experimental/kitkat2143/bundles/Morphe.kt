@file:Suppress("DEPRECATION", "DEPRECATION_ERROR", "INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.hegelty.kitkat2143

import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.rawResourcePatch
import java.util.zip.ZipFile

val epubPatch = rawResourcePatch(patchName, description, false) {
    compatibleWith(Compatibility(
        packageName = "kr.co.millie.eink",
        name = "Millie e-ink",
        targets = listOf(AppTarget("2.14.3.0")),
    ))
    execute {
        require(!get("classes3.dex").exists())
        val primary = get("classes.dex")
        Delta.verifyPrimary(primary)
        if (stock) {
            // Desktop 2.6.3 routes manifest/res paths through a decoded view
            // absent in raw mode. Read just the original entries from the
            // patcher's input APK. Keep all writes in the raw staging root.
            val field = javaClass.getDeclaredField("config").apply { isAccessible = true }
            val config = field.get(this) as PatcherConfig
            val changes = ZipFile(config.apkFile).use { input ->
                update { name ->
                    input.getEntry(name)?.let { entry ->
                        require(entry.size in 1..8_388_608)
                        input.getInputStream(entry).use { it.readBytes() }
                    }
                }
            }
            val root = primary.parentFile
            changes.forEach { (path, data) ->
                root.resolve(path).apply { parentFile.mkdirs(); writeBytes(data) }
            }
        } else {
            val changes = update { path ->
                get(path).takeIf { it.isFile }?.also { require(it.length() <= 1_048_576) }?.readBytes()
            }
            changes.forEach { (path, data) -> get(path).writeBytes(data) }
        }
    }
}
