#!/bin/bash
# Makes the AOSP test emulator feel like the 512 MB TV by locking RAM in ramfs (cannot be
# swapped or reclaimed) in 32 MB steps until free memory (MemAvailable) drops to what the
# real TV shows with the launcher running (~180 MB). Stepping avoids freezing the emulator.
# Must run after every emulator boot (ramfs is cleared on reboot).
# Usage: sim/limit_ram.sh [TARGET_FREE_MB]     (default 180)
set -e
D=${EMU:-emulator-5554}
TARGET=${1:-180}
adb -s "$D" root >/dev/null; sleep 2
adb -s "$D" shell "setenforce 0; mkdir -p /mnt/ramlock; mountpoint -q /mnt/ramlock || mount -t ramfs ramfs /mnt/ramlock"
i=0
while :; do
  avail=$(adb -s "$D" shell "awk '/MemAvailable/{print int(\$2/1024)}' /proc/meminfo" | tr -d '\r')
  [ "$avail" -le $((TARGET + 32)) ] && break
  adb -s "$D" shell "dd if=/dev/zero of=/mnt/ramlock/b$i bs=1M count=32 2>/dev/null"
  i=$((i + 1))
  sleep 0.3
done
adb -s "$D" shell "setenforce 1"
echo "locked $((i * 32)) MB; free now ${avail} MB (target ${TARGET} MB)"
