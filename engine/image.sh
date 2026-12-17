#!/bin/bash
set -euo pipefail
umask 022
root=$1
out=$2
mkdir -p "$out" "$root"/{dev,sys,proc,tmp,root,run,usr/local/bin,home/pocket,sbin}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp"/{dev,proc,sys,new,bin}
cp "$root/bin/busybox" "$tmp/bin/"
install -m755 engine/init "$tmp/init"
for m in virtio virtio_ring virtio_mmio virtio_blk failover net_failover virtio_net virtio-rng; do
    cp "$(find "$root/lib/modules" -name "$m.ko" -print -quit)" "$tmp/"
done
python3 debian/image.py "$tmp" "$out/init.img"
cp "$root"/boot/vmlinuz-* "$out/kernel.bin"
install -m755 engine/pocket "$root/sbin/pocket"
for f in exchange action session desktop packages web online runapp dns develop; do install -m755 engine/$f "$root/usr/local/bin/$f"; done
install -m755 tests/guest-benchmark.py "$root/usr/local/bin/pocket-guest-benchmark"
rustc --edition 2021 -C linker=rust-lld -C opt-level=3 -C strip=symbols -C panic=abort --target aarch64-unknown-linux-musl native/metrics.rs -o "$tmp/metrics"
install -m755 "$tmp/metrics" "$root/usr/local/bin/metrics"
glib-compile-schemas "$root/usr/share/glib-2.0/schemas"
update-mime-database "$root/usr/share/mime" 2>/dev/null
chmod 755 "$root/opt"
install -m644 engine/jwm.xml "$root/opt/jwm.xml"
install -m644 engine/start.html "$root/opt/start.html"
mkdir -p "$root/etc/ssl/certs"
cat "$root"/usr/share/ca-certificates/mozilla/*.crt > "$root/etc/ssl/certs/ca-certificates.crt"
cd "$root"
ln -sf bash bin/sh
ln -sf mawk usr/bin/awk
ln -sf xterm usr/bin/x-terminal-emulator
ln -sf nano usr/bin/editor
mkdir -p var/cache/apt/archives/partial var/lib/apt/lists/partial etc/sudoers.d
touch etc/sudoers.d/pocket
chmod 640 etc/sudoers.d/pocket
echo "pocket ALL=(ALL) NOPASSWD: ALL" >etc/sudoers.d/pocket
chmod 440 etc/sudoers.d/pocket
for app in mount umount ip hostname poweroff reboot sync awk grep sed find ps which cat; do
    [ -e bin/$app ] || ln -sf busybox bin/$app
done
mkdir -p home/pocket/.config/xfce4/xfconf/xfce-perchannel-xml
cp etc/xdg/xfce4/panel/default.xml home/pocket/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml
echo 'root:x:0:0:root:/root:/bin/bash
pocket:x:1100:1100:Pocket:/home/pocket:/bin/bash
_apt:x:42:65534:APT:/nonexistent:/bin/false
nobody:x:65534:65534:nobody:/nonexistent:/bin/false' >etc/passwd
echo 'root:x:0:
pocket:x:1100:
nogroup:x:65534:' >etc/group
echo "auth required pam_unix.so" >etc/pam.d/common-auth
echo "account required pam_unix.so" >etc/pam.d/common-account
echo "session required pam_unix.so" >etc/pam.d/common-session-noninteractive
cp etc/pam.d/common-session-noninteractive etc/pam.d/common-session
echo "password required pam_unix.so" >etc/pam.d/common-password
printf "root:!:19000:0:99999:7:::\npocket:!:19000:0:99999:7:::\n" >etc/shadow
chmod 600 etc/shadow
echo '127.0.0.1 localhost pocket' >etc/hosts
echo 'nameserver 10.0.2.3' >etc/resolv.conf
echo 'deb [signed-by=/usr/share/keyrings/debian-archive-keyring.gpg] https://deb.debian.org/debian bookworm main
deb [signed-by=/usr/share/keyrings/debian-archive-keyring.gpg] https://deb.debian.org/debian-security bookworm-security main' >etc/apt/sources.list
cat >etc/apt/apt.conf.d/90pocket <<'EOF'
Acquire::Languages "none";
Acquire::Retries "2";
Acquire::ForceIPv4 "true";
Acquire::https::Timeout "40";
Acquire::GzipIndexes "true";
APT::Install-Recommends "false";
EOF
mkdir -p etc/firefox-esr
cat >usr/lib/firefox-esr/defaults/pref/pocket.js <<'EOF'
pref("browser.shell.checkDefaultBrowser", false);
pref("browser.startup.homepage_override.mstone", "ignore");
pref("browser.aboutwelcome.enabled", false);
pref("browser.startup.homepage", "file:///opt/start.html");
pref("dom.ipc.processCount", 2);
pref("dom.ipc.processCount.webIsolated", 1);
pref("browser.cache.disk.capacity", 65536);
EOF
cd - >/dev/null
truncate -s 0 "$out/debian.raw"
mke2fs -q -t ext4 -F -b 4096 -m 0 -E lazy_itable_init=1 -d "$root" "$out/debian.raw" 4G
