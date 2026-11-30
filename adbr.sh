#!/bin/bash
# adbr.sh "<shell command>" — run an ADB shell command on the TV, retrying through Wi-Fi drops.
S=${TV:-192.168.1.187:5555}
for t in $(seq 1 15); do
  o=$(adb -s $S shell "$1" 2>&1 </dev/null); rc=$?
  if [ $rc -eq 0 ] && ! echo "$o" | grep -qE "^(error: (closed|device offline)|adb: device offline)"; then printf '%s\n' "$o"; exit 0; fi
  adb disconnect $S >/dev/null 2>&1; adb connect $S >/dev/null 2>&1; sleep 2
done
echo "ADB FAILED: $o" >&2; exit 1
