#!/usr/bin/env python3
"""Make Wi-Fi QR codes: scan with a phone camera to join, no typing, no sharing the password.

Reads wifi/networks.json (private, git-ignored; copy networks.example.json to start).
Writes to wifi/out/ (git-ignored):
  <name>.png        the QR code alone (large, for any use)
  <name>_card.png   a card: title, QR, network name and password (show on a phone/TV or send)
  cards.html        all cards: tap one to show it full screen, or Print (one card per page)

Usage (from the repo root):
  .venv/bin/python wifi/make_wifi_qr.py              # all networks in networks.json
  .venv/bin/python wifi/make_wifi_qr.py --only guest # just networks whose label contains "guest"

If a network has no "password" in the file, the script asks for it (typing is hidden),
so the password never has to be saved anywhere.
"""
import argparse
import getpass
import html
import json
import os
import re
import sys

import segno
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = os.path.join(HERE, "networks.json")
OUT = os.path.join(HERE, "out")

# security value in networks.json -> code used inside the QR
SECURITY = {
    "WPA": "WPA",    # WPA, WPA2 and WPA3 (phones pick the right one)
    "WPA2": "WPA",
    "WPA3": "WPA",
    "SAE": "WPA",
    "WEP": "WEP",    # very old, insecure
    "OPEN": "nopass",
    "NONE": "nopass",
    "NOPASS": "nopass",
}

FONT_BOLD = ["/System/Library/Fonts/SFNSRounded.ttf", "/System/Library/Fonts/Helvetica.ttc",
             "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"]
FONT_MONO = ["/System/Library/Fonts/SFNSMono.ttf", "/System/Library/Fonts/Menlo.ttc",
             "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"]


def escape(value):
    """Escape the characters the Wi-Fi QR format treats as special."""
    return re.sub(r'([\\;,:"])', r"\\\1", value)


def wifi_payload(net):
    sec = SECURITY.get(str(net.get("security", "WPA")).upper())
    if sec is None:
        sys.exit(f'{net["label"]}: unknown security "{net["security"]}". Use WPA, WEP or OPEN.')
    parts = [f"WIFI:T:{sec}", f"S:{escape(net['ssid'])}"]
    if sec != "nopass":
        parts.append(f"P:{escape(net['password'])}")
    if net.get("hidden"):
        parts.append("H:true")
    return ";".join(parts) + ";;"


def slug(text):
    return re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_") or "wifi"


def load_font(paths, size):
    for p in paths:
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default(size)


def fit_text(draw, text, paths, size, max_width):
    """Largest font (up to `size`) that fits `text` in `max_width`."""
    while size > 14:
        f = load_font(paths, size)
        if draw.textlength(text, font=f) <= max_width:
            return f
        size -= 2
    return load_font(paths, size)


