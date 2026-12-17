#!/bin/bash
set -eu
umask 077
cd "$(dirname "$0")"
pkg_args=()
release_unsigned=0
case $# in
  0)
    case ${SIDE_BY_SIDE:-0} in
      0) ;;
      1) pkg_args=(--rename-manifest-package dev.linuxpocket.desktop.v100) ;;
      *) echo "SIDE_BY_SIDE must be 0 or 1" >&2; exit 2 ;;
    esac
    ;;
  3)
    [[ $1 == --release-unsigned ]] ||
      { echo "Usage: ./build.sh [--release-unsigned CODE NAME]" >&2; exit 2; }
    source scripts/release-common.sh
    [[ ${SIDE_BY_SIDE:-0} == 0 ]] || release_fail "SIDE_BY_SIDE is only for debug builds"
    release_package_args "$2" "$3"
    release_output="dist/LinuxPocket-release-$2-unsigned.apk"
    [[ ! -e $release_output && ! -L $release_output ]] ||
      release_fail "output already exists: $release_output"
    release_unsigned=1
    ;;
  *)
    echo "Usage: ./build.sh [--release-unsigned CODE NAME]" >&2
    exit 2
    ;;
esac
python3 tests/exchange.py
python3 tests/dev_workspace.py
./fetch.sh
bash debian/build.sh
sha256sum -c SHA256SUMS
bt=${BT:-/tmp/android-15}
jar=${ANDROID_JAR:-/tmp/android-35/android.jar}
mkdir -p dist
if (( release_unsigned )); then
  # Stage on the destination filesystem so the final link cannot overwrite.
  out=$(mktemp -d -- "$PWD/dist/.linuxpocket-build.XXXXXXXX")
else
  out=$(mktemp -d)
fi
trap 'rm -rf "$out"' EXIT
mkdir "$out/classes"
mkdir -p "$out/lib/arm64-v8a"
bash engine/prepare.sh "$out/lib/arm64-v8a"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/DiskTest.java src/SparseDisk.java
java -cp "$out" dev.linuxpocket.DiskTest "${ENGINE_CACHE:-.engine}/images/debian.raw" assets/armdisk.img
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/UsageTest.java src/Usage.java
java -cp "$out" dev.linuxpocket.UsageTest
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/BootTraceTest.java src/BootTrace.java
java -cp "$out" dev.linuxpocket.BootTraceTest
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/RfbKeyboardTest.java src/RfbKeyboard.java src/Rfb.java src/PasteDraft.java
java -cp "$out" dev.linuxpocket.RfbKeyboardTest
rustc --edition 2021 --test native/metrics.rs -o "$out/check-metrics"
"$out/check-metrics"
rustc --test native/policy.rs -o "$out/check"
"$out/check"
rustc --crate-type cdylib -C panic=abort -C opt-level=s native/policy.rs -o "$out/libpolicy.so"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/Native.java src/Pixels.java
java -Xcheck:jni -Djava.library.path="$out" -cp "$out" dev.linuxpocket.Native
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" tests/ResourcePlanTest.java src/ResourcePlan.java
java -Xcheck:jni -Djava.library.path="$out" -cp "$out" dev.linuxpocket.ResourcePlanTest
rustc --target aarch64-linux-android --crate-type cdylib -C linker=rust-lld -C panic=abort -C opt-level=s -C link-arg=-z -C link-arg=max-page-size=16384 native/policy.rs -o "$out/lib/arm64-v8a/libpolicy.so"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$out/classes" src/*.java
java -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$jar" --output "$out" "$out"/classes/dev/linuxpocket/*.class
"$bt/aapt2" link -I "$jar" --manifest AndroidManifest.xml "${pkg_args[@]}" -0 img -0 bin -0 iso -0 wasm -A assets -o "$out/app.apk"
(cd "$out"; "$bt/aapt" add app.apk classes.dex lib/arm64-v8a/*.so)
"$bt/zipalign" -f 4 "$out/app.apk" "$out/aligned.apk"
rm -f "$out/app.apk"
if (( release_unsigned )); then
  AAPT2_BIN="$bt/aapt2"
  release_check_identity "$out/aligned.apk" "$2" "$3"
  ln -T -- "$out/aligned.apk" "$release_output" ||
    release_fail "could not create new output: $release_output"
  sha256sum -- "$release_output"
  exit 0
fi
key=${KEYSTORE:-$HOME/.android/pocket-debug.jks}
mkdir -p "$(dirname "$key")"
if [[ ! -f $key ]]; then
keytool -genkeypair -keystore "$key" -storepass android -alias debug -keyalg RSA -validity 3650 -dname CN=LinuxPocket
fi
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --out dist/LinuxPocket.apk "$out/aligned.apk"
"$bt/apksigner" verify --verbose dist/LinuxPocket.apk
