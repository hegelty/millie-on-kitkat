package me.hegelty.kitkat2143

import java.io.DataInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

// This variant of MDLT01 reads arbitrary entries. The 0.2.7 implementation
// requires a DEX and links unrelated application-specific patch code.
internal object Delta {
    private const val READER = "assets/epubViewer/dist/eink_epubjs.js"
    private const val VIEWER = "assets/epubViewer/dist/app_eink.js"
    private const val INLINE = "assets/epubViewer/dist/app_eink_inline.js"
    private const val SEARCH = "assets/searchPage/live/assets/index-legacy.js"
    private const val ENTRY_LIMIT = 1024 * 1024

    private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    fun verifyPrimary(file: File) {
        require(file.isFile && file.length() == 179660L &&
            hash(file.readBytes()).joinToString("") { "%02x".format(it) } ==
                "dea05e2b8877710da960ea17d1298d806d4493b025228595f841c833b27601f9") {
            "Unexpected 2.14.3.0 primary DEX"
        }
    }

    private const val LOGIN = "res/1b.xml"

    fun loginLayout(read: (String) -> ByteArray?) = LOGIN to apply(read(LOGIN), "login")

    fun scripts(read: (String) -> ByteArray?): Map<String, ByteArray> {
        // The merged viewer uses both original scripts, before the reader becomes a marker.
        val reader = requireNotNull(read(READER)) { "Expected reader in input" }
        val viewer = requireNotNull(read(VIEWER)) { "Expected viewer in input" }
        require(reader.isNotEmpty() && viewer.isNotEmpty() && reader.size <= ENTRY_LIMIT - viewer.size) {
            "Unexpected EPUB script sizes"
        }
        val merged = apply(reader + viewer, "viewer")
        require(read(INLINE) == null) { "Unexpected inline viewer bridge in input" }
        return mapOf(
            SEARCH to apply(read(SEARCH), "search"),
            READER to apply(reader, "reader"),
            VIEWER to merged,
            INLINE to apply(merged, "inline"),
        )
    }

    fun apply(source: ByteArray?, resource: String): ByteArray {
        val limit = if (resource == "compat") 4 * ENTRY_LIMIT else ENTRY_LIMIT
        require(source != null && source.size in 1..limit) { "Expected $resource in input" }
        val stream = checkNotNull(javaClass.classLoader!!.getResourceAsStream("epub2143/$resource.delta.gz"))
        DataInputStream(GZIPInputStream(stream)).use { input ->
            fun read(size: Int) = ByteArray(size).also { input.readFully(it) }
            require(String(read(6), Charsets.US_ASCII) == "MDLT01") { "Unrecognized EPUB delta" }
            require(hash(source).contentEquals(read(32))) { "Unexpected or already updated $resource" }
            val expected = read(32)
            require(input.readInt() == source.size)
            val result = ByteArray(input.readInt().also { require(it in 1..limit) })
            var position = 0
            while (true) {
                val op = input.readUnsignedByte()
                if (op == 255) break
                require(op == 0 || op == 1)
                val offset = if (op == 0) input.readInt() else 0
                val size = input.readInt()
                require(size in 1..result.size - position)
                if (op == 0) {
                    require(offset in 0..source.size - size)
                    source.copyInto(result, position, offset, offset + size)
                } else input.readFully(result, position, size)
                position += size
            }
            require(input.read() == -1 && position == result.size && hash(result).contentEquals(expected)) {
                "Invalid EPUB update for $resource"
            }
            return result
        }
    }
}
