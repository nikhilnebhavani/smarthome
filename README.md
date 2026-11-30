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
