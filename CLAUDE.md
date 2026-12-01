# CLAUDE.md — read this first in a new chat

Project: our smart home. One folder per system (see [README.md](README.md)):
- `tv/` — custom home screen, phone remote and boot sequence for a budget Audiooz Android TV
  (512 MB RAM, plain Android 14 userdebug, no Google services). Owner: the repo owner; the TV is theirs.
- `wifi/` — Wi-Fi QR cards (scan to join). Real networks/passwords live only in git-ignored
  `wifi/networks.json`; output in git-ignored `wifi/out/`. Run `.venv/bin/python wifi/make_wifi_qr.py`.
New systems get their own top-level folder with a README. Shared Python env: root `.venv/` (Pillow, segno).

## Start here (TV)
1. [tv/docs/SYSTEM.md](tv/docs/SYSTEM.md) — current state of the TV, every change made, how it boots and runs.
2. [tv/docs/SETUP_LOG.md](tv/docs/SETUP_LOG.md) — what was done, in order, and why.
3. [tv/docs/APPS.md](tv/docs/APPS.md) — app sources, install/update method, why Netflix is the phone version.
4. [tv/docs/SECURITY.md](tv/docs/SECURITY.md) — audit results and open items.
5. [tv/docs/TROUBLESHOOTING.md](tv/docs/TROUBLESHOOTING.md) — known problems and fixes.

## Rules (from the owner)
- **Ask before any install, uninstall or setting change on the real TV.** Building, emulator tests and
  downloads to the Mac are fine. Read-only checks over ADB are fine.
- The repo is **public**: never commit Wi-Fi names, public IP/IPv6 addresses, MAC addresses, keys,
  keystores, backups (`tv/tv_backup/`), captures, DNS logs, APKs,
  Wi-Fi passwords or generated QR cards (all in `.gitignore`).
- Never enter passwords. The owner signs in to apps themselves.
- Never tick "verify you are human" checks; ask the owner.
- Explain in plain, simple language; the owner follows along on the TV.

## Quick facts (TV; run TV commands from `tv/`)
- TV: `192.168.1.130:5555` (Ethernet), ADB without approval; `adb root` available (left non-root).
- `./adbr.sh '<cmd>'` = ADB shell with retries. Screenshot: `adb exec-out screencap -p > x.png`.
- Builds: `launcher/build.sh`, `tvbridge/build.sh` (JDK 11, no Gradle). Versions are set by env
  `VERSION_CODE` / `VERSION_NAME`. Current: launcher 4.1 (18), TV Bridge 3.6 (46).
- Open an app page in Aurora: `am start -a android.intent.action.VIEW -d "market://details?id=<pkg>" -p com.aurora.store`
  (the confirm dialog defaults to Cancel: send Right then OK).
- Mouse mode: firmware forces it on in Netflix (phone app needs a pointer). Keep `com.example.virtualkey` ENABLED.
  Blue key / `input keyevent 483` toggles it; use that (not setprop) when the home screen shows no highlight.
  TV Bridge 3.2+: pointer off everywhere, Netflix included, unless the user turns it on
  (blue key or phone "Pointer" button, `/api/pointer`). Firmware's forced mouse mode is reverted in ~0.5 s.
  TV Bridge 3.4: in Netflix (phone app) it takes over arrows/OK (accessibility key filter) and moves its own
  white frame between clickable items, scrolling rows/page; OK = accessibility click. Code: `SpatialNav.java`,
  `FocusFrame.java`. `adb shell input keyevent` skips the key filter: to test, send real keys with
  `sendevent /dev/input/event0 1 <linux code> 1/0` (103 up, 108 down, 105 left, 106 right, 28 OK, 158 back).
  TV Bridge 3.5: the blue key (raw 401 = PROG_BLUE, on event0/event1) is taken by TV Bridge, which toggles the
  pointer itself; pointer is kept only after blue / phone button.
- Firmware has **no SystemUI** (Toasts never show: use on-screen views) and **no touch feature** (accessibility
  gestures always fail). Vendor `DroidLogicPowerService` kills background apps on every app switch.
  Animation scales set to 0.5 (undo: 1).
- Emulator for trials: AVD `AudioozSim` (AOSP userdebug, low_ram), run `sim/limit_ram.sh` after boot.
- Full firmware backup is offline on the owner's external disk `TV_BACKUP`; partial originals in `tv/tv_backup/`.

## Open ideas / next steps
- Harden TV Bridge to accept only home-network clients (IPv6 exposure, see SECURITY.md); owner to confirm the
  router blocks inbound IPv6.
- Restrict install permission to Aurora only.
- Optional: try older Netflix TV builds for better quality (likely still crash).
