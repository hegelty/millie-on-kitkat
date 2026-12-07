@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches

import app.revanced.patcher.patch.PatchType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

fun main(args: Array<String>) {
    fun payload(name: String) = checkNotNull(MillieCore::class.java.classLoader.getResourceAsStream("millie/$name")).use { it.readBytes() }
    fun rejects(label: String, block: () -> Unit) {
        check(runCatching(block).isFailure) { "Expected rejection: $label" }
        println("PASS rejection: $label")
    }
    fun readApk(path: String): Map<String, ByteArray> = ZipFile(File(path)).use { zip ->
        val manifest = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
        val version = MillieCore.identifyVersion(manifest, ::payload)
        val names = MillieCore.inputProfile(version, ::payload).stringPropertyNames().toMutableSet()
        names += zip.entries().asSequence().map { it.name }.filter {
            Regex("classes\\d*\\.dex").matches(it) || it == "lib/armeabi-v7a/libconscrypt_jni.so"
        }.toList()
        names.associateWith { name -> zip.getInputStream(zip.getEntry(name)).use { it.readBytes() } }
    }
    check(millieKitKatTlsPatch.type == PatchType.RAW_RESOURCE)
    check(millieEpubTouchPatch.type == PatchType.RAW_RESOURCE)
    check(millieEpubTouchPatch.dependencies == setOf(millieKitKatTlsPatch))
    check(millieKitKatTlsPatch.use && millieEpubTouchPatch.use)
    val supported = setOf("kr.co.millie.eink" to setOf("2.4.0.0"))
    check(millieKitKatTlsPatch.compatiblePackages == supported)
    check(millieEpubTouchPatch.compatiblePackages == supported)
    println("PASS patch types, dependency, enabled defaults and 2.4-only compatibility")
    var rejectInput = false
    for (arg in args) {
        if (arg == "--reject") { rejectInput = true; continue }
        if (rejectInput) {
            val manifest = ZipFile(File(arg)).use { zip ->
                zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { it.readBytes() }
            }
            val files = mapOf("AndroidManifest.xml" to manifest)
            for (patch in listOf(MillieCore::patch, MillieCore::patchTouch)) {
                val error = runCatching { patch(files, ::payload) }.exceptionOrNull()
                check(error is IllegalArgumentException && error.message.orEmpty().startsWith("Unsupported manifest"))
            }
            println("PASS unsupported manifest rejected by both patches: ${File(arg).name}")
            continue
        }
        val files = readApk(arg)
        val version = MillieCore.identifyVersion(files.getValue("AndroidManifest.xml"), ::payload)
        val changed = MillieCore.patch(files, ::payload)
        val expected = mapOf(
            "classes.dex" to "25249d0440bf5bcb3eae79312ca7b4431a34607c716e24cf74fe1ae515c6a97d",
            "assets/m7a" to "431807dfb9a260fdb00fb8f6c90dc2ae56763cdaeef9d15d81a002aeed1408ee",
            "assets/agconfig" to "17c93273e292e30bbb160a8b687e90dad1aa646377c3f399a2a522f6cbfc51a0",
        )
        val nativePath = "lib/armeabi-v7a/libconscrypt_jni.so"
        check(changed.keys == expected.keys + nativePath + "assets/classes3.jet")
        // Golden values are from independently assembled and signed fixture APKs.
        for ((name, hash) in expected) check(MillieCore.sha256(changed.getValue(name)) == hash) { "Golden mismatch: $name" }
        check(MillieCore.sha256(changed.getValue(nativePath)) == "ea54515c67cd123fd33d398c036849de9a57e0c148052348e828aed6381d72d0")
        for (name in version.dexNames) MillieCore.validateDex(changed[name] ?: files.getValue(name))
        check("assets/classes.jet" !in changed)
        ZipInputStream(ByteArrayInputStream(MillieCore.decodeAsset(changed.getValue("assets/classes3.jet")).first)).use { zip ->
            check(zip.nextEntry.name == "classes.dex")
            check(MillieCore.sha256(zip.readBytes()) == "0f385db480ba8db79d261b6ba4f24ccce382267ee7d24cc78dce8e1f127833fb")
        }
        val touchChanged = MillieCore.patchTouch(files + changed, ::payload)
        check(touchChanged.keys == setOf("assets/classes.jet", "assets/classes3.jet"))
        rejects("touch before TLS dependency") { MillieCore.patchTouch(files, ::payload) }
        rejects("touch applied twice") { MillieCore.patchTouch(files + changed + touchChanged, ::payload) }
        ZipInputStream(ByteArrayInputStream(MillieCore.decodeAsset(touchChanged.getValue("assets/classes.jet")).first)).use { zip ->
            check(zip.nextEntry.name == "classes.dex")
            val dex = zip.readBytes()
            MillieCore.validateDex(dex)
            check(MillieCore.sha256(dex) == "a6ab3d58f8421571c07100089c346a094b3e70d70315e4ca159a92874db6d2db")
            check(zip.nextEntry == null)
        }
        ZipInputStream(ByteArrayInputStream(MillieCore.decodeAsset(touchChanged.getValue("assets/classes3.jet")).first)).use { zip ->
            check(zip.nextEntry.name == "classes.dex")
            val dex = zip.readBytes()
            MillieCore.validateDex(dex)
            check(MillieCore.sha256(dex) == "061a37336962409d781c608429cd738e99381b527b654310e839780e22eac80e")
            check(zip.nextEntry == null)
        }
        rejects("touch delta applied to wrong packed DEX") {
            MillieCore.patchPackedDex(files.getValue("assets/classes3.jet"),
                payload("${version.prefix}classes1.dex.delta.gz"))
        }
        val asset = files.getValue("assets/classes3.jet")
        val delta = payload("${version.prefix}classes3.dex.delta.gz")
        rejects("packed delta corruption") { MillieCore.patchPackedDex(asset, delta.copyOf(24)) }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("unexpected.dex")); zip.write(byteArrayOf(1)); zip.closeEntry()
        }
        rejects("unexpected packed ZIP entry") { MillieCore.patchPackedDex(MillieCore.encodeAsset(out.toByteArray(), asset), delta) }
        val module = files.getValue("assets/m7a")
        check(MillieCore.encodeAsset(MillieCore.decodeAsset(module).first, module).contentEquals(module))
        for (size in listOf(1, 16, 17, 1023, 1024, 1025)) {
            val sample = ByteArray(size) { (it * 17).toByte() }
            check(MillieCore.decodeAsset(MillieCore.encodeAsset(sample, module)).first.contentEquals(sample))
        }
        println("PASS ${version.appVersion}: golden outputs, DEX layout and asset round trips")
        for (name in files.keys) rejects("modified input: $name") {
            val damaged = files.getValue(name).copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            MillieCore.patch(files + (name to damaged), ::payload)
        }
        rejects("already patched APK") { MillieCore.patch(files + changed, ::payload) }
        rejects("extra DEX") { MillieCore.patch(files + ("classes${version.dexCount + 1}.dex" to byteArrayOf(1)), ::payload) }
        rejects("pre-existing Conscrypt") { MillieCore.patch(files + (nativePath to byteArrayOf(1)), ::payload) }
        rejects("truncated delta") { MillieCore.applyDelta(files.getValue("classes.dex"), payload("${version.prefix}classes.dex.delta.gz").copyOf(24)) }
        rejects("corrupt encrypted asset") { MillieCore.decodeAsset(module.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }) }
    }
    println("All core checks passed")
}
