#!/system/bin/sh
# Runs ON the TV as root: dumps every partition to the USB hard disk, then verifies each one.
LOCK=/data/local/tmp/bk.lock
[ -f $LOCK ] && kill -0 $(cat $LOCK) 2>/dev/null && exit 0   # already running
echo $$ > $LOCK
M=$(ls -d /mnt/media_rw/*/ 2>/dev/null | head -1); [ -z "$M" ] && { rm -f $LOCK; exit 1; }
D=${M}TV_BACKUP; mkdir -p $D && cd $D || exit 1
L=$D/backup.log; echo "start $(date)" > $L; : > SHA256SUMS
getprop > getprop.txt; ls -l /dev/block/by-name/ > partitions.txt; cat /proc/partitions > proc_partitions.txt; pm list packages -f > packages.txt
dd if=/dev/block/mmcblk0 of=mmcblk0_first16M.img bs=1M count=16 2>/dev/null
for p in mmcblk0boot0 mmcblk0boot1 reserved env frp factory vendor_boot recovery bootloader_up tee logo misc dtbo cri_data param odm_ext oem boot init_boot metadata vbmeta vbmeta_system recoverybak super; do
  dd if=/dev/block/by-name/$p of=$p.img bs=1M 2>/dev/null; sync
  a=$(sha256sum /dev/block/by-name/$p | cut -d' ' -f1); b=$(sha256sum $p.img | cut -d' ' -f1)
  [ "$a" = "$b" ] && s=OK || s=MISMATCH
  echo "$s $p $(stat -c %s $p.img) $b" >> $L; echo "$b  $p.img" >> SHA256SUMS
done
a=$(dd if=/dev/block/mmcblk0 bs=1M count=16 2>/dev/null | sha256sum | cut -d' ' -f1); b=$(sha256sum mmcblk0_first16M.img | cut -d' ' -f1)
[ "$a" = "$b" ] && echo "OK mmcblk0_first16M" >> $L || echo "MISMATCH mmcblk0_first16M" >> $L
echo "$b  mmcblk0_first16M.img" >> SHA256SUMS
sync; echo "DONE $(date)" >> $L; rm -f $LOCK
