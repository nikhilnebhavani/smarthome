# CLAUDE.md — read this first in a new chat

Project: custom home screen, phone remote and boot sequence for a budget Audiooz Android TV
(512 MB RAM, plain Android 14 userdebug, no Google services). Owner: the repo owner; the TV is theirs.

## Start here
1. [docs/SYSTEM.md](docs/SYSTEM.md) — current state of the TV, every change made, how it boots and runs.
2. [docs/SETUP_LOG.md](docs/SETUP_LOG.md) — what was done, in order, and why.
3. [docs/APPS.md](docs/APPS.md) — app sources, install/update method, why Netflix is the phone version.
4. [docs/SECURITY.md](docs/SECURITY.md) — audit results and open items.
5. [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) — known problems and fixes.

## Rules (from the owner)
- **Ask before any install, uninstall or setting change on the real TV.** Building, emulator tests and
  downloads to the Mac are fine. Read-only checks over ADB are fine.
- The repo is **public**: never commit Wi-Fi names, public IP/IPv6 addresses, MAC addresses, keys,
  keystores, backups (`tv_backup/`), captures, DNS logs or APKs (all in `.gitignore`).
- Never enter passwords. The owner signs in to apps themselves.
- Never tick "verify you are human" checks; ask the owner.
- Explain in plain, simple language; the owner follows along on the TV.

## Quick facts
- TV: `192.168.1.130:5555` (Ethernet), ADB without approval; `adb root` available (left non-root).
- `./adbr.sh '<cmd>'` = ADB shell with retries. Screenshot: `adb exec-out screencap -p > x.png`.
- Builds: `launcher/build.sh`, `tvbridge/build.sh` (JDK 11, no Gradle). Versions are set by env
  `VERSION_CODE` / `VERSION_NAME`. Current: launcher 4.0 (16), TV Bridge 3.1 (12).
- Open an app page in Aurora: `am start -a android.intent.action.VIEW -d "market://details?id=<pkg>" -p com.aurora.store`
  (the confirm dialog defaults to Cancel: send Right then OK).
- Mouse mode: firmware forces it on in Netflix (phone app needs a pointer). Keep `com.example.virtualkey` ENABLED.
  Blue key / `input keyevent 483` toggles it; use that (not setprop) when the home screen shows no highlight.
  TV Bridge 3.1 sends 483 automatically when the launcher/a TV app opens in mouse mode.
  TV Bridge 3.2 (built 1 Dec, NOT installed yet — owner will say when home): pointer off everywhere unless the
  user turns it on (blue key or phone "Pointer" button, `/api/pointer`). Install: `adb install -r tvbridge/build/TVBridge.apk`, then test Netflix.
- Emulator for trials: AVD `AudioozSim` (AOSP userdebug, low_ram), run `sim/limit_ram.sh` after boot.
- Full firmware backup is offline on the owner's external disk `TV_BACKUP`; partial originals in `tv_backup/`.

## Open ideas / next steps
- Harden TV Bridge to accept only home-network clients (IPv6 exposure, see SECURITY.md); owner to confirm the
  router blocks inbound IPv6.
- Restrict install permission to Aurora only.
- Optional: try older Netflix TV builds for better quality (likely still crash).
