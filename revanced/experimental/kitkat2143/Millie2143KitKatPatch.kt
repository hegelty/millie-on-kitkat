@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches

import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.PatchType
import app.revanced.patcher.patch.ResourcePatchBuilder
import java.security.MessageDigest

private const val manifestHash = "d63ba150ccc56549a977638e35276dafc76bd564747abbec53cd5127f25d856d"
private const val kitKatManifestHash = "19bebce20020df81e2fdf75ef3b4ac35d701934529f8ccda0a9c8a20735c3a51"
private const val dexHash = "dea05e2b8877710da960ea17d1298d806d4493b025228595f841c833b27601f9"
private const val originalLibraryHash = "b0406beaa5cbe907368716099c804af3ee9a746a798199684f4ed42a3bc45e30"
private const val kitKatLibraryHash = "76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f"
private const val libraryPath = "lib/armeabi-v7a/libsqlcipher.so"

private fun sha256(data: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

private object KitKatLibrary {
    fun load() = checkNotNull(javaClass.classLoader!!.getResourceAsStream("kitkat2143/libsqlcipher.so")) {
        "Missing API 19 SQLCipher payload"
    }.use { it.readBytes() }
}

val millie2143KitKatPatch = ResourcePatchBuilder(PatchType.RAW_RESOURCE).let { builder ->
    builder.compatibleWith("kr.co.millie.eink" to setOf("2.14.3.0"))
    builder.apply {
        try {
            val manifest = get("AndroidManifest.xml").readBytes()
            require(sha256(manifest) == manifestHash) { "Expected the official 2.14.3.0 manifest" }
            require(sha256(get(libraryPath).readBytes()) == originalLibraryHash) {
                "Expected the official 2.14.3.0 ARMv7 SQLCipher library"
            }
            val library = KitKatLibrary.load()
            check(sha256(library) == kitKatLibraryHash) { "Unexpected API 19 SQLCipher payload" }

            // The verified binary XML stores android:minSdkVersion's integer data here.
            // The output hash also pins every other manifest attribute.
            manifest[4272] = 19
            check(sha256(manifest) == kitKatManifestHash) { "Unexpected API 19 manifest" }
            // Patcher 22 excludes AndroidManifest.xml from its raw input directory.
            // Use the raw output returned by the resource compiler. Leave classes.dex
            // for its final pass so the packager merges this directory into the APK.
            val rawOutput = checkNotNull(get().otherResources) { "Missing raw resource output" }
            // Claim the original DEX as a raw entry so CLI 6 does not reassemble it.
            require(sha256(get("classes.dex").readBytes()) == dexHash && !get("classes2.dex").exists()) {
                "Unexpected DEX layout for the original 2.14.3.0 APK"
            }
            rawOutput.resolve("AndroidManifest.xml").writeBytes(manifest)
            rawOutput.resolve(libraryPath).writeBytes(library)
        } catch (failure: Exception) {
            throw PatchException("Millie 2.14.3 KitKat experiment failed: ${failure.message}", failure)
        }
    }
    builder.build(
        "Millie e-ink 2.14.3 KitKat experiment",
        "로컬 호환성 시험용. 최소 API를 19로 낮추고 ARMv7 SQLCipher를 교체합니다. KitKat에서는 로그인 전 Locale 오류가 남습니다.",
        false,
    )
}
