#include <assert.h>
#include <signal.h>
#include <stdio.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

extern char *__strncpy_chk2(char *, const char *, size_t, size_t, size_t);

static void expect_abort(size_t dst_size, size_t src_size) {
    pid_t pid = fork();
    assert(pid >= 0);
    if (pid == 0) {
        char dst[4];
        __strncpy_chk2(dst, "abcd", 4, dst_size, src_size);
        _exit(0);
    }
    int status;
    assert(waitpid(pid, &status, 0) == pid);
    assert(WIFSIGNALED(status) && WTERMSIG(status) == SIGABRT);
}

int main(void) {
    char dst[5] = "wxyz";
    assert(__strncpy_chk2(dst, "", 0, 0, 0) == dst);
    assert(memcmp(dst, "wxyz", 5) == 0);
    assert(__strncpy_chk2(dst, "a", 4, 4, 2) == dst);
    assert(memcmp(dst, "a\0\0\0", 5) == 0);
    dst[4] = '!';
    __strncpy_chk2(dst, "abcde", 4, 4, 4);
    assert(memcmp(dst, "abcd!", 5) == 0);
    expect_abort(3, 5);
    expect_abort(4, 3);
    puts("Checked copy fixture passed");
    return 0;
}
