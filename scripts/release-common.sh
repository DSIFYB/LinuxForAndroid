#!/bin/bash
# Shared identity checks; sourced by build.sh and release-apk.sh.
RELEASE_PACKAGE=dev.linuxpocket.desktop.release
RELEASE_FIRST_CODE=101

release_fail() {
    printf 'Release APK: %s\n' "$*" >&2
    exit 2
}

release_check_code() {
    [[ $1 =~ ^[1-9][0-9]{0,9}$ ]] &&
    (( $1 >= RELEASE_FIRST_CODE && $1 <= 2100000000 )) ||
        release_fail "versionCode must be in ${RELEASE_FIRST_CODE}..2100000000"
}

release_check_version() {
    release_check_code "$1"
    [[ $2 =~ ^(0|[1-9][0-9]{0,4})(\.(0|[1-9][0-9]{0,4})){1,2}$ ]] ||
        release_fail "versionName must be numeric, e.g. 1.0 or 1.0.1"
}

release_package_args() {
    release_check_version "$1" "$2"
    pkg_args=(--rename-manifest-package "$RELEASE_PACKAGE" --replace-version
              --version-code "$1" --version-name "$2")
}

release_read_identity() {
    local report line pattern
    report=$(LC_ALL=C "$AAPT2_BIN" dump badging "$1") ||
        release_fail "cannot read APK manifest"
    line=${report%%$'\n'*}
    pattern="^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'( |$)"
    [[ $line =~ $pattern ]] || release_fail "cannot parse APK identity"
    [[ ${BASH_REMATCH[1]} == "$RELEASE_PACKAGE" ]] ||
        release_fail "unexpected application ID; expected $RELEASE_PACKAGE"
    APK_CODE=${BASH_REMATCH[2]}
    APK_NAME=${BASH_REMATCH[3]}
    release_check_version "$APK_CODE" "$APK_NAME"
    report=$(LC_ALL=C "$AAPT2_BIN" dump xmltree "$1" --file AndroidManifest.xml) ||
        release_fail "cannot inspect APK manifest attributes"
    local major_pattern='versionCodeMajor[=(]'
    [[ ! $report =~ $major_pattern ]] ||
        release_fail "versionCodeMajor is not supported by this release track"
}

release_check_identity() {
    release_read_identity "$1"
    [[ $APK_CODE == "$2" && $APK_NAME == "$3" ]] ||
        release_fail "APK version $APK_CODE ($APK_NAME) does not match $2 ($3)"
}
