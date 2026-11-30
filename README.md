# Smart Home TV

Tools and apps for taking control of a budget Android TV (Amlogic T950S, 512 MB RAM, Android 14 userdebug)
that ships with a vendor launcher, telemetry and no Google services.

## What's here

| Path | What it is |
|---|---|
| `launcher/` | **Smart Home launcher**: a 25 KB home screen (inputs, apps, system shortcuts, Free up RAM). No internet permission. Build: `launcher/build.sh` |
| `tvbridge/` | **TV Bridge**: phone remote. A tiny accessibility service on the TV serves a web remote at `http://<tv-ip>:8080` (D-pad, typing, apps, inputs). Build: `tvbridge/build.sh` |
| `tv_check.sh` | Reads real hardware/software facts over ADB (RAM, storage, chip, Google TV status) |
| `tv_capture*.sh`, `tv_analyse.sh`, `dnsmasq-tv.conf` | Capture and summarise what the TV sends over the network |
| `tv_backup_ondevice.sh` | Full verified partition backup, run on the TV as root, written to a USB disk |
| `debloat_list.txt`, `debloat_undo.sh` | Packages disabled to free RAM and stop tracking, and how to undo it |
| `adbr.sh` | `adb shell` wrapper that retries through Wi‑Fi drops |
| `TV_TRAFFIC_REPORT.md` | Findings: real specs and network behaviour |

## Requirements
- macOS with Homebrew: `android-platform-tools`, `android-commandlinetools`, `openjdk@11`
- Android SDK: `platforms;android-34`, `build-tools;34.0.0`
- Builds use JDK 11: javac 21+ emits `MethodParameters` entries that crash d8 8.2.

## Not in git
Firmware backup info, packet captures, DNS logs, third-party APKs and signing keys stay local (see `.gitignore`).

## Installed on the TV (30 Nov 2026)
- Smart Home launcher is the home app (HOME role); Zeasn launcher removed for user 0 (restore: see `debloat_undo.sh`)
- TV Bridge enabled; it re-enables itself at boot
- Vendor power service whitelist (`/mnt/vendor/odm_ext/etc/tvconfig/whitelist_config.xml`) includes both apps, so they are not force-stopped on app switches. Original kept as `whitelist_config.xml.orig`
- Boot screen: `bootscreen/build/bootup_stm.bmp` → `/mnt/vendor/odm_ext/logo_files/bootup_stm.bmp` (made with `match_logo_header.py`), `bootscreen/build/bootanimation.zip` → `/mnt/vendor/odm_ext/etc/tvconfig/bootanimation.zip`. Originals are in `tv_backup/odm_ext_originals/` on the Mac (not in git)
- Wi‑Fi off permanently (`persist.stm.wifi.isenable=false`); TV on Ethernet at 192.168.1.130
- First power-on logo: `logo` partition (Amlogic AML_RES! package) rebuilt with `bootscreen/amlres.py`, only the `bootup` item replaced. Original partition dump: `tv_backup/partitions/logo.img` on the Mac (md5 fd98a14c728339a436e43f28c727da4c). Restore: `dd` it back to `/dev/block/by-name/logo` as root
