#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if sha256sum --status -c SHA256SUMS; then exit; fi
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
mkdir "$temp/assets"
get(){ curl --proto '=https' --retry 2 -fsSL "$1" -o "$temp/$2"; }
get https://registry.npmjs.org/v86/-/v86-0.5.494.tgz v86.tgz
tar -xzf "$temp/v86.tgz" -C "$temp" package/LICENSE package/build/libv86.js package/build/v86.wasm
cp "$temp"/package/{LICENSE,build/libv86.js,build/v86.wasm} "$temp/assets/"
for file in seabios.bin vgabios.bin; do
    get "https://raw.githubusercontent.com/copy/v86/3d290f2/bios/$file" "assets/$file"
done
get https://distro.ibiblio.org/tinycorelinux/12.x/x86/release/TinyCore-12.0.iso assets/tiny.iso
(cd "$temp" && sha256sum -c -) < SHA256SUMS
mkdir -p assets
cp "$temp"/assets/* assets/
