#!/system/bin/sh
D=/mnt/media_rw/6841-B7FE/TV_BACKUP; cd $D || exit 1
V=$D/verify.log; echo "start $(date)" > $V
for p in mmcblk0boot0 mmcblk0boot1 reserved env frp factory vendor_boot recovery bootloader_up tee logo misc dtbo cri_data param odm_ext oem boot init_boot metadata vbmeta vbmeta_system recoverybak super; do
  a=$(sha256sum /dev/block/by-name/$p | cut -d' ' -f1); b=$(sha256sum $p.img 2>/dev/null | cut -d' ' -f1)
  [ -n "$b" ] && [ "$a" = "$b" ] && s=OK || s=BAD
  echo "$s $p $(stat -c %s $p.img 2>/dev/null) $a" >> $V
done
a=$(dd if=/dev/block/mmcblk0 bs=1M count=16 2>/dev/null | sha256sum | cut -d' ' -f1); b=$(sha256sum mmcblk0_first16M.img | cut -d' ' -f1)
[ "$a" = "$b" ] && echo "OK mmcblk0_first16M" >> $V || echo "BAD mmcblk0_first16M" >> $V
sync; echo "VERIFY_DONE $(date)" >> $V
