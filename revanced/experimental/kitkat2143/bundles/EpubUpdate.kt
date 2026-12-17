package me.hegelty.kitkat2143


internal const val patchName = "Millie KitKat EPUB update"
internal const val description = "2.14.3.0 카르타 G 시험판의 EPUB 배치와 페이지 전환을 갱신합니다. 공식 원본에는 적용할 수 없습니다."
private const val runtime = "classes2.dex"

// Both profiles produce the same manifest, without the diagnostic activity.
internal fun update(read: (String) -> ByteArray?): Map<String, ByteArray> = mapOf(
    Delta.loginLayout(read),
    "AndroidManifest.xml" to Delta.apply(read("AndroidManifest.xml"), "manifest"),
    runtime to Delta.apply(read(runtime), "runtime"),
    "assets/kitkat-androidx.dex" to Delta.apply(read("assets/kitkat-androidx.dex"), "widgets"),
    "res/3K.xml" to Delta.apply(read("res/3K.xml"), "download"),
    "res/VS.xml" to Delta.apply(read("res/VS.xml"), "foldmark"),
    "res/yA.xml" to Delta.apply(read("res/yA.xml"), "close"),
) + Delta.scripts(read)
