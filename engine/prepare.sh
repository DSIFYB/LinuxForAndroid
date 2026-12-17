#!/bin/bash
set -euo pipefail
umask 022
cache=${ENGINE_CACHE:-.engine}
mkdir -p "$cache"
for n in android arm64 amd64; do
    python3 engine/download.py engine/$n.lock "$cache/$n-pkgs"
    root="$cache/new-$n"
    if ! cmp -s engine/$n.lock "$root/.lock"; then
        rm -rf "$root"
        mkdir -p "$root"
        while read -r sha file; do
            dpkg-deb -x "$cache/$n-pkgs/${file##*/}" "$root"
        done <engine/$n.lock
        cp engine/$n.lock "$root/.lock"
    fi
done
python3 engine/bundle.py "$cache/new-android" "$1"
bash engine/pc.sh "$cache/new-amd64"
root="$cache/new-arm64"
python3 engine/download.py engine/sample.lock "$cache/sample"
mkdir -p "$root/opt"
cp "$cache/sample/hello_2.10-3_arm64.deb" "$root/opt/hello.deb"
chmod 644 "$root/opt/hello.deb"
python3 engine/status.py "$root" "$cache/arm64-pkgs"
bash engine/image.sh "$root" "$cache/images"
cp "$cache/images"/{kernel.bin,init.img} assets/
python3 engine/sparse.py "$cache/images/debian.raw" assets/armdisk.img
