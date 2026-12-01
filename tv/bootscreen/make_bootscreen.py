"""Generates the "Nebhavani's TV" boot sequence.

Power-on logo: the rounded monoline "N", centred.
Boot animation (one continuous design, starts exactly where the logo leaves off):
  1. the N as on the logo  ->  2. it dims and a white light traces along its stroke
  3. the N glides and shrinks into place  ->  4. "ebhavani's TV" rises in, letter by letter
  5. loop until Android is ready: a thin line underneath with a soft light sweeping across.

Outputs (bootscreen/build/):
  bootanimation.zip   Android boot animation (stored/uncompressed)
  bootup.bmp          1280x720 24-bit power-on logo (identical to animation frame 0)
  bootup_preview.png  / wordmark_preview.png / preview.gif  for review

Usage: ../.venv/bin/python bootscreen/make_bootscreen.py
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

REST = "ebhavani’s TV"
SCREEN = (1280, 720)
CANVAS = (1000, 260)          # small frame = less to decode per frame = smoother while Android boots
FPS = 30
SS = 3                        # supersampling for smooth edges
WORD_WIDTH = 900              # full wordmark width in pixels
MONO_SCALE = 1.75             # the power-on N is this much taller than the N inside the wordmark
DIM = 70                      # grey level of the N while the light traces it


# ----------------------------------------------------------------------------- metrics

def font(size):
    f = ImageFont.truetype(FONT, size)
    f.set_variation_by_name(WEIGHT)
    return f


def cap_height(f):
    l, t, r, b = f.getbbox("H")
    return b - t, t


def stem_width(f):
    l, t, r, b = f.getbbox("l")
    im = Image.new("L", (r + 40, b + 40), 0)
    ImageDraw.Draw(im).text((20, 20), "l", font=f, fill=255)
    mid = 20 + (t + b) // 2
    return max(2, sum(1 for x in range(im.width) if im.getpixel((x, mid)) > 127))


# ----------------------------------------------------------------------------- the N path

def n_path(h):
    """Centre-line of the rounded N in a box of height h (N-local coordinates, y down).
    Left stem up, small rounded top-left turn, diagonal down, wide rounded bottom-right U,
    right stem up. Returns evenly spaced points and the box width."""
    w = h * 1.10
    A, B, C, D = (0, h), (0, 0), (w, h), (w, 0)
    r_top, r_bot = h * 0.17, h * 0.27

    def lerp(a, b, t):
        return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)

    def dist(a, b):
        return math.hypot(b[0] - a[0], b[1] - a[1])

    raw = []

    def line(a, b):
        n = max(2, int(dist(a, b)))
        raw.extend(lerp(a, b, i / n) for i in range(n))

    def corner(p, c, q):
        for i in range(120):
            t = i / 119
            raw.append(lerp(lerp(p, c, t), lerp(c, q, t), t))

    b_in, b_out = lerp(B, A, r_top / dist(A, B)), lerp(B, C, r_top / dist(B, C))
    c_in, c_out = lerp(C, B, r_bot / dist(B, C)), lerp(C, D, r_bot / dist(C, D))
    line(A, b_in); corner(b_in, B, b_out); line(b_out, c_in); corner(c_in, C, c_out); line(c_out, D)
    raw.append(D)

    # resample evenly by arc length so the trace moves at a constant speed
    out, acc = [raw[0]], 0.0
    step = max(0.5, h / 400)
    for a, b in zip(raw, raw[1:]):
        d = dist(a, b)
        acc += d
        while acc >= step and d > 0:
            acc -= step
            out.append(lerp(a, b, 1 - acc / d))
    out.append(raw[-1])
    return out, w


def draw_n(img, cx, cy, h, stroke, level=255, trace=None):
    """Draws the N centred at (cx, cy) on an 'L' image at SS scale.
    trace = progress 0..1: dim N underneath, bright stroke up to the progress point."""
    pts, w = n_path(h * SS)
    ox, oy = cx * SS - w / 2, cy * SS - h * SS / 2
    r = stroke * SS / 2
    d = ImageDraw.Draw(img)

    def stamp(points, v):
        for (x, y) in points:
            d.ellipse([ox + x - r, oy + y - r, ox + x + r, oy + y + r], fill=v)

    if trace is None:
        stamp(pts, level)
        return
    stamp(pts, DIM)
    n = int(len(pts) * max(0.0, min(1.0, trace)))
    stamp(pts[:n], 255)


# ----------------------------------------------------------------------------- layout

def layout():
    size = 100
    for _ in range(3):
        f = font(size)
        cap, _ = cap_height(f)
        _, nw = n_path(cap)
        total = nw + stem_width(f) + cap * 0.16 + f.getlength(REST)
        size = int(size * WORD_WIDTH / total)
    f = font(size)
    cap, cap_top = cap_height(f)
    stroke = stem_width(f)
    _, nw = n_path(cap)
    n_w = nw + stroke
    gap = cap * 0.16
    total = n_w + gap + f.getlength(REST)
    cx, cy = CANVAS[0] / 2, CANVAS[1] / 2 - 8
    left = cx - total / 2
    tx = left + n_w + gap
    xs = [tx + f.getlength(REST[:i]) for i in range(len(REST))]   # keeps the font's kerning
    return dict(f=f, cap=cap, cap_top=cap_top, stroke=stroke, n_w=n_w, total=total, cx=cx, cy=cy,
                left=left, xs=xs, line_y=cy + cap / 2 + 26)


def smooth(t):
    t = max(0.0, min(1.0, t))
    return t * t * t * (t * (t * 6 - 15) + 10)       # smootherstep


def ramp(f, a, b):
    return smooth((f - a) / float(b - a))


# ----------------------------------------------------------------------------- frames

def compose(L, n_t=0.0, trace=None, level=255, letters=0.0, line=0.0, sweep=None):
    """n_t: 0 = big centred N, 1 = small N in the wordmark. letters: reveal progress in
    characters (fractional). line: underline opacity. sweep: underline light position 0..1."""
    W, H = CANVAS
    img = Image.new("L", (W * SS, H * SS), 0)
    e = smooth(n_t)
    big_h, small_h = L["cap"] * MONO_SCALE, L["cap"]
    h = big_h + (small_h - big_h) * e
    stroke = L["stroke"] * (MONO_SCALE + (1 - MONO_SCALE) * e)
    ncx = L["cx"] + (L["left"] + L["n_w"] / 2 - L["cx"]) * e
    draw_n(img, ncx, L["cy"], h, stroke, level=level, trace=trace)

    d = ImageDraw.Draw(img)
    big_font = ImageFont.truetype(FONT, L["f"].size * SS)
    big_font.set_variation_by_name(WEIGHT)
    top = (L["cy"] - L["cap"] / 2 - L["cap_top"]) * SS
    for i, ch in enumerate(REST):
        t = smooth(letters - i)                       # each letter takes 1 "character" of progress
        if t <= 0:
            continue
        dy = (1 - t) * 14 * SS
        d.text((L["xs"][i] * SS, top + dy), ch, font=big_font, fill=int(255 * t))

    if line > 0:
        y = L["line_y"] * SS
        x0, x1 = (L["cx"] - L["total"] * 0.22) * SS, (L["cx"] + L["total"] * 0.22) * SS
        base = int(48 * line)
        d.rounded_rectangle([x0, y, x1, y + 2 * SS], radius=SS, fill=base)
        if sweep is not None:
            span = x1 - x0
            head = x0 - span * 0.35 + (span * 1.7) * sweep   # enters and leaves off the line: seamless loop
            glow = span * 0.30
            for xi in range(int(x0), int(x1)):
                k = 1 - abs(xi - head) / glow
                if k > 0:
                    d.line([(xi, y), (xi, y + 2 * SS)], fill=int(base + (255 - base) * k * k))
    return img.resize(CANVAS, Image.LANCZOS)


def build_frames(L):
    intro = []
    for f in range(96):                                 # 3.2 s at 30 fps
        if f < 6:                                       # hold: identical to the power-on logo
            im = compose(L)
        elif f < 14:                                    # dim down
            im = compose(L, level=int(255 - (255 - DIM) * ramp(f, 6, 14)))
        elif f < 40:                                    # light traces along the N
            im = compose(L, trace=ramp(f, 14, 40))
        else:
            im = compose(L, n_t=ramp(f, 42, 64),        # glide + shrink into the wordmark
                         letters=max(0.0, (f - 56) / 2.2),  # letters rise in, staggered
                         line=ramp(f, 82, 94))
        intro.append(im)
    loop = [compose(L, n_t=1, letters=99, line=1, sweep=i / 48) for i in range(48)]   # 1.6 s loop
    return intro, loop


def png(img):
    b = io.BytesIO()
    img.convert("L").save(b, "PNG", optimize=True)   # greyscale: 1/3 the size, decodes faster
    return b.getvalue()


def main():
    os.makedirs(OUT, exist_ok=True)
    L = layout()
    intro, loop = build_frames(L)

    desc = "%d %d %d\nc 1 0 part0\nf 0 0 part1 10\n" % (CANVAS[0], CANVAS[1], FPS)
    zpath = os.path.join(OUT, "bootanimation.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.writestr("desc.txt", desc)
        for i, im in enumerate(intro):
            z.writestr("part0/%03d.png" % i, png(im))
        for i, im in enumerate(loop):
            z.writestr("part1/%03d.png" % i, png(im))

    logo = Image.new("RGB", SCREEN, (0, 0, 0))
    logo.paste(intro[0].convert("RGB"), ((SCREEN[0] - CANVAS[0]) // 2, (SCREEN[1] - CANVAS[1]) // 2))
    logo.save(os.path.join(OUT, "bootup.bmp"), "BMP")
    logo.save(os.path.join(OUT, "bootup_preview.png"))
    loop[20].convert("RGB").save(os.path.join(OUT, "wordmark_preview.png"))

    gif = []
    for im in intro + loop * 3:
        fr = Image.new("L", (800, 450), 0)
        fr.paste(im.resize((800, 208), Image.LANCZOS), (0, 121))
        gif.append(fr.convert("P"))
    gif[0].save(os.path.join(OUT, "preview.gif"), save_all=True, append_images=gif[1:],
                duration=int(1000 / FPS), loop=0, optimize=True)

    print("font size %d, cap %d px, stroke %d px, wordmark %d px"
          % (L["f"].size, L["cap"], L["stroke"], L["total"]))
    print("bootanimation.zip %d bytes: %d intro + %d loop frames, %dx%d @ %d fps"
          % (os.path.getsize(zpath), len(intro), len(loop), CANVAS[0], CANVAS[1], FPS))


if __name__ == "__main__":
    main()
