"""Generates the black & white "Nebhavani's TV" power-on logo and boot animation.

Outputs (in bootscreen/build/):
  bootanimation.zip  Android boot animation (stored, uncompressed, as Android requires)
  bootup.bmp         1280x720 24-bit power-on logo (same format as the TV's bootup_stm.bmp)
  preview.gif        Preview of the animation for review on the Mac

Usage: .venv/bin/python bootscreen/make_bootscreen.py
"""
import io
import os
import zipfile

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "build")
FONT = "/System/Library/Fonts/Avenir Next.ttc"
MEDIUM, DEMI = 5, 2  # face indexes in Avenir Next.ttc

TITLE = "Nebhavani’s TV"
SUBTITLE = "SMART HOME"
SCREEN = (1280, 720)       # TV UI resolution
CANVAS = (900, 360)        # animation frame size (centred by Android; smaller = lighter to decode)
FPS = 30
SS = 2                     # supersampling factor for smooth edges

WHITE, LINE_BASE, GREY = 255, 150, 120


def ease_out(t):
    t = max(0.0, min(1.0, t))
    return 1 - (1 - t) ** 3


def ramp(f, start, end):
    return ease_out((f - start) / float(end - start))


def text_width(font, s, tracking):
    return sum(font.getlength(c) for c in s) + tracking * (len(s) - 1)


def draw_tracked(draw, cx, y, s, font, tracking, fill):
    """Draws text centred on cx with extra letter spacing."""
    x = cx - text_width(font, s, tracking) / 2
    for c in s:
        draw.text((x, y), c, font=font, fill=fill)
        x += font.getlength(c) + tracking


def compose(size, title_a=1.0, title_track=6, title_dy=0, line_w=420, sub_a=1.0, glint_x=None):
    """One frame. All sizes are in output pixels; drawn at SS x and downscaled."""
    w, h = size
    img = Image.new("L", (w * SS, h * SS), 0)
    d = ImageDraw.Draw(img)
    cx, cy = w * SS / 2, h * SS / 2

    title_font = ImageFont.truetype(FONT, 64 * SS, index=DEMI)
    sub_font = ImageFont.truetype(FONT, 17 * SS, index=MEDIUM)

    # Title
    if title_a > 0:
        ty = cy - 70 * SS + title_dy * SS
        draw_tracked(d, cx, ty, TITLE, title_font, title_track * SS, int(WHITE * title_a))

    # Line under the title
    ly = cy + 32 * SS
    if line_w > 0:
        half = line_w * SS / 2
        d.rectangle([cx - half, ly, cx + half, ly + 2 * SS - 1], fill=LINE_BASE if glint_x is not None else WHITE)
        if glint_x is not None:
            # soft white glint travelling along the line
            gw = 90 * SS
            gx = cx - half + glint_x * SS
            for i in range(int(-gw), int(gw)):
                x = gx + i
                if cx - half <= x <= cx + half:
                    a = 1 - abs(i) / gw
                    v = int(LINE_BASE + (WHITE - LINE_BASE) * a * a)
                    d.line([(x, ly), (x, ly + 2 * SS - 1)], fill=v)

    # Subtitle
    if sub_a > 0:
        draw_tracked(d, cx, ly + 22 * SS, SUBTITLE, sub_font, 7 * SS, int(GREY * sub_a))

    return img.resize(size, Image.LANCZOS).convert("RGB")


def intro_frames():
    frames = []
    for f in range(54):                                    # 1.8 s
        line = 420 * ramp(f, 0, 18)
        a = ramp(f, 8, 30)
        frames.append(compose(CANVAS, title_a=a, title_track=6 + 14 * (1 - a), title_dy=10 * (1 - a),
                              line_w=line, sub_a=ramp(f, 28, 44)))
    return frames


def loop_frames():
    frames = []
    n = 36                                                 # 1.2 s loop
    for f in range(n):
        x = -100 + (420 + 200) * f / (n - 1)               # glint enters and leaves off-line: seamless loop
        frames.append(compose(CANVAS, glint_x=x))
    return frames


def png_bytes(img):
    b = io.BytesIO()
    img.save(b, "PNG", optimize=True)
    return b.getvalue()


def main():
    os.makedirs(OUT, exist_ok=True)
    intro, loop = intro_frames(), loop_frames()

    # Boot animation: part0 plays fully once, part1 loops until boot completes, then fades out.
    desc = "%d %d %d\nc 1 0 part0\nf 0 0 part1 10\n" % (CANVAS[0], CANVAS[1], FPS)
    zpath = os.path.join(OUT, "bootanimation.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.writestr("desc.txt", desc)
        for i, im in enumerate(intro):
            z.writestr("part0/%03d.png" % i, png_bytes(im))
        for i, im in enumerate(loop):
            z.writestr("part1/%03d.png" % i, png_bytes(im))

    # Power-on logo: same composition as the animation's last frame, full screen, 24-bit BMP.
    logo = Image.new("RGB", SCREEN, (0, 0, 0))
    final = compose(CANVAS)
    logo.paste(final, ((SCREEN[0] - CANVAS[0]) // 2, (SCREEN[1] - CANVAS[1]) // 2))
    logo.save(os.path.join(OUT, "bootup.bmp"), "BMP")
    logo.save(os.path.join(OUT, "bootup_preview.png"), "PNG")

    # Preview GIF (intro + two loops) at screen size, for review.
    seq = intro + loop + loop
    gif = []
    for im in seq:
        frame = Image.new("RGB", (960, 540), (0, 0, 0))
        small = im.resize((int(CANVAS[0] * 0.75), int(CANVAS[1] * 0.75)), Image.LANCZOS)
        frame.paste(small, ((960 - small.width) // 2, (540 - small.height) // 2))
        gif.append(frame.convert("P", palette=Image.ADAPTIVE, colors=64))
    gif[0].save(os.path.join(OUT, "preview.gif"), save_all=True, append_images=gif[1:],
                duration=int(1000 / FPS), loop=0, optimize=True)

    print("bootanimation.zip", os.path.getsize(zpath), "bytes,", len(intro), "+", len(loop), "frames")
    print("bootup.bmp", os.path.getsize(os.path.join(OUT, "bootup.bmp")), "bytes")


if __name__ == "__main__":
    main()
