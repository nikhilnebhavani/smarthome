# System: how the TV is set up and how it runs today

Last updated: **1 December 2026**. This is the single place to read the TV's *current* state.
For the story of how we got here, see [SETUP_LOG.md](SETUP_LOG.md).

## 1. The hardware (what the TV really is)

| | Box says | Reality |
|---|---|---|
| Brand / model | Audiooz "Google TV" | Board `t950s_be30aj_512m`, model `JV547R43` |
| Chip | — | Amlogic T950S (`txhd2`), 4× Cortex-A53 @ 1.46 GHz, Mali GPU |
| RAM | 2 GB | **512 MB**, soldered to the board, not upgradeable (471 MB usable, `ro.config.low_ram=true`; zram swap 374 MB, lz4). Memory chip runs ~70 °C, where the firmware's DDR heat limit kicks in: keep the vents clear |
| Storage | 16 GB | **4 GB eMMC**, about 1.7 GB for apps (`/data`) |
| OS | Google TV | **Plain Android 14** (AOSP, `userdebug`, `test-keys`), security patch **2023-10-05** |
| Google services | Yes | **None.** No Play Store, no Play Services, not Google- or Netflix-certified |
| Screen | 1080p | Panel 1920×1080 @ 60 Hz; the UI renders at 1280×720 and video plays at 1080p |
| Network | — | Ethernet 10/100 (in use); Wi-Fi 2.4 GHz only (turned off); **no Bluetooth chip** |
| Video | — | H.264, H.265/HEVC (4K 10-bit), VP9 10-bit, no AV1. Widevine DRM present |
| Bootloader | — | **Unlocked** (verified boot `orange`) |

Full details: [../TV_TRAFFIC_REPORT.md](../TV_TRAFFIC_REPORT.md).

## 2. How to reach the TV from the Mac

- TV address: **192.168.1.130** on Ethernet (fixed by the router). ADB port **5555**, no approval prompt.
- `adb connect 192.168.1.130:5555` then `adb -s 192.168.1.130:5555 shell …`
- `./adbr.sh '<command>'` runs a command with automatic reconnect/retry.
- `adb root` works (full root); `adb unroot` goes back. ADB was left **non-root** after the Netflix test.
- If you get "No route to host": `adb kill-server && adb connect 192.168.1.130:5555`.

## 3. What happens when the TV turns on

1. **Power-on logo** (from the `logo` partition, item `bootup`): our "N" mark. Built by `bootscreen/amlres.py`.
2. **Second logo** (`/mnt/vendor/odm_ext/logo_files/bootup_stm.bmp`): the same mark.
3. **Boot animation** (`/mnt/vendor/odm_ext/etc/tvconfig/bootanimation.zip`): N traces → glides → "ebhavani's TV" rises in → light sweep until Android is ready. Made by `bootscreen/make_bootscreen.py`.
4. Android starts (about **39 s** total). Our **launcher** is the home app (it holds the HOME role).
5. **TV Bridge** starts (boot receiver re-enables its accessibility service) and serves the phone remote on port **8080**.

Originals of everything replaced in steps 1–3 are on the Mac in `tv_backup/` (not in git) and in the full
partition backup on the external hard disk (`TV_BACKUP`).

## 4. Our two apps

| App | Package | Version | What it does |
|---|---|---|---|
| Launcher | `com.smarthome.launcher` | 4.1 (code 18) | Home screen: brand, greeting, clock, Ethernet + free-RAM pills, **Most used** (5 apps by real usage + All apps tile), **Inputs** (HDMI 1/2, AV, Live TV), **Quick settings** (Free up RAM, Settings, Network, Picture & Sound, Manage apps, Files). Black/white silk theme; app logos stay in colour and glow in their colour when selected. Messages (e.g. Free up RAM result) are shown in its own bottom pill: this firmware has no SystemUI, so Android Toasts never appear. |
| TV Bridge | `com.smarthome.tvbridge` | 3.6 (code 46), installed 1 Dec | Phone remote. Accessibility service + web server on `:8080`. D-pad/touchpad, typing (phone keyboard + dictation), apps, inputs, Free up RAM. Every press is confirmed by the TV ("Sent ✓" / "Not delivered · Tap to retry"). PIN pairing. Signed with the AOSP test platform key so it may inject keys. Keeps the firmware's pointer (mouse mode) off unless the user turns it on. Makes Netflix's phone app usable with arrows + OK (white selection frame). |

