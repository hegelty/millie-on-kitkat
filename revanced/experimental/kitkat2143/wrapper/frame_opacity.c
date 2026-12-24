#include <android/bitmap.h>
#include <stdint.h>
#include <stdbool.h>
#include <string.h>

// API 19 ARMv7 stores RGBA_8888 with alpha in the high byte of a word.
static bool opaque(const unsigned char *pixels, uint32_t width, uint32_t height, uint32_t stride) {
    for (uint32_t y = 0; y < height; ++y) {
        const unsigned char *row = pixels + (size_t)y * stride;
        uint32_t common = UINT32_MAX;
        #pragma clang loop unroll_count(8)
        for (uint32_t x = 0; x < width; ++x) {
            uint32_t pixel;
            memcpy(&pixel, row + 4 * x, sizeof pixel);
            common &= pixel;
        }
        if ((common >> 24) != 255) return false;
    }
    return true;
}

JNIEXPORT jboolean JNICALL
Java_me_hegelty_kitkatwrapper_FrameOpacity_check(JNIEnv *env, jclass type, jobject frame) {
    (void)type;
    AndroidBitmapInfo info;
    void *pixels = NULL;
    if (!frame || AndroidBitmap_getInfo(env, frame, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || !info.width || !info.height ||
        info.width > info.stride / 4 || info.stride > SIZE_MAX / info.height ||
        AndroidBitmap_lockPixels(env, frame, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }
    bool result = pixels && opaque(pixels, info.width, info.height, info.stride);
    return AndroidBitmap_unlockPixels(env, frame) == ANDROID_BITMAP_RESULT_SUCCESS && result;
}
