@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.crema.patches

import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.PatchType
import app.revanced.patcher.patch.ResourcePatchBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Adler32

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

// Only the unmodified 2.2 release has this method at this offset.
private const val manifestSha256 = "2257726b8b10f6e1d9ddad66ba66b5fbaa7fbcb0a7ef68bdfd0298d67a40b85b"
private const val inputSha256 = "7cd6af768b3c8675631cf8375bb9b19eadd81b1a576e2f4bb625a7ca562a1cf1"
private const val outputSha256 = "4a52020a2fdefa630745b017d76b96efa0f6631342a217810a4f4702b490ba33"
private const val methodOffset = 0x41159c

val millie22DalvikPatch = ResourcePatchBuilder(PatchType.RAW_RESOURCE).let { builder ->
    builder.compatibleWith("kr.co.millie.eink" to setOf("2.2.0.0"))
    builder.apply {
        try {
            require(sha256(get("AndroidManifest.xml").readBytes()) == manifestSha256) {
                "Expected the official 2.2.0.0 manifest"
            }
            // Extract every sibling DEX as a raw resource. Otherwise CLI 6 reassembles
            // the unclaimed DEX files and changes class placement on legacy multidex.
            for (sibling in listOf("classes.dex", "classes2.dex", "classes3.dex", "classes5.dex")) {
                require(get(sibling).isFile) { "Missing 2.2.0.0 DEX: $sibling" }
            }
            val dex = get("classes4.dex").readBytes()
            require(sha256(dex) == inputSha256) { "Expected the original 2.2.0.0 classes4.dex" }

            // CoroutineId$$ExternalSyntheticBackport0.m()I calls the API 30 IBinder
            // interface method returning MAX_IPC_SIZE (64 KiB). Dalvik rejects the
            // entire class on verification, including otherwise usable overloads.
            // const v0, 65536; nop. The existing return v0 and other methods stay intact.
            byteArrayOf(0x14, 0, 0, 0, 1, 0, 0, 0).copyInto(dex, methodOffset)
            val sha1 = MessageDigest.getInstance("SHA-1")
            sha1.update(dex, 32, dex.size - 32)
            sha1.digest().copyInto(dex, 12)
            val adler = Adler32()
            adler.update(dex, 12, dex.size - 12)
            ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN).putInt(8, adler.value.toInt())
            check(sha256(dex) == outputSha256) { "Unexpected modified DEX" }
            get("classes4.dex", false).writeBytes(dex)
        } catch (failure: Exception) {
            throw PatchException("Millie 2.2 Dalvik patch failed: ${failure.message}", failure)
        }
    }
    builder.build(
        "Millie e-ink 2.2 Dalvik",
        "Android 4.4에서 밀리 2.2의 코루틴 보조 클래스 로딩 오류를 수정합니다.",
        false,
    )
}
