# Audiooz Smart TV — Network Traffic Report

Capture: `captures/tvshare_20261130_154949.pcap` · 30 Nov 2026, 15:49–16:01 IST (about 11 min) · TV on Mac's Internet Sharing hotspot (192.168.2.2), full capture with nothing bypassing it.

## Device identity (from the TV's own HTTP User-Agent)
- Model/board: **JV547R43**
- Build: **UP1A.231005.007.A1**, an AOSP Android 14 base (Oct 2023)
- Smart TV platform: **Zeasn** (`*.zeasn.tv`, `nettvservices.com`), not Google TV

## Servers contacted
| Server | What it is | Sent by TV | Received |
|---|---|---|---|
| 116.119.237.209 (Airtel cache) | YouTube video | 236 KB | 29 MB |
| 142.251.152.4 (Google) | YouTube/Google API | 246 KB | 104 KB |
| **cacheclient.zeasn.tv** (CloudFront) | **Large download, 15:56:55–15:58:41** | 1.6 MB | **162 MB** |
| **log.saas.zeasn.tv** (AWS Ireland) | **Telemetry/logging, continuous** | **109 KB** | 135 KB |
| saas.zeasn.tv | Platform API | 70 KB | 188 KB |
| deviceportal.zeasn.tv | Device registration | 9 KB | 34 KB |
| recommend.zeasn.tv | Content recommendations | 6 KB | 18 KB |
| accuweather / smarttv / tou .zeasn.tv | Weather, launcher, terms | ~10 KB | ~25 KB |
| cache.zeasn.tv | Launcher images over **plain HTTP** | 57 KB | 1.4 MB |
| authorize.nettvservices.com | Zeasn/NetTV authorisation | 4 KB | 7 KB |
| d28p74hx180360.cloudfront.net | Unknown CDN content | 27 KB | 644 KB |

## Findings
1. **Not Google TV.** The home screen and services run on Zeasn's platform on top of plain Android 14.
2. **Constant telemetry.** The TV uploaded to `log.saas.zeasn.tv` every minute (4–33 KB/min), including while idle.
3. **162 MB download from Zeasn** = the **Netflix app** the user installed during the test. Apps come from **Zeasn's app store**, not Google Play.
4. **Plain HTTP** to `cache.zeasn.tv` exposes the model and Android build to anyone on the network. Only images were fetched, and no personal data was seen in it.
5. **No traffic to Chinese-hosted IPs.** Zeasn servers sit on AWS Ireland and CloudFront.
6. Earlier capture on home Wi‑Fi (IPv4 only): connections to **Google ad servers** (`ade.googlesyndication.com`, `ad.doubleclick.net`, `googleads.g.doubleclick.net`). These match **YouTube's own ads**: YouTube was used as a guest (no Premium) and ads were showing. Most likely normal YouTube ad behaviour, **not** malware or Pikashow.
**Overall:** the only ongoing concern is Zeasn's per-minute telemetry. Everything else matches the user's own activity (YouTube with ads, Netflix install).

7. All traffic except the cache images was **encrypted (HTTPS)**, so the contents of the telemetry can't be read.

---

# Real hardware (read over ADB as root, 30 Nov 2026)
| | Advertised | **Actual** |
|---|---|---|
| RAM | 2 GB | **512 MB** (MemTotal 471 MB, `ro.config.low_ram=true`) |
| Storage | 16 GB | **4 GB eMMC** (1.7 GB user /data) |
| Chip | — | **Amlogic T950S** (platform `txhd2`), 4× Cortex‑A53 |
| Board | — | `t950s_be30aj_512m`, model JV547R43 |
| Android | 14 | Android 14 (SDK 34), security patch 2023‑10‑05 |
| UI resolution | — | Renders at **1280×720**, scaled to the 1080p panel |
| Google TV | Yes (sticker) | **No.** No Google Play services, no Play Store; Zeasn launcher (`com.zeasn.launcher`) |
| Build | — | `userdebug`, `test-keys`, fake fingerprint (`LMY47V` / 5.1.1 string) |
| Bootloader | — | **Unlocked** (`flash.locked=0`, verified boot `orange`) |
| Root | — | **`adb root` works** (full root over the network) |

Vendor apps: Zeasn (launcher, store, deviceportal), Stellamore (guide, factory, hotel, file manager), Droidlogic/Amlogic TV stack.
Installed by the user: YouTube (TV version), Netflix (**phone** version `com.netflix.mediaclient`), Activity Launcher.