Phone remote: on a phone on the home network open `http://192.168.1.130:8080`, enter the PIN shown on the TV,
then *Add to Home Screen*.

Build and install commands: see [../README.md](../README.md). Builds use **JDK 11** and no Gradle.

## 5. Apps installed (1 Dec 2026)

| App | Package | Version | Source |
|---|---|---|---|
| Aurora Store | `com.aurora.store` | 4.8.4 | F-Droid (verified: identical file, F-Droid signature) |
| YouTube (TV) | `com.google.android.youtube.tv` | 7.32.303 | Google Play via Aurora |
| Netflix (**phone** version) | `com.netflix.mediaclient` | 9.23.0 | Zeasn store (used once, then removed again). Verified Netflix signature |
| Prime Video (TV) | `com.amazon.amazonvideo.livingroom` | 6.24.13 | Google Play via Aurora |
| JioHotstar (TV) | `in.startv.hotstar` | 26.11.09.3 | Google Play via Aurora |
| Xstream Play (TV) | `tv.airtel.xstream.tvapp` | 1.42.4 | Google Play via Aurora |

Why Netflix is the phone version, and how to install/update apps: [APPS.md](APPS.md).

## 6. Every change made to the stock firmware

| Change | Where | Undo |
|---|---|---|
| 20 bloat/telemetry packages disabled | `debloat_list.txt` | `debloat_undo.sh` |
| Bluetooth stack disabled (`com.android.bluetooth`, no chip) | package | `debloat_undo.sh` |
| Zeasn launcher removed for user 0; our launcher is HOME | package + role | `debloat_undo.sh` |
| Zeasn app store removed for user 0 | package | `debloat_undo.sh` |
| Usage access for the launcher | `appops set com.smarthome.launcher GET_USAGE_STATS allow` | `appops … default` |
| TV Bridge accessibility service on | `settings secure enabled_accessibility_services` | Settings → Accessibility |
| Power-service whitelist includes both our apps (otherwise the vendor kills them on every app switch) | `/mnt/vendor/odm_ext/etc/tvconfig/whitelist_config.xml` | copy `whitelist_config.xml.orig` back (kept on TV) |
| Boot animation + second logo | `/mnt/vendor/odm_ext/…` | originals in `tv_backup/odm_ext_originals/` |
| Power-on logo (`logo` partition, `bootup` item only) | `/dev/block/by-name/logo` | `dd` `tv_backup/partitions/logo.img` back as root |
| Wi-Fi off for good, Ethernet only | `persist.stm.wifi.isenable=false` | `setprop persist.stm.wifi.isenable true` |
| Animations at half length (snappier menus) | `settings put global window_animation_scale / transition_animation_scale / animator_duration_scale 0.5` | same keys back to `1` |

Not changed: system partition, kernel, bootloader. The vendor OTA updater is disabled so an update cannot
overwrite these changes (the firmware is not getting updates anyway).

## 7. Vendor quirks you need to know

- **DroidLogicPowerService** force-stops any background app not in its whitelist every time the foreground app
  changes. That is why our apps are whitelisted. Normal apps (YouTube etc.) restart when opened, which is fine.
- **The vendor re-enables things at boot** if they are only *disabled*. Zeasn's launcher and store had to be
  *removed for user 0* (`pm uninstall -k --user 0`) instead.
