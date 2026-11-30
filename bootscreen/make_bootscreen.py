"""Generates the "Nebhavani's TV" boot sequence: a rounded monoline "N" power-on logo and a
boot animation where that same N shrinks, slides left and "ebhavani's TV" types in after it.

Outputs (bootscreen/build/):
  bootanimation.zip  Android boot animation (stored/uncompressed, as Android requires)
  bootup.bmp         1280x720 24-bit power-on logo (the N alone, identical to animation frame 0)
  bootup_preview.png PNG of the logo, for review
  preview.gif        Preview of the animation, for review

Usage: .venv/bin/python bootscreen/make_bootscreen.py
"""
import io
import math
import os
import zipfile

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "build")
FONT = "/System/Library/Fonts/SFNSRounded.ttf"
WEIGHT = "Medium"

REST = "ebhavani’s TV"   # typed after the N
SCREEN = (1280, 720)
CANVAS = (1280, 400)          # animation frame (Android centres it; smaller = lighter to decode)
FPS = 24
SS = 3                        # supersampling for smooth edges
WORD_WIDTH = 940              # target width of the full wordmark in pixels
MONO_SCALE = 1.75             # power-on N is this much taller than the N inside the wordmark


# ----------------------------------------------------------------------------- font metrics

def font(size):
    f = ImageFont.truetype(FONT, size)
    f.set_variation_by_name(WEIGHT)
    return f


def cap_height(f):
    l, t, r, b = f.getbbox("H")
    return b - t, t


def stem_width(f):
    """Measures the vertical stroke of 'l' so the drawn N matches the font's line weight."""
    l, t, r, b = f.getbbox("l")
    im = Image.new("L", (r + 40, b + 40), 0)
    ImageDraw.Draw(im).text((20, 20), "l", font=f, fill=255)
    mid = 20 + (t + b) // 2
    row = [im.getpixel((x, mid)) for x in range(im.width)]
    return max(2, sum(1 for v in row if v > 127))


# ----------------------------------------------------------------------------- the N

