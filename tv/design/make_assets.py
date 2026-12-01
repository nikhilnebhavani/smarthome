"""Generates the shared artwork for the TV home screen and the phone remote.

  launcher/res/drawable-nodpi/home_bg.jpg   1280x720 dark silk-wave background (TV)
  launcher/res/drawable-nodpi/brand.png     "Nebhavani's TV" brand mark (TV header)
  tvbridge/assets/bg.jpg                    portrait silk background (phone remote)
  tvbridge/assets/brand.png                 brand mark at 2x (phone remote header)

The brand uses the same rounded "N" and SF Rounded wordmark as the boot animation.
Usage: ../.venv/bin/python design/make_assets.py
"""
import math
import os
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "bootscreen"))
import make_bootscreen as boot  # noqa: E402  (shared N path and font)

CREAM = (217, 199, 160)


def silk(w, h, seed_shift=0.0):
    """Dark background with soft diagonal silk folds sweeping from the top-right."""
    S = 2
    W, H = w * S, h * S
    out = Image.new("L", (W, H), 0)
    d = ImageDraw.Draw(out)
    for y in range(H):                                   # very subtle vertical lift: 14 -> 6
        d.line([(0, y), (W, y)], fill=int(6 + 8 * (1 - y / H)))
    folds = [  # x0, y0, x-span, y-span, bend, width, level, blur   (relative to size)
        (1.10, -0.40, 1.05, 0.95, -0.12, 0.20, 44, 0.05),    # broad soft sheen
        (1.08, -0.22, 0.95, 0.80, -0.14, 0.09, 52, 0.020),   # main fold
        (1.12, -0.10, 0.85, 0.70, -0.16, 0.040, 58, 0.008),  # crisp highlight edge
        (1.18, 0.02, 0.75, 0.62, -0.17, 0.018, 50, 0.004),   # thin bright crease
        (1.25, 0.20, 0.60, 0.55, -0.15, 0.10, 30, 0.03),     # lower fold, faint
    ]
    for (x0, y0, xs, ys, bend, wid, level, blur) in folds:
        layer = Image.new("L", (W, H), 0)
        ld = ImageDraw.Draw(layer)
        n = 240
        prev = None
        for i in range(n + 1):
            t = i / n
            p = (W * (x0 + seed_shift) - t * W * xs, H * y0 + t * H * ys + math.sin(t * math.pi) * H * bend)
            if prev is not None:
                fade = 1.0 if t < 0.35 else ((1 - t) / 0.65) ** 1.2   # full strength, then taper away
                ld.line([prev, p], fill=int(level * fade), width=max(1, int(W * wid * (0.35 + 0.65 * fade))))
            prev = p
        out = ImageChops.add(out, layer.filter(ImageFilter.GaussianBlur(max(1, W * blur))))
    # darken the lower-left where the content sits, so cards stay readable
    shade = Image.new("L", (W, H), 0)
    sd = ImageDraw.Draw(shade)
    for x in range(W):
        sd.line([(x, 0), (x, H)], fill=int(255 * max(0.0, 1 - x / (W * 0.85)) * 0.55))
    out = Image.composite(Image.new("L", (W, H), 0), out, shade)
    out = out.resize((w, h), Image.LANCZOS)
    # fine grain (+-2 levels) hides 8-bit/JPEG banding in near-black gradients
    import random
    rnd = random.Random(7)
    grain = Image.frombytes("L", (w, h), bytes(rnd.randint(126, 130) for _ in range(w * h)))
    out = ImageChops.add(ImageChops.subtract(out, Image.new("L", (w, h), 2)), grain, 1.0, -126)
    return out.convert("RGB")


def brand(scale=1.0):
    """'Nebhavani's TV' in white with the rounded N, plus a thin cream swoosh under the name."""
    S = 4
    size = int(22 * scale * S)
    f = boot.font(size)
    cap, cap_top = boot.cap_height(f)
    stroke = boot.stem_width(f)
    pts, nw = boot.n_path(cap)
    gap = cap * 0.16
    text = "ebhavani’s TV"
    total = nw + stroke + gap + f.getlength(text)
    W, H = int(total + stroke * 2 + 8 * S), int(cap * 2.1)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    ox, oy = stroke, (H - cap) / 2 - cap * 0.18
    r = stroke / 2
    for (x, y) in pts:
        d.ellipse([ox + x - r, oy + y - r, ox + x + r, oy + y + r], fill=(255, 255, 255, 255))
    tx = ox + nw + stroke / 2 + gap
    d.text((tx, oy - cap_top), text, font=f, fill=(255, 255, 255, 255))
    # swoosh under "Nebhavani's": thin, tapering, slightly curved
    sw_end = tx + f.getlength("ebhavani’s")
    y0 = oy + cap + cap * 0.38
    for i in range(400):
        t = i / 399
        x = ox + (sw_end - ox) * t
        y = y0 - math.sin(t * math.pi) * cap * 0.10 + (t - 0.5) * cap * 0.05
        th = max(1.0, stroke * 0.42 * math.sin(t * math.pi) ** 0.8)
        d.ellipse([x - th / 2, y - th / 2, x + th / 2, y + th / 2], fill=CREAM + (255,))
    return img.resize((W // S, H // S), Image.LANCZOS)


def main():
    tv_dir = os.path.join(ROOT, "launcher", "res", "drawable-nodpi")
    os.makedirs(tv_dir, exist_ok=True)
    silk(1280, 720).save(os.path.join(tv_dir, "home_bg.jpg"), quality=92, optimize=True, progressive=False)
    brand(1.0).save(os.path.join(tv_dir, "brand.png"), optimize=True)
    ph = os.path.join(ROOT, "tvbridge", "assets")
    silk(780, 1688, seed_shift=0.15).save(os.path.join(ph, "bg.jpg"), quality=90, optimize=True)
    brand(2.0).save(os.path.join(ph, "brand.png"), optimize=True)
    for p in [os.path.join(tv_dir, "home_bg.jpg"), os.path.join(tv_dir, "brand.png"),
              os.path.join(ph, "bg.jpg"), os.path.join(ph, "brand.png")]:
        print(os.path.relpath(p, ROOT), os.path.getsize(p), "bytes", Image.open(p).size)


if __name__ == "__main__":
    main()
