#!/usr/bin/env bash
set -euo pipefail
ndk=$(realpath "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to Android NDK r25c}")
grep -Eq '^Pkg.Revision *= *25\.2\.9519653$' "$ndk/source.properties"
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/armv7a-linux-androideabi19-clang"
src=$(dirname "$0")
# Keep this usable on ARMv7 readers without NEON.
"$cc" -std=c11 -fPIC -fvisibility=hidden -O3 -Wall -Wextra -Werror -marm -mfpu=vfpv3-d16 \
  -shared -Wl,-s,-z,relro,-z,now,-soname,libframeopacity.so \
  "$src/frame_opacity.c" -ljnigraphics -o "$1"
