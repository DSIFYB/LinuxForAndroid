#!/bin/bash
set -euo pipefail
mkdir -p "$1"
while read -r sha path; do
    f="$1/${path##*/}"
    if [[ ! -f $f ]] || ! echo "$sha  $f" | sha256sum --status -c -; then
        curl --retry 2 -fsSL "https://deb.debian.org/debian/$path" -o "$f"
        echo "$sha  $f" | sha256sum -c -
    fi
done <debian/packages.lock
