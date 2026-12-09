#!/usr/bin/env bash
# Produce a link response file for the pinned NDK r25c's ARMv7 implementations.
set -euo pipefail
toolchain=$1
work=$2
syslib="$toolchain/sysroot/usr/lib/arm-linux-androideabi"
mkdir -p "$work"
cd "$work"
"$toolchain/bin/llvm-ar" x "$syslib/libandroid_support.a"
# Use the NDK's correctly rounded float parser (the API 19 header casts strtod).
"$toolchain/bin/llvm-ar" x "$syslib/libc.a" strtof.o strtodg.o smisc.o gmisc.o misc.o \
    sum.o gethex.o hexnan.o hd_init.o

# Private names keep intra-library references bound to the same NDK state.
# Export aliases for exactly the selected ABI, preserving ARM/Thumb addresses.
exports=(localeconv newlocale duplocale freelocale setlocale uselocale
    mbsinit mbrtowc mbsrtowcs mbsnrtowcs wcrtomb wcsrtombs wcsnrtombs mbtowc
    wcstod wcstof wcstol wcstoll wcstoul wcstoull strtof strtold_l strtoll_l strtoull_l)
args=()
: > link.rsp
for name in "${exports[@]}"; do
    args+=(--redefine-sym "$name=ndk210_$name")
    printf '%s\n' "-Wl,--defsym,$name=ndk210_$name" >> link.rsp
done
printf '%s\n' '-Wl,--defsym,__ctype_get_mb_cur_max=_Z22__ctype_get_mb_cur_maxv' \
    '-Wl,--defsym,wcstold=ndk210_wcstod' >> link.rsp
for object in *.o; do
    "$toolchain/bin/llvm-objcopy" "${args[@]}" "$object"
done
"$toolchain/bin/llvm-ar" rcs libkitkat_ndk.a *.o
printf '"%s"\n' "$work/libkitkat_ndk.a" >> link.rsp
printf '%s\n' '-Wl,--exclude-libs,libkitkat_ndk.a' '-l:libstdc++.so' >> link.rsp
