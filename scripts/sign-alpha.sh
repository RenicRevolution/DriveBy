#!/usr/bin/env bash
# Run after Gradle, in a separate job. Only the public certificate pin belongs in git.
set -euo pipefail
umask 077
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${DRIVEBY_ALPHA_KEYSTORE_B64:?Missing encrypted alpha keystore}"
: "${DRIVEBY_ALPHA_PASSWORD:?Missing alpha keystore password}"
input=${1:?Specify an unsigned APK}
output=${2:?Specify a new output APK}
[[ ! -e "$output" ]] || { echo "Output already exists" >&2; exit 1; }
tools="$ANDROID_HOME/build-tools/35.0.0"
pin=71e07103e25f83d0516d727c674ccb4a8065edf12ed9f07721c9aa358a1a8e3c
package=$("$tools/aapt2" dump packagename "$input")
[[ "$package" == io.github.renicrevolution.driveby.alpha ]] || {
    echo "Unexpected application ID" >&2
    exit 1
}
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
printf '%s' "$DRIVEBY_ALPHA_KEYSTORE_B64" | base64 --decode > "$tmp/alpha.p12"
unset DRIVEBY_ALPHA_KEYSTORE_B64
"$tools/apksigner" sign --ks "$tmp/alpha.p12" --ks-type PKCS12 --ks-key-alias driveby-alpha \
    --ks-pass env:DRIVEBY_ALPHA_PASSWORD --out "$tmp/signed.apk" "$input"
unset DRIVEBY_ALPHA_PASSWORD
report=$("$tools/apksigner" verify --verbose --print-certs "$tmp/signed.apk")
grep -Fxq 'Number of signers: 1' <<< "$report"
grep -Fxq "Signer #1 certificate SHA-256 digest: $pin" <<< "$report" || {
    echo "Unexpected DriveBy alpha certificate" >&2
    exit 1
}
echo "$package"
grep -E '^Signer #1 certificate (SHA-1|SHA-256) digest:' <<< "$report"
mv "$tmp/signed.apk" "$output"
