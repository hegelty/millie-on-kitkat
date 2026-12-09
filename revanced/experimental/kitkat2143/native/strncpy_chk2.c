#include <stdlib.h>
#include <string.h>

/* Five-argument Bionic FORTIFY ABI, required by the 2.10 ARMv7 caller. */
char *__strncpy_chk2(char *dst, const char *src, size_t count, size_t dst_size, size_t src_size) {
    if (count > dst_size) abort();
    if (count == 0) return dst;

    size_t limit = count < src_size ? count : src_size;
    size_t len = strnlen(src, limit);
    if (len == src_size && len < count) abort();

    memcpy(dst, src, len);
    if (len < count) memset(dst + len, 0, count - len);
    return dst;
}
