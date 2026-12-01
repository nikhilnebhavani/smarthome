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

---

# Connectivity & video limits (read over ADB, 30 Nov 2026)

| Area | Finding |
|---|---|
| **Wi‑Fi chip** | AltoBeam **ATBM6032x**, a USB Wi‑Fi 4 (802.11n) 1×1 chip, driver `atbm6x3x_wifi_usb` |
| **Wi‑Fi bands** | **2.4 GHz only** (`wifi_native_supported_sta_bands=1`); no 5 GHz |
| **Current link** | Home Wi‑Fi, channel 11 (2462 MHz), **RSSI −27 dBm** (very strong), **65 Mbps** link (20 MHz, single stream). Real throughput roughly 20–35 Mbps |
| **Air quality** | 14 networks visible on 2.4 GHz; ch 11 is shared with neighbours |
| **Stability** | Ping from Mac: **3 % loss, spikes to 342 ms** (router: 0 % loss). Typical of chip power-saving (`ro.vendor.platform.wifi.suspend=true`) |
| **Wi‑Fi country code** | CN |
| **Ethernet** | `eth0` present (stmmac); no cable connected, so the speed is unconfirmed. TXHD2-class chips usually have **10/100 Mbps** |
| **Bluetooth** | **No Bluetooth hardware.** Android advertises the feature, but there is no adapter (`/sys/class/bluetooth` empty, state OFF, no address); the Wi‑Fi chip is Wi‑Fi-only |
| **Screen** | Panel **1920×1080 @ 60 Hz**; UI renders at 1280×720, video plays at full 1080p |
| **Video decoders** | H.264 (1080p), **H.265/HEVC up to 4K 10-bit**, **VP9 10-bit** (no 4K flag), MPEG-2/4, VC-1, AVS. **No AV1** |
| **CPU / GPU** | 4× Cortex-A53 @ **1.46 GHz**, Mali GPU |
| **DRM** | Widevine AIDL HAL running with TEE trusted apps, so L1-capable hardware; actual security level and keybox not yet confirmed. Device is **not Netflix/Google certified** |

**Max quality, by bottleneck:** YouTube is capped at **1080p** by the panel (and VP9 has no 4K anyway). Netflix/Prime are capped by **DRM/certification**, likely SD–720p. Network is not the cap when stable (1080p needs ~5–8 Mbps). **512 MB RAM** limits app smoothness and buffering, not resolution.