- **Mouse mode (pointer).** The vendor pointer app `com.example.virtualkey` must stay **enabled**. The firmware
  (`Task.resumeTopActivityInnerLocked`) automatically switches to mouse mode when a `com.netflix…` or Chrome app
  opens, because Netflix's phone app can't be used with arrow keys. In mouse mode the arrows move a pointer and
  OK clicks. Showing/hiding the on-screen keyboard also flips the mode. The **blue** key (keycode 483,
  `KEYCODE_CTV_KEYMOUSE_SWITCH`) toggles it by hand. The firmware doesn't always switch back after Netflix, so **TV Bridge 3.1 does it**:
  when the home screen or a TV app (YouTube, Prime, JioHotstar, Xstream, Live TV, Settings) comes to the front
  in mouse mode, it sends key 483 once. If ever stuck anyway, press **blue** (or `adb shell input keyevent 483`).
- **TV Bridge 3.2 (installed 1 Dec, replaces the 3.1 behaviour above):** no automatic pointer anywhere, Netflix included. It watches
  the mode while Netflix/Chrome is in front (once a second) and after any app change; a switch to mouse right
  after a window change is the firmware → switched back; a switch with no window change is the user's **blue**
  key → kept. A new app always starts without the pointer. Phone remote gets a **Pointer: on/off** button
  (`POST /api/pointer`; `/api/status` reports `pointer`).
  Lesson learned: disabling the pointer app made Netflix unusable (mouse mode with no pointer).
- **Arrow keys in Netflix (TV Bridge 3.4):** the phone app draws no highlight and most of its buttons (Play,
  Search, tabs) can't take key focus. While Netflix is in front, the pointer is off and no on-screen keyboard is
  open, TV Bridge takes the arrow and OK keys (accessibility key filter; other keys pass through):
  arrows move a **white frame** to the nearest clickable item in that direction (`SpatialNav.java`), scrolling
  the row or the page when the next item is cut off or hidden under Netflix's top/bottom bars; the bottom tabs
  are reached at the end of the page. **OK** clicks the framed item (accessibility click). Phone remote arrows
  in Netflix go the same way. The service includes "not important" views
  (`flagIncludeNotImportantViews`): without it Netflix's page list is invisible to it and Down scrolls rows
  sideways.
- **Blue key (TV Bridge 3.5):** guessing "user vs firmware" from timing failed when Netflix restarted (it was kept
  in pointer mode). Now TV Bridge sees the real blue key (`KEYCODE_PROG_BLUE`, raw 401) through its key filter,
  takes it, and toggles the pointer itself (key 483). Pointer stays on only after blue or the phone's Pointer
  button; every other switch to pointer mode is undone within ~0.5 s. The firmware's own blue → 483 mapping in
  `key_map.xml` did not fire. On a new screen the frame starts on the biggest item (profile, poster, Play).
- **Low memory (512 MB):** heavy apps can push the launcher out of memory; it restarts by itself.
  The vendor power service (`DroidLogicPowerService`) already kills every non-whitelisted background app on
  each app switch, so *Free up RAM* usually finds nothing left and says "Already clean · N MB free". It also
  means apps you leave (e.g. Netflix) always start fresh.
- **No SystemUI, no touchscreen:** this firmware ships without `com.android.systemui` (so no Toasts, no
  notification shade) and declares neither `android.hardware.touchscreen` nor `faketouch`, so accessibility
  gestures (`dispatchGesture`) are always refused. TV Bridge 3.6 therefore scrolls Netflix with accessibility
  actions only: "show on screen" for the next row (Up accepts a row partly under the see-through top bar
  rather than jumping a page), whole posters on Continue Watching, the current poster's own (i)/⋮ buttons
  skipped, start item = biggest item in the page (Play), positions re-read with `clearCache()` after scrolls.

## 8. Security state

See [SECURITY.md](SECURITY.md) for the audit of 1 Dec 2026 and the open items (the important one: the TV
has a public IPv6 address, so the router's IPv6 firewall must block incoming connections).