def n_mask(height, stroke):
    """Rounded monoline N: left stem up, rounded top-left turn, diagonal down, rounded
    bottom-right turn, right stem up. Round caps. Returns an 'L' mask (white = ink)."""
    h = height * SS
    sw = stroke * SS
    width_ratio = 1.10                     # N box width / height (centre-line), like the reference
    w = h * width_ratio
    pad = sw
    W, H = int(w + 2 * pad), int(h + 2 * pad)
    img = Image.new("L", (W, H), 0)
    d = ImageDraw.Draw(img)

    half = sw / 2
    x0, x1 = pad + half, pad + w - half    # stroke centre-lines
    y0, y1 = pad + half, pad + h - half
    pts = [(x0, y1), (x0, y0), (x1, y1), (x1, y0)]   # bottom-left, top-left, bottom-right, top-right
    r_top, r_bot = h * 0.17, h * 0.27               # small top-left corner, wider bottom-right U

    def lerp(a, b, t):
        return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)

    def seglen(a, b):
        return math.hypot(b[0] - a[0], b[1] - a[1])

    # Build a smooth centre-line: straight segments joined by quadratic curves at the 2 corners.
    path = []
    def line(a, b):
        n = max(2, int(seglen(a, b) / 2))
        path.extend(lerp(a, b, i / n) for i in range(n + 1))
    def corner(p_in, c, p_out):
        n = 60
        for i in range(n + 1):
            t = i / n
            a = lerp(p_in, c, t)
            b = lerp(c, p_out, t)
            path.append(lerp(a, b, t))

    A, B, C, D = pts
    b_in = lerp(B, A, r_top / seglen(A, B))
    b_out = lerp(B, C, r_top / seglen(B, C))
    c_in = lerp(C, B, r_bot / seglen(B, C))
    c_out = lerp(C, D, r_bot / seglen(C, D))
    line(A, b_in)
    corner(b_in, B, b_out)
    line(b_out, c_in)
    corner(c_in, C, c_out)
    line(c_out, D)

    for (x, y) in path:                    # stamp round brush along the path
        d.ellipse([x - half, y - half, x + half, y + half], fill=255)
    return img.resize((max(1, W // SS), max(1, H // SS)), Image.LANCZOS), pad / SS


# ----------------------------------------------------------------------------- layout

def layout():
    """Finds the font size that makes the wordmark WORD_WIDTH wide, and all positions."""
    size = 100
    for _ in range(3):
        f = font(size)
        cap, _ = cap_height(f)
        stroke = stem_width(f)
        nm, npad = n_mask(cap, stroke)
        n_w = nm.width - 2 * npad
        gap = cap * 0.16
        total = n_w + gap + f.getlength(REST)
        size = int(size * WORD_WIDTH / total)
    f = font(size)
    cap, cap_top = cap_height(f)
    stroke = stem_width(f)
    small, spad = n_mask(cap, stroke)
    big, bpad = n_mask(cap * MONO_SCALE, stroke * MONO_SCALE)
    n_w = small.width - 2 * spad
    gap = cap * 0.16
    total = n_w + gap + f.getlength(REST)
    cx, cy = CANVAS[0] / 2, CANVAS[1] / 2
    word_left = cx - total / 2
    return dict(f=f, cap=cap, cap_top=cap_top, stroke=stroke, small=small, spad=spad, big=big, bpad=bpad,
                n_w=n_w, gap=gap, total=total, cx=cx, cy=cy, word_left=word_left)


def ease(t):
    t = max(0.0, min(1.0, t))
    return t * t * (3 - 2 * t)                 # smoothstep


def frame(L, n_t, typed, cursor):
    """n_t: 0 = big N centred (logo), 1 = small N at wordmark position."""
    img = Image.new("L", CANVAS, 0)
    # N: interpolate size and position
    e = ease(n_t)
    target_h = L["cap"] * (MONO_SCALE + (1 - MONO_SCALE) * e)
    src = L["big"] if e < 0.5 else L["small"]
    pad = L["bpad"] if e < 0.5 else L["spad"]
    scale = target_h / (src.height - 2 * pad)
    nm = src.resize((max(1, int(src.width * scale)), max(1, int(src.height * scale))), Image.LANCZOS)
    p = pad * scale
    big_center_x = L["cx"]
    small_center_x = L["word_left"] + L["n_w"] / 2
    ncx = big_center_x + (small_center_x - big_center_x) * e
    img.paste(255, (int(round(ncx - nm.width / 2)), int(round(L["cy"] - nm.height / 2))), nm)

    # Typed text, baseline aligned so caps sit exactly beside the N
    text_x = L["word_left"] + L["n_w"] + L["gap"]
    text_top = L["cy"] - L["cap"] / 2 - L["cap_top"]
    d = ImageDraw.Draw(img)
    s = REST[:typed]
    if s:
        d.text((text_x, text_top), s, font=L["f"], fill=255)
    if cursor:
        cx = text_x + L["f"].getlength(s) + (L["gap"] * 0.5 if s else 0)
        cw = max(2, int(L["stroke"] * 0.55))
        top = L["cy"] - L["cap"] * 0.62
        bot = L["cy"] + L["cap"] * 0.62
        d.rounded_rectangle([cx, top, cx + cw, bot], radius=cw / 2, fill=255)
    return img.convert("RGB")


def sequences(L):
    intro = []
    for _ in range(10):                                   # 0.4 s: N alone (same as power-on logo)
        intro.append(frame(L, 0, 0, False))
    for i in range(18):                                   # 0.75 s: N shrinks and slides left
        intro.append(frame(L, (i + 1) / 18, 0, i > 12))
    for k in range(1, len(REST) + 1):                     # ~1.1 s: type, 2 frames per character
        for _ in range(2):
            intro.append(frame(L, 1, k, True))
    for i in range(24):                                   # 1 s: cursor blinks twice, then rests
        intro.append(frame(L, 1, len(REST), (i // 6) % 2 == 0 and i < 18))
    final = [frame(L, 1, len(REST), False)]
    return intro, final


def png(img):
    b = io.BytesIO()
    img.save(b, "PNG", optimize=True)
    return b.getvalue()


def main():
    os.makedirs(OUT, exist_ok=True)
    L = layout()
    intro, final = sequences(L)

    desc = "%d %d %d\nc 1 0 part0\nf 0 0 part1 8\n" % (CANVAS[0], CANVAS[1], FPS)
    zpath = os.path.join(OUT, "bootanimation.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.writestr("desc.txt", desc)
        for i, im in enumerate(intro):
            z.writestr("part0/%03d.png" % i, png(im))
        for i, im in enumerate(final):
            z.writestr("part1/%03d.png" % i, png(im))

    # Power-on logo = frame 0 placed on the full screen, so the hand-off is seamless.
    logo = Image.new("RGB", SCREEN, (0, 0, 0))
    logo.paste(intro[0], (0, (SCREEN[1] - CANVAS[1]) // 2))
    logo.save(os.path.join(OUT, "bootup.bmp"), "BMP")
    logo.save(os.path.join(OUT, "bootup_preview.png"))

    gif = []
    for im in intro + final * 24:
        f = Image.new("RGB", (960, 540), (0, 0, 0))
        small = im.resize((960, 300), Image.LANCZOS)
        f.paste(small, (0, 120))
        gif.append(f.convert("P", palette=Image.ADAPTIVE, colors=32))
    gif[0].save(os.path.join(OUT, "preview.gif"), save_all=True, append_images=gif[1:],
                duration=int(1000 / FPS), loop=0, optimize=True)
    final[0].save(os.path.join(OUT, "wordmark_preview.png"))

    print("font size %d, cap %d px, stroke %d px, wordmark %d px wide"
          % (L["f"].size, L["cap"], L["stroke"], L["total"]))
    print("bootanimation.zip %d bytes, %d + %d frames (%.1f s intro)"
          % (os.path.getsize(zpath), len(intro), len(final), len(intro) / FPS))


if __name__ == "__main__":
    main()
