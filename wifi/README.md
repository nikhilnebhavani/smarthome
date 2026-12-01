# Wi-Fi QR cards

Make a QR code for each Wi-Fi network. Guests point their phone camera at it and join, with no typing
and no reading the password out loud. Show it on a phone, tablet or TV, or print it.

Works with iPhone (iOS 11+) and Android (10+) cameras. Nothing is sent online: everything is made on the Mac.

## Use it

```bash
cp wifi/networks.example.json wifi/networks.json   # once; then edit it with your real networks
.venv/bin/python wifi/make_wifi_qr.py              # all networks
.venv/bin/python wifi/make_wifi_qr.py --only guest # just one
open wifi/out/cards.html                           # tap a card to show it full screen, or Print
```

`networks.json` and `out/` are **git-ignored**: real network names and passwords never go to GitHub.
Leave `"password"` out of a network and the script asks for it each time (hidden typing), so it is
never saved in a file at all.

## networks.json fields

| Field | Meaning |
|---|---|
| `label` | Title on the card, e.g. "Guest Wi-Fi" |
| `ssid` | Exact network name (capitals and spaces matter) |
| `password` | Optional; asked for if missing |
| `security` | `WPA` (also right for WPA2/WPA3), `WEP` (old) or `OPEN` (no password) |
| `hidden` | `true` if the network doesn't show in the Wi-Fi list |
| `show_password` | `false` = QR only, password not printed as text on the card |
| `note` | Small line at the bottom of the card |

Not supported: work/school "enterprise" Wi-Fi (username + password), because most phones can't join it from a QR.

## What you get (in `wifi/out/`)

- `<name>_card.png`: the card (title, QR, network name, password). Show it on a phone or the TV, or send it.
- `<name>.png`: just the QR code.
- `cards.html`: every card on one page. Tap one for full screen; Print gives one card per A5 page.

## Keep it safe

- A QR card **is** the password: anyone who photographs it can join.
- Print and stick up only the **guest** network. Keep the main home network card private (or use
  `"show_password": false` and show it only on your phone when needed).
- Turn on "client isolation" / "guest isolation" for the guest network in the router, so visitors can't
  reach the TV, Mac or other home devices. (This also means guests can't use the TV phone remote.)
- When you change a Wi-Fi password, run the script again and replace the printed card.
