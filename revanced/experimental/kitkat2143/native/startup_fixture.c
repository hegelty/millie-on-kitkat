/* Run against the experimental library on API 19 and system libc on API 24. */
#include <assert.h>
#include <dlfcn.h>
#include <errno.h>
#include <locale.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <wchar.h>

static volatile sig_atomic_t received;
static void receive(int number) { received = number; }

#define LOAD(symbol, result, ...) \
    result (*probe_##symbol)(__VA_ARGS__) = dlsym(library, #symbol); \
    assert(probe_##symbol)

int main(int argc, char **argv) {
    assert(argc == 2);
    void *library = dlopen(argv[1], RTLD_NOW);
    assert(library);
    LOAD(signal, sighandler_t, int, sighandler_t);
    LOAD(sigfillset, int, sigset_t *);
    LOAD(sigdelset, int, sigset_t *, int);
    LOAD(__read_chk, ssize_t, int, void *, size_t, size_t);
    LOAD(newlocale, locale_t, int, const char *, locale_t);
    LOAD(uselocale, locale_t, locale_t);
    LOAD(freelocale, void, locale_t);
    LOAD(__ctype_get_mb_cur_max, size_t, void);
    LOAD(iswalpha_l, int, wint_t, locale_t);
    LOAD(mbsnrtowcs, size_t, wchar_t *, const char **, size_t, size_t, mbstate_t *);
    LOAD(wcsnrtombs, size_t, char *, const wchar_t **, size_t, size_t, mbstate_t *);
    LOAD(strtof, float, const char *, char **);
    LOAD(strtold, long double, const char *, char **);
    LOAD(wcstoll, long long, const wchar_t *, wchar_t **, int);

    sigset_t set;
    assert(probe_sigfillset(&set) == 0 && sigismember(&set, SIGUSR1));
    assert(probe_sigdelset(&set, SIGUSR1) == 0 && !sigismember(&set, SIGUSR1));
    assert(probe_sigdelset(&set, 0) == -1 && errno == EINVAL);
    sighandler_t old = probe_signal(SIGUSR1, receive);
    assert(old != SIG_ERR && raise(SIGUSR1) == 0 && received == SIGUSR1);
    assert(probe_signal(SIGUSR1, old) == receive);
    char buffer[8];
    int fds[2];
    assert(pipe(fds) == 0 && write(fds[1], "abc", 3) == 3);
    close(fds[1]);
    assert(probe___read_chk(fds[0], buffer, 8, 8) == 3 && memcmp(buffer, "abc", 3) == 0);
    assert(probe___read_chk(fds[0], buffer, 1, 8) == 0);
    close(fds[0]);

    assert(!probe_newlocale(LC_ALL_MASK, "unknown", NULL));
    locale_t c = probe_newlocale(LC_ALL_MASK, "C", NULL);
    locale_t utf8 = probe_newlocale(LC_ALL_MASK, "C.UTF-8", NULL);
    assert(c && utf8);
    locale_t previous = probe_uselocale(c);
    assert(previous && probe___ctype_get_mb_cur_max() == 1);
    assert(probe_uselocale(utf8) == c && probe___ctype_get_mb_cur_max() == 4);
    assert(probe_iswalpha_l(L'A', c) && !probe_iswalpha_l(L'2', c));
    mbstate_t state = {0};
    const char utf8_text[] = "\xea\xb0\x80";
    const char *in = utf8_text;
    wchar_t wide[2];
    assert(probe_mbsnrtowcs(wide, &in, 4, 2, &state) == 1 && !in && wide[0] == 0xac00);
    const wchar_t *out = wide;
    assert(probe_wcsnrtombs(buffer, &out, 2, sizeof(buffer), &state) == 3);
    assert(!out && strcmp(buffer, utf8_text) == 0);
    in = "\xff";
    assert(probe_mbsnrtowcs(wide, &in, 1, 2, &state) == (size_t)-1 && errno == EILSEQ);
    assert(probe_uselocale(previous) == utf8);
    probe_freelocale(c);
    probe_freelocale(utf8);

    char *end;
    assert(probe_strtof("1.00000005960464477539062501x", &end) == 0x1.000002p0f && *end == 'x');
    assert(probe_strtold("-3.25x", &end) == -3.25L && *end == 'x');
    wchar_t *wide_end;
    assert(probe_wcstoll(L"-10000000000x", &wide_end, 10) == -10000000000LL && *wide_end == L'x');
    puts("startup ABI fixture passed");
    return 0;
}
