#!/bin/bash
# Resilient backup: pulls each partition in 8 MB chunks over ADB, verifies every chunk's SHA-256
# against the TV, retries on failure, then verifies the whole partition.
S=192.168.1.187:5555; CH=8
D="$(cd "$(dirname "$0")" && pwd)/tv_backup"; cd "$D" || exit 1
a(){ adb -s $S "$@"; }
reconn(){ adb disconnect $S >/dev/null 2>&1; adb connect $S >/dev/null 2>&1; sleep 2; }
rsh(){ local o; for t in $(seq 1 15); do o=$(a shell "$1" 2>/dev/null) && [ -n "$o" ] && { echo "$o"; return 0; }; reconn; done; return 1; }
for f in getprop:"getprop" partitions:"ls -l /dev/block/by-name/" proc_partitions:"cat /proc/partitions" packages:"pm list packages -f"; do rsh "${f#*:}" > "${f%%:*}.txt"; done
PARTS="mmcblk0boot0 mmcblk0boot1 reserved env frp factory vendor_boot recovery bootloader_up tee logo misc dtbo cri_data param odm_ext oem boot init_boot metadata vbmeta vbmeta_system recoverybak super"
: > SHA256SUMS
for p in $PARTS; do
  dev=$(rsh "readlink -f /dev/block/by-name/$p"); nm=$(basename $dev)
  bytes=$(rsh "cat /sys/class/block/$nm/size"); bytes=$((bytes*512)); n=$(( (bytes + CH*1048576 - 1) / (CH*1048576) ))
  printf "== %-14s %10d bytes, %d chunks: " $p $bytes $n
  : > $p.img
  for ((i=0;i<n;i++)); do
    ok=0
    for t in $(seq 1 20); do
      a exec-out "dd if=$dev bs=1M skip=$((i*CH)) count=$CH 2>/dev/null" > .chunk 2>/dev/null
      want=$(rsh "dd if=$dev bs=1M skip=$((i*CH)) count=$CH 2>/dev/null | sha256sum | cut -d' ' -f1")
      got=$(shasum -a 256 .chunk | cut -d' ' -f1)
      [ -n "$want" ] && [ "$want" = "$got" ] && { cat .chunk >> $p.img; ok=1; break; }
      reconn
    done
    [ $ok = 1 ] && printf "." || { printf " CHUNK %d FAILED\n" $i; continue 2; }
  done
  want=$(rsh "sha256sum $dev | cut -d' ' -f1"); got=$(shasum -a 256 $p.img | cut -d' ' -f1)
  [ "$want" = "$got" ] && echo " OK" || echo " MISMATCH"
  echo "$got  $p.img" >> SHA256SUMS
done
# raw first 16 MB of the eMMC user area (Amlogic bootloader lives here)
for t in $(seq 1 20); do a exec-out "dd if=/dev/block/mmcblk0 bs=1M count=16 2>/dev/null" > mmcblk0_first16M.img; w=$(rsh "dd if=/dev/block/mmcblk0 bs=1M count=16 2>/dev/null | sha256sum | cut -d' ' -f1"); g=$(shasum -a 256 mmcblk0_first16M.img | cut -d' ' -f1); [ "$w" = "$g" ] && { echo "== mmcblk0_first16M OK"; echo "$g  mmcblk0_first16M.img" >> SHA256SUMS; break; }; reconn; done
rm -f .chunk; echo ALL_DONE
