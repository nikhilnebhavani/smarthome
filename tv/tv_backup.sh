#!/bin/bash
# Full partition backup of the TV over ADB (root). Skips userdata/cache.
S=192.168.1.187:5555
D="$(dirname "$0")/tv_backup"
cd "$D" || exit 1
adb -s $S shell getprop > getprop.txt
adb -s $S shell 'ls -l /dev/block/by-name/' > partitions.txt
adb -s $S shell cat /proc/partitions > proc_partitions.txt
adb -s $S shell pm list packages -f > packages.txt
echo "== mmcblk0 first 16MB (bootloader area)"
adb -s $S exec-out "dd if=/dev/block/mmcblk0 bs=1M count=16 2>/dev/null" > mmcblk0_first16M.img
for p in mmcblk0boot0 mmcblk0boot1 reserved env frp factory vendor_boot recovery bootloader_up tee logo misc dtbo cri_data param odm_ext oem boot init_boot metadata vbmeta vbmeta_system recoverybak super; do
  printf "== %-14s " "$p"
  adb -s $S exec-out "dd if=/dev/block/by-name/$p bs=1M 2>/dev/null" > "$p.img"
  remote=$(adb -s $S shell "sha256sum /dev/block/by-name/$p" | awk '{print $1}')
  local=$(shasum -a 256 "$p.img" | awk '{print $1}')
  size=$(stat -f %z "$p.img")
  if [ "$remote" = "$local" ]; then echo "OK  $size bytes"; else echo "MISMATCH ($size bytes)"; fi
  echo "$local  $p.img" >> SHA256SUMS
done
echo DONE