def make_card(net, qr_png_path, card_path):
    W, H = 1000, 1460
    card = Image.new("RGB", (W, H), "white")
    d = ImageDraw.Draw(card)
    pad = 70

    title = net["label"]
    f_title = fit_text(d, title, FONT_BOLD, 76, W - 2 * pad)
    d.text((W / 2, 110), title, font=f_title, fill="#111", anchor="mm")
    f_sub = load_font(FONT_BOLD, 36)
    d.text((W / 2, 185), "Scan with your phone camera to join", font=f_sub, fill="#666", anchor="mm")

    qr = Image.open(qr_png_path).convert("RGB")
    size = W - 2 * pad - 60
    qr = qr.resize((size, size), Image.NEAREST)
    card.paste(qr, ((W - size) // 2, 240))

    y = 240 + size + 50
    f_label = load_font(FONT_BOLD, 32)
    rows = [("Network", net["ssid"])]
    if SECURITY[str(net.get("security", "WPA")).upper()] != "nopass" and net.get("show_password", True):
        rows.append(("Password", net["password"]))
    for label, value in rows:
        d.text((pad, y), label, font=f_label, fill="#888")
        f_val = fit_text(d, value, FONT_MONO, 48, W - 2 * pad)
        d.text((pad, y + 42), value, font=f_val, fill="#111")
        y += 130
    if net.get("note"):
        d.text((W / 2, H - 50), net["note"], font=load_font(FONT_BOLD, 30), fill="#888", anchor="mm")
    card.save(card_path, optimize=True)


def make_html(nets, out_path):
    cards = "\n".join(
        f'<figure class="card" tabindex="0"><img src="{html.escape(n["_card"])}" '
        f'alt="Wi-Fi QR for {html.escape(n["label"])}"><figcaption>{html.escape(n["label"])}</figcaption></figure>'
        for n in nets
    )
    page = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Wi-Fi QR cards</title>
<style>
  body {{ margin: 0; font: 16px system-ui, sans-serif; background: #f2f2f2; color: #111; }}
  header {{ display: flex; gap: 12px; align-items: center; justify-content: space-between; padding: 16px; }}
  h1 {{ font-size: 20px; margin: 0; }}
  button {{ font: inherit; padding: 8px 16px; border-radius: 8px; border: 1px solid #bbb; background: #fff; }}
  main {{ display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 16px; padding: 0 16px 24px; }}
  .card {{ margin: 0; background: #fff; border-radius: 12px; padding: 8px; cursor: zoom-in;
           box-shadow: 0 1px 4px rgba(0,0,0,.12); text-align: center; }}
  .card img {{ width: 100%; display: block; }}
  .card figcaption {{ padding: 6px 0 2px; font-weight: 600; }}
  .card.full {{ position: fixed; inset: 0; z-index: 9; border-radius: 0; padding: 2vh; cursor: zoom-out;
                display: flex; flex-direction: column; justify-content: center; align-items: center; }}
  .card.full img {{ width: auto; height: 92vh; max-width: 100%; object-fit: contain; }}
  @media print {{
    @page {{ size: A5 portrait; margin: 10mm; }}
    header {{ display: none; }}
    body {{ background: #fff; }}
    main {{ display: block; padding: 0; }}
    .card {{ box-shadow: none; page-break-after: always; break-after: page; padding: 0; }}
    .card img {{ width: auto; height: 185mm; margin: 0 auto; }}
    .card figcaption {{ display: none; }}
  }}
</style></head><body>
<header><h1>Wi-Fi QR cards</h1><button onclick="window.print()">Print</button></header>
<main>
{cards}
</main>
<script>
  document.querySelectorAll('.card').forEach(c => {{
    const toggle = () => c.classList.toggle('full');
    c.addEventListener('click', toggle);
    c.addEventListener('keydown', e => {{ if (e.key === 'Enter' || e.key === 'Escape') toggle(); }});
  }});
</script>
</body></html>
"""
    with open(out_path, "w") as f:
        f.write(page)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--config", default=CONFIG, help="networks file (default: wifi/networks.json)")
    ap.add_argument("--only", help="only networks whose label contains this text")
    args = ap.parse_args()

    if not os.path.exists(args.config):
        sys.exit(f"No {os.path.relpath(args.config)} yet. Copy wifi/networks.example.json to "
                 "wifi/networks.json and fill in your networks.")
    with open(args.config) as f:
        nets = json.load(f)["networks"]
    if args.only:
        nets = [n for n in nets if args.only.lower() in n["label"].lower()]
        if not nets:
            sys.exit(f'No network label contains "{args.only}".')

    os.makedirs(OUT, exist_ok=True)
    for net in nets:
        net.setdefault("label", net["ssid"])
        sec = SECURITY.get(str(net.get("security", "WPA")).upper())
        if sec != "nopass" and not net.get("password"):
            net["password"] = getpass.getpass(f'Password for "{net["ssid"]}" (hidden): ')
        name = slug(net["label"])
        qr_path = os.path.join(OUT, f"{name}.png")
        card_path = os.path.join(OUT, f"{name}_card.png")
        segno.make(wifi_payload(net), error="m").save(qr_path, scale=20, border=2)
        make_card(net, qr_path, card_path)
        net["_card"] = os.path.basename(card_path)
        print(f"  {net['label']}: {os.path.relpath(card_path)}")

    page = os.path.join(OUT, "cards.html")
    make_html(nets, page)
    print(f"Open {os.path.relpath(page)} to show full screen or print.")


if __name__ == "__main__":
    main()
