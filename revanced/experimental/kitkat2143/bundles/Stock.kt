package me.hegelty.kitkat2143

import me.crema.patches.MillieCore
import java.security.MessageDigest
import java.util.Properties

internal const val patchName = "Millie KitKat reader experiment"
internal const val description = "공식 2.14.3.0용 KitKat 로그인·서재·EPUB 실험판입니다. API 19에서 키 용도·다이제스트·패딩의 시스템 제한이 약해집니다."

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
        Delta.loginLayout(read),
        "AndroidManifest.xml" to Delta.apply(read("AndroidManifest.xml"), "manifest"),
    )
    changed.putAll(Delta.scripts(read))
    val asset = "assets/m7a"
    val original = requireNotNull(read(asset))
    Inputs.checkHash("before.$asset", original)
    val updated = Delta.apply(MillieCore.decodeAsset(original).first, "compat")
    changed[asset] = MillieCore.encodeAsset(updated, original).also { Inputs.checkHash("after.$asset", it) }
    for (path in listOf(
        "classes2.dex", "assets/kitkat-androidx.dex", "lib/armeabi-v7a/libdexposed.so",
        "lib/armeabi-v7a/libconscrypt_jni.so", "lib/armeabi-v7a/libsqlcipher.so",
        "lib/armeabi-v7a/libframeopacity.so",
        "res/3K.xml", "res/VS.xml", "res/yA.xml",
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
