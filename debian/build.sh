#!/bin/bash
set -euo pipefail
cache=${DEB_CACHE:-.deb-cache}
bash debian/get.sh "$cache"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
root="$work/root"
umask 022
while read -r sha path; do
    f="$cache/${path##*/}"
    dpkg-deb -x "$f" "$root"
done <debian/packages.lock
cp "$root"/boot/vmlinuz-* assets/debian.bin
rm -rf "$root"/{boot,lib/modules,usr/share/{locale,man,info},usr/lib/modules}
mkdir -p "$root"/{dev,proc,sys,tmp,root,run,sbin,usr/sbin}
chmod 1777 "$root/tmp"
install -m755 debian/init "$root/init"
ln -s python3.11 "$root/usr/bin/python3"
ln -sf bash "$root/bin/sh"
echo 'root:x:0:0:root:/root:/bin/bash' > "$root/etc/passwd"
echo 'root:x:0:' > "$root/etc/group"
echo 'print("Hello from Debian!")' > "$root/root/hello.py"
python3 debian/image.py "$root" assets/debian.img
