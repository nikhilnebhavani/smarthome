# Nebhavani's TV

Part of the [Smart Home](../README.md) repo.

A custom home screen, phone remote and boot sequence for a budget Android TV. The TV is
sold as "Google TV, 2 GB RAM" but is really an Amlogic T950S with 512 MB RAM, Android 14
`userdebug`, a Zeasn launcher with telemetry, and no Google services.

Everything here runs on the TV's own hardware. No cloud and no accounts.

<p align="center">
  <img src="launcher/screenshots/home.png" width="640" alt="Home screen">
</p>
<p align="center">
  <img src="tvbridge/screenshots/remote_sent.jpg" width="200" alt="Phone remote, key confirmed">
  <img src="tvbridge/screenshots/remote_not_delivered.jpg" width="200" alt="Phone remote, not delivered">
  <img src="bootscreen/preview.gif" width="360" alt="Boot animation">
</p>

## Documentation

| Doc | Read it for |
|---|---|
| [docs/SYSTEM.md](docs/SYSTEM.md) | How the TV is set up and runs **right now**, every change made |
| [docs/SETUP_LOG.md](docs/SETUP_LOG.md) | The full story, step by step |
| [docs/APPS.md](docs/APPS.md) | Installing/updating apps, why Netflix is the phone version |
| [docs/SECURITY.md](docs/SECURITY.md) | Security audit and open items |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Known problems and fixes |

## What's here

| Folder | What it is |
|---|---|
| [`launcher/`](launcher) | **Home screen.** Brand, clock, *Most used* (sorted by real usage via `UsageStatsManager`), Inputs (HDMI/AV/Live TV), an *All apps* page (move/hide/uninstall), and a Quick settings panel. Monochrome on a silk background; the focused app glows in its own logo colour. Plain framework views, no AndroidX, no internet permission. |
| [`tvbridge/`](tvbridge) | **Phone remote.** An accessibility service that serves a web remote on `:8080` (D-pad/touchpad, typing incl. phone dictation, apps, inputs, Free up RAM). Every press is **confirmed by the TV** before the phone shows "Sent ✓"; failures show "Not delivered · Tap to retry". PIN pairing, home network only. Signed with the AOSP test platform key (the TV's firmware uses `test-keys`), which grants `INJECT_EVENTS`. It re-enables itself at boot. |
| [`bootscreen/`](bootscreen) | **Boot sequence.** `make_bootscreen.py` draws the rounded "N" logo and the animation (N traces → glides → "ebhavani's TV" rises in → light sweeps until ready). `amlres.py` reads/rebuilds the Amlogic `AML_RES!` logo partition (verified byte-for-byte round-trip); `match_logo_header.py` keeps the bootloader's BMP layout. |
| [`design/`](design) | Shared artwork (`make_assets.py`: silk background + brand mark), screenshots of earlier designs, and the ChatGPT prompts used to explore designs. |
| [`sim/`](sim) | `limit_ram.sh`: makes an AOSP emulator behave like the 512 MB TV (low-RAM mode + locked memory) for testing. |
| Root scripts | `tv_check.sh` (real specs), `tv_capture*.sh`/`tv_analyse.sh` (network traffic), `tv_backup_ondevice.sh` (verified full partition backup to USB), `debloat_list.txt` / `debloat_undo.sh`, `adbr.sh` (ADB with retries). |
| [`TV_TRAFFIC_REPORT.md`](TV_TRAFFIC_REPORT.md) | Findings: real hardware, network behaviour, Wi‑Fi/Bluetooth/decoder/DRM limits. |

## Build

Requirements (macOS): Homebrew `android-platform-tools`, `android-commandlinetools`, `openjdk@11`;
Android SDK `platforms;android-34` and `build-tools;34.0.0`; Python with Pillow for the artwork.
Run these from the `tv/` folder (`cd tv`); the Python environment is shared at the repo root.

```bash
launcher/build.sh                         # -> launcher/build/SmartHome.apk
tvbridge/build.sh                         # -> tvbridge/build/TVBridge.apk (fetches the AOSP test key on first run)
../.venv/bin/python design/make_assets.py # silk background + brand mark
../.venv/bin/python bootscreen/make_bootscreen.py
```

No Gradle: each `build.sh` runs aapt2 → javac → d8 → zipalign → apksigner directly.
Builds use **JDK 11**, because javac 21+ writes `MethodParameters` entries that crash d8 8.2.

## Install on the TV

```bash
adb connect <tv-ip>:5555
adb install -r launcher/build/SmartHome.apk
adb install -r tvbridge/build/TVBridge.apk
adb shell cmd role add-role-holder --user 0 android.app.role.HOME com.smarthome.launcher
adb shell appops set com.smarthome.launcher GET_USAGE_STATS allow
adb shell settings put secure enabled_accessibility_services com.smarthome.tvbridge/com.smarthome.tvbridge.BridgeService
```

Then on a phone on the same network, open `http://<tv-ip>:8080`, pair with the code shown on the TV, and *Add to Home Screen*.

## This TV's setup (and how to undo it)

| Change | Undo |
|---|---|
| Home app is this launcher; Zeasn launcher and Zeasn store removed for user 0 | `debloat_undo.sh` (`cmd package install-existing …`) |
| 20 bloat/tracking packages and the Bluetooth stack (no Bluetooth chip) disabled | `debloat_undo.sh` |
| Vendor power service whitelist (`/mnt/vendor/odm_ext/etc/tvconfig/whitelist_config.xml`) lists both apps so they aren't force-stopped on app switches | Original kept on the TV as `whitelist_config.xml.orig` |
| Boot animation and second logo in `/mnt/vendor/odm_ext/…` | Originals in `tv_backup/odm_ext_originals/` (local, not in git) |
| First power-on logo: `logo` partition rebuilt with `amlres.py`, only the `bootup` item replaced | `dd` the original `tv_backup/partitions/logo.img` back to `/dev/block/by-name/logo` as root |
| Wi‑Fi off for good (`persist.stm.wifi.isenable=false`); TV on Ethernet | `setprop persist.stm.wifi.isenable true` and turn Wi‑Fi on |

A full, checksum-verified partition backup of the original firmware is kept offline.

## Not in git
Firmware backups, partition dumps, packet captures, DNS logs, third-party APKs and signing keys stay local (see [`.gitignore`](.gitignore)).
The launcher's keystore password in `launcher/build.sh` is for a throwaway local development key, which is not committed.
