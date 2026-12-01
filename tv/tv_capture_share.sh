#!/bin/bash
# Records ALL traffic of devices joined to the Mac's Internet Sharing network (bridge100).
# Run:  sudo ./tv_capture_share.sh      (Ctrl+C to stop)
IFACE="${IFACE:-bridge100}"
OUT="$(dirname "$0")/captures"
mkdir -p "$OUT"
FILE="$OUT/tvshare_$(date +%Y%m%d_%H%M%S).pcap"
if ! ifconfig "$IFACE" >/dev/null 2>&1; then
  echo "$IFACE not found — is Internet Sharing turned ON?"; exit 1
fi
trap 'chmod 644 "$FILE"; echo; echo "Stopped. Saved: $FILE"; exit 0' INT TERM
echo "Recording everything on $IFACE to $FILE  — Ctrl+C to stop."
tcpdump -i "$IFACE" -n -s 0 -U -w "$FILE" "not arp" &
wait $!
