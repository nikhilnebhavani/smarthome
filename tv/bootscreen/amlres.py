"""Reads, extracts and rebuilds Amlogic AML_RES! resource images (the TV's `logo` partition).

Layout (version 2, little-endian), as found on this TV:
  header 64 B : crc32, version, "AML_RES!", total size, item count, align, reserved
  item   64 B : magic 0x27051956, 0, size, start, 0, next-item-header offset, 0, 0x900+index, name[32]
  data        : each item's bytes at `start`

Usage:
  amlres.py list    logo.img
  amlres.py extract logo.img outdir/
  amlres.py replace logo.img name new_file out.img     (rebuilds offsets, sizes and CRC)
"""
import os
import struct
import sys
import zlib

HEAD = struct.Struct("<II8sIII36s")      # 64 bytes
ITEM = struct.Struct("<IIIIIIII32s")     # 64 bytes
ITEM_MAGIC = 0x27051956


def parse(buf):
    crc, ver, magic, total, n, align, _ = HEAD.unpack_from(buf, 0)
    if magic != b"AML_RES!":
        raise SystemExit("not an AML_RES image")
    items = []
    for i in range(n):
        f = list(ITEM.unpack_from(buf, HEAD.size + i * ITEM.size))
        if f[0] != ITEM_MAGIC:
            raise SystemExit("bad item magic at %d" % i)
        name = f[8].split(b"\0", 1)[0].decode()
        items.append({"fields": f, "name": name, "size": f[2], "start": f[3],
                      "data": buf[f[3]:f[3] + f[2]]})
    return {"crc": crc, "ver": ver, "total": total, "align": align, "items": items}


def kind(data):
    if data[:2] == b"BM":
        w, h = struct.unpack_from("<ii", data, 18)
        return "BMP %dx%d %dbpp" % (w, h, struct.unpack_from("<H", data, 28)[0])
    if data[:2] == b"\x1f\x8b":
        return "gzip"
    return "raw " + data[:8].hex()


def crc_of(buf, total):
    # Amlogic's CRC-32: bytes 4..total, standard polynomial, init 0xFFFFFFFF, *no* final XOR.
    return (zlib.crc32(buf[4:total]) ^ 0xFFFFFFFF) & 0xFFFFFFFF


def build(img, items_data):
    """Lays items out again in order, aligned like the original, and recomputes sizes and CRC."""
    n = len(img["items"])
    align = img["align"] or 16
    pos = HEAD.size + n * ITEM.size
    out_items, blobs = [], []
    pos = (pos + align - 1) // align * align                # first item starts right after the headers
    for it, data in zip(img["items"], items_data):
        f = list(it["fields"])
        f[2], f[3] = len(data), pos
        out_items.append(f)
        blobs.append((pos, data))
        pos = (pos + len(data) + align) // align * align     # Amlogic always pads, even when already aligned
    total = pos
    for i, f in enumerate(out_items):                       # field 5 points to the following item header
        f[5] = HEAD.size + (i + 1) * ITEM.size if i + 1 < n else 0
    buf = bytearray(total)
    for i, f in enumerate(out_items):
        ITEM.pack_into(buf, HEAD.size + i * ITEM.size, *f)
    for p, d in blobs:
        buf[p:p + len(d)] = d
    HEAD.pack_into(buf, 0, 0, img["ver"], b"AML_RES!", total, n, img["align"], b"\0" * 36)
    struct.pack_into("<I", buf, 0, crc_of(buf, total))
    return bytes(buf)


def main():
    cmd, path = sys.argv[1], sys.argv[2]
    buf = open(path, "rb").read()
    img = parse(buf)
    if cmd == "list":
        print("version %d, %d items, total %d bytes, align %d, crc %08x (computed %08x)"
              % (img["ver"], len(img["items"]), img["total"], img["align"], img["crc"], crc_of(buf, img["total"])))
        for it in img["items"]:
            f = it["fields"]
            print("  %-18s start=%-8d size=%-8d %s   fields=%s" % (it["name"], it["start"], it["size"], kind(it["data"]),
                                                               [hex(x) for x in (f[1], f[4], f[5], f[6], f[7])]))
    elif cmd == "extract":
        out = sys.argv[3]
        os.makedirs(out, exist_ok=True)
        for it in img["items"]:
            data = it["data"]
            if data[:2] == b"\x1f\x8b":
                data = zlib.decompress(data, 16 + zlib.MAX_WBITS)
            ext = ".bmp" if data[:2] == b"BM" else ".bin"
            open(os.path.join(out, it["name"] + ext), "wb").write(data)
            print("extracted", it["name"] + ext, len(data), kind(data))
    elif cmd == "roundtrip":
        rebuilt = build(img, [it["data"] for it in img["items"]])
        same = rebuilt == buf[:img["total"]]
        print("round-trip identical:", same, "| original tail after data is all 0xFF/0x00:",
              set(buf[img["total"]:]) <= {0, 255})
        if not same:
            for i in range(min(len(rebuilt), img["total"])):
                if rebuilt[i] != buf[i]:
                    print("first difference at byte", i); break
    elif cmd == "replace":
        name, new_file, out_path = sys.argv[3], sys.argv[4], sys.argv[5]
        datas = [it["data"] for it in img["items"]]
        idx = [it["name"] for it in img["items"]].index(name)
        new = open(new_file, "rb").read()
        if img["items"][idx]["data"][:2] == b"\x1f\x8b":    # keep the original's gzip compression
            c = zlib.compressobj(9, zlib.DEFLATED, 16 + zlib.MAX_WBITS)
            new = c.compress(new) + c.flush()
        datas[idx] = new
        rebuilt = build(img, datas)
        open(out_path, "wb").write(rebuilt)
        print("wrote", out_path, len(rebuilt), "bytes; item", name, "now", len(new), "bytes")
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
