#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>

/* Resolve the exported ABI explicitly, even when built with KitKat headers. */
int main(int argc, char **argv) {
    if (argc != 2) return 1;
    void *library = dlopen(argv[1], RTLD_NOW);
    if (!library) return 2;
    int (*draw)(void) = dlsym(library, "rand");
    void (*seed)(unsigned int) = dlsym(library, "srand");
    if (!draw || !seed) return 3;

    const uint32_t seeds[] = {0, 1, 0x01020304, 0x7fffffff, 0x80000000, UINT32_MAX, 0};
    for (size_t run = 0; run <= sizeof(seeds) / sizeof(seeds[0]); ++run) {
        if (run != 0) seed(seeds[run - 1]);
        for (int i = 0; i < 256; ++i) printf("%d\n", draw());
    }
    return 0;
}
