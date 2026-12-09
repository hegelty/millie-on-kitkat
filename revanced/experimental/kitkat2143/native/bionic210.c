#include <ctype.h>
#include <errno.h>
#include <limits.h>
#include <locale.h>
#include <pthread.h>
#include <signal.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>
#include <wchar.h>
#include <wctype.h>

/* Export the ABI names while using the KitKat headers, where some of the
 * corresponding C names are already static inline functions. */
sighandler_t compat_signal(int, sighandler_t) __asm__("signal");
sighandler_t compat_signal(int number, sighandler_t handler) {
    struct sigaction action = {0}, previous;
    action.sa_handler = handler;
    action.sa_flags = SA_RESTART;
    sigemptyset(&action.sa_mask);
    if (sigaction(number, &action, &previous) == -1) return SIG_ERR;
    return previous.sa_handler;
}

int compat_sigfillset(sigset_t *) __asm__("sigfillset");
int compat_sigfillset(sigset_t *set) {
    if (!set) { errno = EINVAL; return -1; }
    memset(set, 0xff, sizeof(*set));
    return 0;
}

int compat_sigdelset(sigset_t *, int) __asm__("sigdelset");
int compat_sigdelset(sigset_t *set, int number) {
    _Static_assert(sizeof(sigset_t) == sizeof(unsigned long), "ARMv7 sigset ABI");
    if (!set || number < 1 || number > (int)(sizeof(*set) * CHAR_BIT)) {
        errno = EINVAL;
        return -1;
    }
    *set &= ~(1UL << (number - 1));
    return 0;
}

ssize_t __read_chk(int fd, void *dst, size_t count, size_t capacity) {
    if (count > capacity || count > SSIZE_MAX) abort();
    return read(fd, dst, count);
}

/* The public API stores the first diagnostic; the caller decides whether to
 * terminate. Keep it process-local, without emitting the application's text. */
void android_set_abort_message(const char *message) {
    static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
    static size_t *saved;
    pthread_mutex_lock(&lock);
    if (!saved) {
        size_t length = strlen(message) + 1;
        if (length <= SIZE_MAX - sizeof(size_t)) {
            size_t size = sizeof(size_t) + length;
            size_t *record = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_ANONYMOUS | MAP_PRIVATE, -1, 0);
            if (record != MAP_FAILED) {
                *record = size;
                memcpy(record + 1, message, length);
                saved = record;
            }
        }
    }
    pthread_mutex_unlock(&lock);
}

/* API 24 Bionic classifies wide characters in the C character set. Constrain
 * the input before using KitKat's byte-oriented ctype table. */
#define WIDE_CLASS(name, byte_test) \
    int name(wint_t c, locale_t locale) { \
        (void)locale; \
        return (unsigned)c <= 0x7f && byte_test((int)c); \
    }
WIDE_CLASS(iswalpha_l, isalpha)
WIDE_CLASS(iswblank_l, isblank)
WIDE_CLASS(iswcntrl_l, iscntrl)
WIDE_CLASS(iswdigit_l, isdigit)
WIDE_CLASS(iswlower_l, islower)
WIDE_CLASS(iswprint_l, isprint)
WIDE_CLASS(iswpunct_l, ispunct)
WIDE_CLASS(iswspace_l, isspace)
WIDE_CLASS(iswupper_l, isupper)
WIDE_CLASS(iswxdigit_l, isxdigit)

wint_t towlower_l(wint_t c, locale_t locale) {
    (void)locale;
    return (unsigned)c < 128 ? tolower((int)c) : c;
}
wint_t towupper_l(wint_t c, locale_t locale) {
    (void)locale;
    return (unsigned)c < 128 ? toupper((int)c) : c;
}

/* On API 24 collation and time formatting use the C locale. */
int strcoll_l(const char *a, const char *b, locale_t locale) {
    (void)locale;
    return strcoll(a, b);
}
size_t strxfrm_l(char *dst, const char *src, size_t size, locale_t locale) {
    (void)locale;
    return strxfrm(dst, src, size);
}
size_t strftime_l(char *dst, size_t size, const char *fmt, const struct tm *tm, locale_t locale) {
    (void)locale;
    return strftime(dst, size, fmt, tm);
}
int wcscoll_l(const wchar_t *a, const wchar_t *b, locale_t locale) {
    (void)locale;
    return wcscoll(a, b);
}
size_t wcsxfrm_l(wchar_t *dst, const wchar_t *src, size_t size, locale_t locale) {
    (void)locale;
    return wcsxfrm(dst, src, size);
}

_Static_assert(sizeof(long double) == sizeof(double), "ARMv7 floating point ABI");
long double compat_strtold(const char *, char **) __asm__("strtold");
long double compat_strtold(const char *src, char **end) {
    return strtod(src, end);
}
