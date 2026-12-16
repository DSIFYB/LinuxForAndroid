#!/bin/bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp"/{dev,proc,sys,bin,root,etc,tmp}
cp "$1/bin/busybox" "$tmp/bin/"
cp "$1/etc/debian_version" "$tmp/etc/"
cp "$1"/boot/vmlinuz-* assets/pc.bin
install -m755 engine/x64 "$tmp/init"
python3 debian/image.py "$tmp" assets/pc.img
