"""Copies the original logo's BMP header onto our logo so the TV's bootloader sees an
identical file layout (sizeImage, pixels-per-metre, 2 trailing padding bytes). Only the
picture changes.

Usage: python3 bootscreen/match_logo_header.py <original bootup_stm.bmp> <our bootup.bmp> <output bmp>
Example: python3 bootscreen/match_logo_header.py tv_backup/odm_ext_originals/bootup_stm.bmp \
             bootscreen/build/bootup.bmp bootscreen/build/bootup_stm.bmp
"""
import struct
import sys


def dims(b):
    w, h, planes, bpp = struct.unpack("<iiHH", b[18:30])
    return w, h, bpp


def main(orig_path, new_path, out_path):
    o = open(orig_path, "rb").read()
    n = open(new_path, "rb").read()
    if dims(o) != dims(n):
        sys.exit("size/depth mismatch: original %s, new %s" % (dims(o), dims(n)))
    w, h, bpp = dims(o)
    pixel_bytes = w * abs(h) * bpp // 8
    out = o[:54] + n[54:54 + pixel_bytes] + o[54 + pixel_bytes:]
    assert len(out) == len(o)
    open(out_path, "wb").write(out)
    print("wrote", out_path, len(out), "bytes")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
