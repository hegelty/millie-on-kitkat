@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches.tls23

import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.PatchType
import app.revanced.patcher.patch.ResourcePatchBuilder
import app.revanced.patcher.patch.ResourcePatchContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

private const val inputSha = "7661f8e7d3c42e60f9d0581dafafb86906f0ce23921fd20453bf2eec74ca8baa"
private const val library = "lib/armeabi-v7a/libconscrypt_jni.so"

private fun digest(input: InputStream): String = input.use {
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = it.read(buffer)
        if (n == -1) break
        md.update(buffer, 0, n)
    }
    md.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 255) }
}

private object Payload {
    fun read(name: String): ByteArray = checkNotNull(javaClass.classLoader!!.getResourceAsStream("tls23/$name"))
        .use { it.readBytes() }
}

private fun declareProvider(original: ByteArray): ByteArray {
    require(digest(original.inputStream()) == "68d9ff80cfba899dc915274da1b09a193ffe58c95d374ad928dbed2216b063ca")
    val edits = DataInputStream(Payload.read("provider.delta").inputStream())
    val result = ByteArrayOutputStream(6324)
    edits.use {
        while (edits.available() > 0) {
            when (edits.readUnsignedByte()) {
                0 -> {
                    val offset = edits.readUnsignedShort()
                    val size = edits.readUnsignedShort()
                    result.write(original, offset, size)
                }
                1 -> {
                    val literal = ByteArray(edits.readUnsignedShort())
                    edits.readFully(literal)
                    result.write(literal)
                }
                else -> error("Invalid manifest edit")
            }
            require(result.size() <= 6324)
        }
    }
    return result.toByteArray().also {
        require(digest(it.inputStream()) == "c4e7d99cb91ef93d6001b63ac9591db96474a3134641a736ebf1c30b9677bf5a")
    }
}

val kitKatTls23 = ResourcePatchBuilder(PatchType.RAW_RESOURCE).let { builder ->
    builder.compatibleWith("kr.co.millie.eink" to setOf("2.3.0.0"))
    builder.apply {
        try {
            // Patcher 22 has no public accessor for the complete input APK.
            // Pin the original signed archive, including its contents and signer.
            val sourceField = ResourcePatchContext::class.java.getDeclaredField("apkFile")
            sourceField.isAccessible = true
            val source = sourceField.get(this) as File
            require(digest(source.inputStream()) == inputSha) { "Expected the signed official Millie 2.3.0.0 APK" }
            val manifest = declareProvider(get("AndroidManifest.xml").readBytes())
            val additions = Payload.read("provider.dex")
            val native = Payload.read("libconscrypt_jni.so")
            require(digest(additions.inputStream()) == "f6926aac9b245e61c06c607a577ecea83548cf2b009785fc1e7c4d870a2a384c")
            require(digest(native.inputStream()) == "ea54515c67cd123fd33d398c036849de9a57e0c148052348e828aed6381d72d0")
            require(!get("classes2.dex").exists() && !get(library).exists())
            // Stage the original public SQLCipher JNI entry unchanged. This gives
            // RAW_RESOURCE a native-library directory without extracting the primary DEX yet.
            require(get("lib/armeabi-v7a/libsqlcipher.so").isFile)
            val out = checkNotNull(get().otherResources)
            out.resolve("AndroidManifest.xml").writeBytes(manifest)
            // Leave one raw input for the final resource compilation pass. It moves
            // this primary DEX into the same output as the new manifest and JNI entry.
            val primary = get("classes.dex")
            primary.writeBytes(PrimaryDex.merge(primary.readBytes(), additions))
            out.resolve(library).apply { parentFile.mkdirs(); writeBytes(native) }
        } catch (failure: Exception) {
            throw PatchException("Millie 2.3 KitKat TLS experiment failed: ${failure.message}", failure)
        }
    }
    builder.build("Millie e-ink 2.3 KitKat TLS experiment",
        "Android 4.4 ARMv7용 로컬 TLS 호환성 시험. 앱 프로세스에서 공식 Conscrypt 2.5.2를 등록합니다.", false)
}
