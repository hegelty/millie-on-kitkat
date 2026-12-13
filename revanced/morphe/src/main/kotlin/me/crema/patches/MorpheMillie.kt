@file:Suppress("DEPRECATION", "INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.rawResourcePatch
import java.io.File
import java.util.zip.ZipFile

private object MorphePayloads {
    fun read(name: String): ByteArray = checkNotNull(
        javaClass.classLoader!!.getResourceAsStream("millie/${name}"),
    ) { "Missing Millie patch payload: ${name}" }.use { it.readBytes() }
}

private val millieCompatibility = Compatibility(
    packageName = "kr.co.millie.eink",
    name = "Millie e-ink",
    description = "Millie e-ink 2.4.0.0 Android 4.4 compatibility",
    targets = listOf(AppTarget("2.4.0.0")),
)

private fun ResourcePatchContext.originalApk(): File {
    val field = javaClass.getDeclaredField("config").apply { isAccessible = true }
    return (field.get(this) as PatcherConfig).apkFile
}

private fun ResourcePatchContext.readRaw(name: String): ByteArray {
    val staged = get(name, false)
    if (staged.isFile) return staged.readBytes()
    return ZipFile(originalApk()).use { apk ->
        checkNotNull(apk.getEntry(name)) { "Missing APK entry: $name" }
        apk.getInputStream(apk.getEntry(name)).use { it.readBytes() }
    }
}

private fun ResourcePatchContext.existsRaw(name: String): Boolean =
    get(name, false).exists() || ZipFile(originalApk()).use { it.getEntry(name) != null }

val millieKitKatTlsPatchMorphe = rawResourcePatch(
    "Millie e-ink KitKat TLS",
    "TLS 관련 통신 오류를 수정하고, 업데이트 안내를 제거합니다.",
    true,
) {
    compatibleWith(millieCompatibility)
    execute {
        try {
            val manifest = readRaw("AndroidManifest.xml")
            val version = MillieCore.identifyVersion(manifest, MorphePayloads::read)
            val profile = MillieCore.inputProfile(version, MorphePayloads::read)
            for (index in version.dexCount + 1..9) {
                require(!existsRaw("classes$index.dex")) {
                    "Unexpected DEX layout for ${version.appVersion}"
                }
            }
            require(!existsRaw("lib/armeabi-v7a/libconscrypt_jni.so")) {
                "This APK already contains Conscrypt"
            }
            val files = profile.stringPropertyNames().associateWith {
                readRaw(it)
            }
            val changed = MillieCore.patch(files, MorphePayloads::read)
            changed.forEach { (name, bytes) ->
                get(name, false).apply {
                    parentFile?.mkdirs()
                    writeBytes(bytes)
                }
            }
        } catch (failure: Exception) {
            throw PatchException("Millie e-ink patch failed: ${failure.message}", failure)
        }
    }
}

val millieEpubTouchPatchMorphe = rawResourcePatch(
    "Millie e-ink EPUB touch",
    "터치 시 지연이 발생하는 문제를 수정합니다.",
    true,
) {
    compatibleWith(
        millieCompatibility.copy(targets = listOf(AppTarget("2.4.0.0"))),
    )
    dependsOn(millieKitKatTlsPatchMorphe)
    execute {
        try {
            val names = listOf("AndroidManifest.xml", "assets/classes.jet", "assets/classes3.jet")
            val files = names.associateWith { readRaw(it) }
            val changed = MillieCore.patchTouch(files, MorphePayloads::read)
            changed.forEach { (name, bytes) ->
                get(name, false).apply {
                    parentFile?.mkdirs()
                    writeBytes(bytes)
                }
            }
        } catch (failure: Exception) {
            throw PatchException("Millie e-ink EPUB touch patch failed: ${failure.message}", failure)
        }
    }
}
