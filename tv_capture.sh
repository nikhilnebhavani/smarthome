#!/bin/bash
# Turns this Mac into the TV's gateway and records everything the TV sends out.
# Run:  sudo ./tv_capture.sh            (Ctrl+C to stop; settings are restored)
TV_IP="${TV_IP:-192.168.1.187}"
IFACE="${IFACE:-en0}"
OUT="$(dirname "$0")/captures"
mkdir -p "$OUT"
FILE="$OUT/tv_$(date +%Y%m%d_%H%M%S).pcap"

OLD_FWD=$(sysctl -n net.inet.ip.forwarding)
OLD_RED=$(sysctl -n net.inet.ip.redirect)
restore() {
  sysctl -w net.inet.ip.forwarding="$OLD_FWD" >/dev/null
  sysctl -w net.inet.ip.redirect="$OLD_RED" >/dev/null
  chmod 644 "$FILE" 2>/dev/null
  echo; echo "Stopped. Forwarding restored. Capture saved: $FILE"
  echo "Remember to set the TV's IP settings back to DHCP when finished."
  exit 0
}
trap restore INT TERM

sysctl -w net.inet.ip.forwarding=1 >/dev/null   # pass TV packets on to the router
sysctl -w net.inet.ip.redirect=0 >/dev/null     # don't tell the TV to bypass us
echo "Mac is now forwarding for $TV_IP on $IFACE."
echo "Recording to $FILE  — use the TV normally, leave it idle a while too. Ctrl+C to stop."
tcpdump -i "$IFACE" -n -s 0 -U -w "$FILE" "host $TV_IP and not arp" &
wait $!
restore
