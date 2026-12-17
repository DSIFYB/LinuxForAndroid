#!/bin/bash
set -euo pipefail
umask 077
source "$(dirname "$0")/scripts/release-common.sh"

usage() {
    cat >&2 <<'HELP'
Usage: release-apk.sh verify SIGNED.apk CODE NAME
       release-apk.sh sign UNSIGNED.apk NEW-SIGNED.apk CODE NAME [PREVIOUS-STABLE.apk]
Set APK_CERT_SHA256 to the known public release certificate SHA-256 (64 hex).
Signing also requires APK_UNSIGNED_SHA256 (approved unsigned APK digest)
and APK_KEYSTORE (owner PKCS#12, alias linuxpocket-release).
Provide the latest verified stable APK when CODE > 101.
The Android SDK prompts for the keystore password; do not pass it on the command line.
SDK paths: BT (directory), or AAPT2_BIN, APKSIGNER_BIN and ZIPALIGN_BIN.
HELP
    exit 2
}

BT=${BT:-/tmp/android-15}
AAPT2_BIN=${AAPT2_BIN:-$BT/aapt2}
APKSIGNER_BIN=${APKSIGNER_BIN:-$BT/apksigner}
ZIPALIGN_BIN=${ZIPALIGN_BIN:-$BT/zipalign}
fingerprint=${APK_CERT_SHA256:-}

check_sha() {
    [[ $1 =~ ^[[:xdigit:]]{64}$ ]] ||
        release_fail "$2 must contain exactly 64 hexadecimal digits"
}

input_path() {
    [[ -f $1 && -r $1 ]] || release_fail "APK file not readable: $1"
    realpath -e -- "$1"
}

verify_certificate() {
    local report line pattern
    local -a certs=()
    report=$(LC_ALL=C "$APKSIGNER_BIN" verify --verbose --print-certs "$1") ||
        release_fail "APK signature does not verify"
    pattern='^Signer #[0-9]+ certificate SHA-256 digest: ([[:xdigit:]]{64})$'
    while IFS= read -r line; do
        if [[ $line =~ $pattern ]]; then
            certs+=("${BASH_REMATCH[1],,}")
        fi
    done <<< "$report"
    [[ ${#certs[@]} -eq 1 && ${certs[0]} == "${fingerprint,,}" ]] ||
        release_fail "expected exactly one signer with the pinned certificate"
}

case ${1:-} in
    verify)
        [[ $# == 4 ]] || usage
        check_sha "$fingerprint" APK_CERT_SHA256
        release_check_version "$3" "$4"
        apk=$(input_path "$2")
        release_check_identity "$apk" "$3" "$4"
        verify_certificate "$apk"
        sha256sum -- "$apk"
        ;;
    sign)
        [[ $# == 5 || $# == 6 ]] || usage
        check_sha "$fingerprint" APK_CERT_SHA256
        approved_sha=${APK_UNSIGNED_SHA256:-}
        check_sha "$approved_sha" APK_UNSIGNED_SHA256
        release_check_version "$4" "$5"
        [[ -n ${APK_KEYSTORE:-} && -f $APK_KEYSTORE && -r $APK_KEYSTORE ]] ||
            release_fail "set APK_KEYSTORE to the owner keystore; there is no debug fallback"
        key=$(realpath -e -- "$APK_KEYSTORE")
        if (( $4 == RELEASE_FIRST_CODE )); then
            [[ $# == 5 ]] || release_fail "the first release must not have a previous APK"
        else
            [[ $# == 6 ]] || release_fail "provide the latest stable APK to check the version increase"
            previous=$(input_path "$6")
            release_read_identity "$previous"
            verify_certificate "$previous"
            (( $4 > APK_CODE )) || release_fail "versionCode must increase from $APK_CODE"
        fi
        apk=$(input_path "$2")
        destdir=$(realpath -e -- "$(dirname -- "$3")")
        dest="$destdir/$(basename -- "$3")"
        [[ $dest == *.apk && ! -e $dest && ! -L $dest ]] ||
            release_fail "output must be a new .apk path"
        tmp=$(mktemp -d -- "$destdir/.linuxpocket-sign.XXXXXXXX")
        trap 'rm -rf -- "$tmp"' EXIT
        cp -- "$apk" "$tmp/unsigned.apk"
        apk="$tmp/unsigned.apk"
        digest=$(sha256sum -- "$apk")
        [[ ${digest%% *} == "${approved_sha,,}" ]] ||
            release_fail "unsigned APK differs from the approved SHA-256"
        release_check_identity "$apk" "$4" "$5"
        LC_ALL=C "$ZIPALIGN_BIN" -c 4 "$apk" || release_fail "APK is not zip-aligned"
        if LC_ALL=C "$APKSIGNER_BIN" verify "$apk" >/dev/null 2>&1; then
            release_fail "input APK is already signed"
        fi
        "$APKSIGNER_BIN" sign --ks "$key" --ks-type PKCS12 --ks-key-alias linuxpocket-release \
            --out "$tmp/signed.apk" "$apk"
        release_check_identity "$tmp/signed.apk" "$4" "$5"
        verify_certificate "$tmp/signed.apk"
        ln -T -- "$tmp/signed.apk" "$dest"
        sha256sum -- "$dest"
        ;;
    *) usage ;;
esac
