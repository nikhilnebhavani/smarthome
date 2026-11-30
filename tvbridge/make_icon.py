"""Draws the 180x180 home-screen icon (a D-pad ring on a dark gradient). Standard library only.

Usage: python3 make_icon.py   ->  assets/icon.png
"""
import math
import os
import struct
import zlib

S = 180


def pixel(x, y):
    t = (x + y) / (2 * S)
    bg = (int(11 + 19 * t), int(16 + 11 * t), int(32 + 43 * t))
    cx = cy = S / 2
    d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
    if 26 <= d <= 32:                    # inner OK button ring
        return (124, 156, 255)
    if d < 26:
        return (124, 156, 255) if d < 22 else bg
    if 56 <= d <= 62:                    # outer ring
        return (238, 241, 248)
    # four arrow dots on the outer ring area
    for ax, ay in ((cx, cy - 44), (cx, cy + 44), (cx - 44, cy), (cx + 44, cy)):
        if math.hypot(x + 0.5 - ax, y + 0.5 - ay) < 7:
            return (238, 241, 248)
    return bg


def main():
    raw = b"".join(b"\x00" + b"".join(bytes(pixel(x, y)) for x in range(S)) for y in range(S))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", S, S, 8, 2, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "icon.png")
    with open(out, "wb") as f:
        f.write(png)
    print(out, len(png), "bytes")


if __name__ == "__main__":
    main()
