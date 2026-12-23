#!/usr/bin/env bash
set -euo pipefail
umask 077
secret="$HOME/.config/agenthub/gateway"
if [[ ! -e "$secret" ]]; then
    (set -o noclobber; openssl rand -hex 32 > "$secret")
fi
chmod 600 "$secret"
grep -qxE '[a-f0-9]{64}' "$secret"
hashfile=$(mktemp)
trap 'rm -f "$hashfile"' EXIT
printf 'agenthub:' > "$hashfile"
openssl passwd -6 -stdin < "$secret" >> "$hashfile"
sudo install -m 640 -o root -g www-data "$hashfile" /etc/nginx/agenthub.htpasswd
