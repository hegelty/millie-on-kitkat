#!/usr/bin/env bash
# Build the public SQLCipher C ABI for Android API 19 / ARMv7 on Linux x86_64.
set -euo pipefail

out=$(realpath -m "${1:?usage: build.sh OUTPUT_DIRECTORY}")
if (( $# > 2 )) || [[ $# == 2 && $2 != --fortify-210 && $2 != --libc-210 && $2 != --startup-210 ]]; then
    echo "usage: build.sh OUTPUT_DIRECTORY [--fortify-210 | --libc-210 | --startup-210]" >&2
    exit 2
fi
ndk=$(realpath "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to Android NDK r25c}")
grep -Eq '^Pkg.Revision *= *25\.2\.9519653$' "$ndk/source.properties"
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/armv7a-linux-androideabi19-clang"
test -x "$cc"
script_dir=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$out/sources"
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT

source_archive() {
    local name=$1 url=$2 expected=$3
    if [[ ! -f "$out/sources/$name" ]]; then
        curl --fail --location --retry 2 "$url" -o "$build/$name"
        echo "$expected  $build/$name" | sha256sum --check
        mv "$build/$name" "$out/sources/$name"
    fi
    echo "$expected  $out/sources/$name" | sha256sum --check
    tar -xf "$out/sources/$name" -C "$build"
}

source_archive openssl-1.1.1w.tar.gz \
    https://github.com/openssl/openssl/releases/download/OpenSSL_1_1_1w/openssl-1.1.1w.tar.gz \
    cf3098950cb4d853ad95c0841f1f9c6d3dc102dccfcacd521d93925208b76ac8
source_archive sqlcipher-4.6.1.tar.gz \
    https://codeload.github.com/sqlcipher/sqlcipher/tar.gz/refs/tags/v4.6.1 \
    d8f9afcbc2f4b55e316ca4ada4425daf3d0b4aab25f45e11a802ae422b9f53a3

crypto="$build/openssl-1.1.1w"
sql="$build/sqlcipher-4.6.1"
(
    cd "$crypto"
    export ANDROID_NDK_HOME="$ndk"
    export PATH="$(dirname "$cc"):$PATH" AR=llvm-ar RANLIB=llvm-ranlib
    # OpenSSL includes its build time in the shared object.
    export SOURCE_DATE_EPOCH=1796630308
    ./Configure android-arm no-shared no-tests -fPIC -D__ANDROID_API__=19
    make -j"${JOBS:-4}" build_generated
    make -j"${JOBS:-4}" libcrypto.a
)
(
    cd "$sql"
    ./configure --enable-tempstore=yes --with-crypto-lib=openssl \
        CFLAGS='-DSQLITE_HAS_CODEC -DSQLITE_ENABLE_MATH_FUNCTIONS'
    make -j"${JOBS:-4}" sqlite3.c
)
"$cc" -O2 -fPIC -DSQLITE_HAS_CODEC -DSQLCIPHER_CRYPTO_OPENSSL -DSQLITE_TEMP_STORE=2 \
    -DSQLITE_THREADSAFE=1 -DSQLITE_ENABLE_MATH_FUNCTIONS -I"$crypto/include" \
    -c "$sql/sqlite3.c" -o "$build/sqlite3.o"
compat=()
if (( $# == 2 )); then
    "$cc" -O2 -fPIC -c "$script_dir/strncpy_chk2.c" -o "$build/strncpy_chk2.o"
    compat+=("$build/strncpy_chk2.o")
fi
if [[ ${2:-} == --libc-210 || ${2:-} == --startup-210 ]]; then
    "$cc" -O2 -fPIC -c "$script_dir/rand_compat.c" -o "$build/rand_compat.o"
    compat+=("$build/rand_compat.o")
    "$cc" -O2 "$script_dir/rand_fixture.c" -ldl -o "$out/rand_fixture"
fi
if [[ ${2:-} == --startup-210 ]]; then
    "$cc" -O2 "$script_dir/startup_fixture.c" -ldl -o "$out/startup_fixture"
    install -m 644 "$ndk/NOTICE" "$out/NDK-NOTICE"
    install -m 644 "$ndk/sources/android/support/NOTICE" "$out/Android-support-NOTICE"
    bash "$script_dir/ndk_support_210.sh" "${cc%/bin/*}" "$build/ndk-support"
    "$cc" -O2 -fPIC -c "$script_dir/bionic210.c" -o "$build/bionic210.o"
    compat+=("$build/bionic210.o" "@$build/ndk-support/link.rsp")
fi
"$cc" -shared "$build/sqlite3.o" "${compat[@]}" "$crypto/libcrypto.a" -Wl,--exclude-libs,libcrypto.a \
    -Wl,-soname,libsqlcipher.so -Wl,--no-undefined -lm -ldl -llog -o "$build/libsqlcipher.so"
"$cc" -O2 -DSQLITE_HAS_CODEC -I"$sql" "$script_dir/fixture.c" \
    -L"$build" -lsqlcipher -o "$build/fixture"
install -m 755 "$build/libsqlcipher.so" "$build/fixture" "$out/"
if (( $# == 2 )); then
    "$cc" -O2 "$script_dir/fortify_fixture.c" -L"$out" -lsqlcipher -o "$out/fortify_fixture"
fi
install -m 644 "$crypto/LICENSE" "$out/OpenSSL-LICENSE"
install -m 644 "$sql/LICENSE.md" "$out/SQLCipher-LICENSE.md"
sha256sum "$out/libsqlcipher.so"
