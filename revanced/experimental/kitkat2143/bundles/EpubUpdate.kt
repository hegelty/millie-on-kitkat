package me.hegelty.kitkat2143

import java.security.MessageDigest

internal const val patchName = "Millie KitKat EPUB update"
internal const val description = "2.14.3.0 카르타 G 시험판의 EPUB 배치와 페이지 전환을 갱신합니다. 공식 원본에는 적용할 수 없습니다."
private const val runtime = "classes2.dex"
private const val opacityPath = "lib/armeabi-v7a/libframeopacity.so"
private const val opacityHash = "21423094818167abc78866c498cc22ea0ef5cde7559c66b0fbdd7a8185c75427"

private object OpacityPayload {
    fun add(read: (String) -> ByteArray?): Pair<String, ByteArray> {
        require(read(opacityPath) == null) { "Frame opacity library already present" }
        val name = "epub2143/files/$opacityPath.bin"
        val bytes = checkNotNull(javaClass.classLoader!!.getResourceAsStream(name)) {
            "Missing frame opacity library"
        }.use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        require(digest == opacityHash) { "Unexpected frame opacity library" }
        return opacityPath to bytes
    }
}

// Both profiles produce the same manifest, without the diagnostic activity.
internal fun update(read: (String) -> ByteArray?): Map<String, ByteArray> = mapOf(
    Delta.loginLayout(read),
    "AndroidManifest.xml" to Delta.apply(read("AndroidManifest.xml"), "manifest"),
    runtime to Delta.apply(read(runtime), "runtime"),
    "assets/kitkat-androidx.dex" to Delta.apply(read("assets/kitkat-androidx.dex"), "widgets"),
    "res/3K.xml" to Delta.apply(read("res/3K.xml"), "download"),
    "res/VS.xml" to Delta.apply(read("res/VS.xml"), "foldmark"),
    "res/yA.xml" to Delta.apply(read("res/yA.xml"), "close"),
    OpacityPayload.add(read),
) + Delta.scripts(read)
