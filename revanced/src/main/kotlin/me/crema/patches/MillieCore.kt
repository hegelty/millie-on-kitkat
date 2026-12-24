package me.crema.patches

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Existing reader asset format shared by the JVM and Android patchers. */
object MillieCore {
    private fun digest(bytes: ByteArray, algorithm: String) =
        MessageDigest.getInstance(algorithm).digest(bytes)

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    fun sha256(bytes: ByteArray) = hex(digest(bytes, "SHA-256"))
    private fun crc(bytes: ByteArray) = CRC32().apply { update(bytes) }.value
    private fun little(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun crypt(bytes: ByteArray, metadata: ByteArray, mode: Int): ByteArray =
        Cipher.getInstance("AES/CBC/NoPadding").run {
            init(mode, SecretKeySpec(metadata.copyOfRange(8, 40), "AES"),
                IvParameterSpec(metadata.copyOfRange(40, 56)))
            doFinal(bytes)
        }

    fun decodeAsset(asset: ByteArray): Pair<ByteArray, ByteArray> {
        require(asset.size >= 104 && (asset.size - 88) % 16 == 0) { "Invalid asset length" }
        val split = minOf(1024, asset.size - 88)
        val meta = asset.copyOfRange(split, split + 88)
        val padded = crypt(asset.copyOfRange(0, split) + asset.copyOfRange(split + 88, asset.size), meta, Cipher.DECRYPT_MODE)
        val size = little(meta).getInt(0)
        require(size > 0 && size <= padded.size && padded.size - size < 16) { "Invalid asset plaintext length" }
        require((size until padded.size).all { padded[it] == 32.toByte() }) { "Invalid asset padding" }
        val plain = padded.copyOf(size)
        require(hex(digest(plain, "MD5")) == String(meta.copyOfRange(56, 88), Charsets.US_ASCII)) { "Asset MD5 mismatch" }
        return plain to meta
    }

    fun encodeAsset(plain: ByteArray, template: ByteArray): ByteArray {
        val meta = decodeAsset(template).second.copyOf()
        require(plain.isNotEmpty())
        little(meta).putInt(0, plain.size)
        hex(digest(plain, "MD5")).toByteArray(Charsets.US_ASCII).copyInto(meta, 56)
        val padding = ByteArray((16 - plain.size % 16) % 16) { 32 }
        val ciphertext = crypt(plain + padding, meta, Cipher.ENCRYPT_MODE)
        val split = minOf(1024, ciphertext.size)
        return ciphertext.copyOfRange(0, split) + meta + ciphertext.copyOfRange(split, ciphertext.size)
    }
}
