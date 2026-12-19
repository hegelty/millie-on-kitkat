#!/usr/bin/env bash
# Run inside Termux. The signing identity stays in the app's private home.
set -euo pipefail
umask 077
if [[ $# != 2 || ! -f $1 || -e $2 || -L $2 ]]; then
    echo "Usage: bash sign-kitkat.sh INPUT.apk NEW-OUTPUT.apk" >&2
    exit 2
fi
input=$1
output=$2
for tool in keytool apksigner aapt; do
    command -v "$tool" >/dev/null || { echo "Missing $tool" >&2; exit 1; }
done
# Check the Manager signature before replacing it. A v2-only APK is valid
# starting with API 24, even though it cannot be installed on KitKat.
apksigner verify --min-sdk-version 24 "$input" >/dev/null
info=$(aapt dump badging "$input")
if [[ $info != "package: name='kr.co.millie.eink' "* ||
      $info != *"versionName='2.14.3.0'"* || $info != *"sdkVersion:'19'"* ]]; then
    echo "Expected a patched Millie e-ink 2.14.3.0 APK for API 19." >&2
    exit 1
fi
identity="$HOME/.millie-kitkat"
if mkdir "$identity" 2>/dev/null; then
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' > "$identity/password"
    keytool -genkeypair -storetype PKCS12 -alias millie -keyalg RSA -keysize 3072 \
        -keystore "$identity/key.p12" -storepass:file "$identity/password" \
        -dname 'CN=Local Millie KitKat' -validity 10000
fi
# Never silently regenerate a missing half of an existing identity.
if [[ ! -s $identity/key.p12 || ! -s $identity/password ]]; then
    echo "Incomplete signing identity. Restore $identity from your backup." >&2
    exit 1
fi
tmp=$(mktemp -d "$identity/sign.XXXXXXXX")
trap 'rm -f "$tmp/signed.apk"; rmdir "$tmp"' EXIT
apksigner sign --ks "$identity/key.p12" --ks-pass "file:$identity/password" \
    --min-sdk-version 19 --v1-signing-enabled true --v2-signing-enabled true \
    --v4-signing-enabled false --out "$tmp/signed.apk" "$input"
apksigner verify --min-sdk-version 19 --verbose --print-certs "$tmp/signed.apk" |
    grep -E 'Verified using v[12] scheme|certificate SHA-256 digest'
(set -C; cat "$tmp/signed.apk" > "$output")
printf 'API 19 OK  %s\n' "$output"
