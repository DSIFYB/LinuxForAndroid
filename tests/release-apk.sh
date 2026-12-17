#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=$PWD
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

# All APK/keystore inputs here are plain-text fixtures; no signing tool or key is used.
cert=$(printf 'a%.0s' {1..64})
bad=$(printf 'b%.0s' {1..64})
export AAPT2_BIN="$tmp/aapt2" APKSIGNER_BIN="$tmp/apksigner" ZIPALIGN_BIN=/bin/true
export APK_CERT_SHA256="$cert" APK_KEYSTORE="$tmp/placeholder" FIXTURE_CERT="$cert"
touch "$APK_KEYSTORE"
cat > "$AAPT2_BIN" <<'STUB'
#!/bin/bash
IFS='|' read -r pkg code name cert major < "$3"
case $2 in
    badging) printf "package: name='%s' versionCode='%s' versionName='%s'\n" "$pkg" "$code" "$name" ;;
    xmltree) if [[ -n $major ]]; then echo "A: android:versionCodeMajor(0x01010576)=$major"; fi ;;
    *) exit 2 ;;
esac
STUB
cat > "$APKSIGNER_BIN" <<'STUB'
#!/bin/bash
case $1 in
    verify)
        IFS='|' read -r _ _ _ cert _ < "${!#}"
        [[ -n $cert ]] || exit 1
        for signer in $cert; do
            printf 'Signer #1 certificate SHA-256 digest: %s\n' "$signer"
        done
        ;;
    sign)
        IFS='|' read -r pkg code name _ major < "${!#}"
        until [[ $1 == --out ]]; do shift; done
        printf '%s|%s|%s|%s|%s\n' "$pkg" "$code" "$name" "$FIXTURE_CERT" "$major" >"$2"
        ;;
    *) exit 2 ;;
esac
STUB
chmod +x "$AAPT2_BIN" "$APKSIGNER_BIN"

fail() {
    local expected="$1"
    shift
    if "$@" >"$tmp/stdout" 2>"$tmp/stderr"; then
        printf 'Unexpected success: %s\n' "$*" >&2
        exit 1
    fi
    grep -F "$expected" "$tmp/stderr" || { cat "$tmp/stderr" >&2; exit 1; }
}
pkg=dev.linuxpocket.desktop.release
printf '%s|101|1.0||\n' "$pkg" > "$tmp/unsigned.apk"
printf '%s|102|1.0.1||\n' "$pkg" > "$tmp/next.apk"
printf '%s|101|1.0|%s|1\n' "$pkg" "$cert" > "$tmp/major.apk"
printf '%s|101|1.0|%s %s|\n' "$pkg" "$cert" "$cert" > "$tmp/multiple.apk"
printf 'dev.linuxpocket.desktop.v100|100|1.0|%s|\n' "$cert" > "$tmp/rc.apk"
sha=$(sha256sum "$tmp/unsigned.apk")
export APK_UNSIGNED_SHA256="${sha%% *}"

tool="$repo/release-apk.sh"
fail 'versionCode must' "$tool" verify "$tmp/unsigned.apk" 100 1.0
fail 'versionName must' "$tool" verify "$tmp/unsigned.apk" 101 1.0-rc.2
fail 'versionCodeMajor' "$tool" verify "$tmp/major.apk" 101 1.0
fail 'unexpected application ID' "$tool" verify "$tmp/rc.apk" 101 1.0
fail 'version 101 (1.0) does not match' "$tool" verify "$tmp/unsigned.apk" 102 1.0
fail 'signature does not verify' "$tool" verify "$tmp/unsigned.apk" 101 1.0
fail 'APK_CERT_SHA256 must' env -u APK_CERT_SHA256 "$tool" verify "$tmp/rc.apk" 101 1.0
fail 'exactly one signer' "$tool" verify "$tmp/multiple.apk" 101 1.0
fail 'APK_KEYSTORE' env -u APK_KEYSTORE "$tool" sign "$tmp/unsigned.apk" "$tmp/out.apk" 101 1.0
fail 'approved SHA-256' env APK_UNSIGNED_SHA256="$bad" "$tool" sign "$tmp/unsigned.apk" "$tmp/out.apk" 101 1.0
fail 'pinned certificate' env FIXTURE_CERT="$bad" "$tool" sign "$tmp/unsigned.apk" "$tmp/out.apk" 101 1.0
test ! -e "$tmp/out.apk"

"$tool" sign "$tmp/unsigned.apk" "$tmp/out.apk" 101 1.0
"$tool" verify "$tmp/out.apk" 101 1.0
fail 'pinned certificate' env APK_CERT_SHA256="$bad" "$tool" verify "$tmp/out.apk" 101 1.0
fail 'new .apk path' "$tool" sign "$tmp/unsigned.apk" "$tmp/out.apk" 101 1.0
sha=$(sha256sum "$tmp/out.apk")
fail 'input APK is already signed' env APK_UNSIGNED_SHA256="${sha%% *}" \
    "$tool" sign "$tmp/out.apk" "$tmp/other.apk" 101 1.0
fail 'latest stable APK' "$tool" sign "$tmp/next.apk" "$tmp/new.apk" 102 1.0.1
sha=$(sha256sum "$tmp/next.apk")
export APK_UNSIGNED_SHA256="${sha%% *}"
"$tool" sign "$tmp/next.apk" "$tmp/new.apk" 102 1.0.1 "$tmp/out.apk"
fail 'must increase' "$tool" sign "$tmp/next.apk" "$tmp/other.apk" 102 1.0.1 "$tmp/new.apk"

fail 'SIDE_BY_SIDE is only' env SIDE_BY_SIDE=1 ./build.sh --release-unsigned 101 1.0
fail 'versionCode must' ./build.sh --release-unsigned 100 1.0
fail 'Usage' ./build.sh --release-unsigned

# An existing APK or dangling symlink is refused before any guest build starts.
mkdir -p "$tmp/work/dist" "$tmp/work/scripts"
cp build.sh "$tmp/work/"
cp scripts/release-common.sh "$tmp/work/scripts/"
(
    cd "$tmp/work"
    marker=dist/LinuxPocket-release-101-unsigned.apk
    printf 'keep previous build' > "$marker"
    fail 'output already exists' ./build.sh --release-unsigned 101 1.0
    [[ $(cat "$marker") == 'keep previous build' ]]
    ln -s missing dist/LinuxPocket-release-102-unsigned.apk
    fail 'output already exists' ./build.sh --release-unsigned 102 1.0.1
    [[ $(readlink dist/LinuxPocket-release-102-unsigned.apk) == missing ]]
)
echo 'Release APK checks passed (fixture metadata only)'
