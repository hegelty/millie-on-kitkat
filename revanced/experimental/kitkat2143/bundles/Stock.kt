package me.hegelty.kitkat2143

import java.security.MessageDigest
import java.util.Properties

internal const val patchName = "Millie KitKat reader experiment"
internal const val description = "공식 2.14.3.0에서 API 19와 EPUB 호환성을 시험합니다. 원본 키 정책을 유지하며 KitKat 로그인은 지원하지 않습니다."
internal const val stock = true

private object Inputs {
    fun read(key: String): ByteArray =
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("epub2143/$key")).use { it.readBytes() }

    val hashes = Properties().apply { load(read("payload.properties").inputStream()) }
    fun checkHash(key: String, bytes: ByteArray) {
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(actual == hashes.getProperty(key)) { "Unexpected or already updated $key" }
    }
}

internal fun update(read: (String) -> ByteArray?): Map<String, ByteArray> {
    val changed = mutableMapOf(
        "AndroidManifest.xml" to Delta.apply(read("AndroidManifest.xml"), "manifest"),
        "assets/epubViewer/dist/app_eink.js" to Delta.apply(read("assets/epubViewer/dist/app_eink.js"), "viewer"),
    )
    for (path in listOf(
        "classes2.dex", "assets/kitkat-androidx.dex", "lib/armeabi-v7a/libdexposed.so",
        "lib/armeabi-v7a/libconscrypt_jni.so", "lib/armeabi-v7a/libsqlcipher.so",
        "res/-k.xml", "res/j7.xml", "res/AY.xml", "res/eH.xml",
    )) {
        val current = read(path)
        if (Inputs.hashes.containsKey("before.$path")) Inputs.checkHash("before.$path", requireNotNull(current))
        else require(current == null) { "Unexpected existing $path" }
        val bytes = Inputs.read("files/$path.bin")
        Inputs.checkHash("after.$path", bytes)
        changed[path] = bytes
    }
    return changed
}
