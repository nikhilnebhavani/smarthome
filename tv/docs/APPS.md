# Apps: where they come from, how to install and update

## Rules
1. Only install from **Aurora Store** (original Google Play files) or a file whose signature has been checked.
2. Prefer the **TV version** of an app (it works with the remote). Phone versions need a pointer/touch.
3. Never install random APK sites' files. The firmware has weak protection (see [SECURITY.md](SECURITY.md)).

## Current apps (1 Dec 2026)

| App | Package (TV version) | Source | Notes |
|---|---|---|---|
| YouTube | `com.google.android.youtube.tv` | Aurora | Max 1080p (panel). Ads unless Premium |
| Netflix | `com.netflix.mediaclient` (phone app) | Zeasn store, once | TV app crashes on this TV, see below |
| JioHotstar | `in.startv.hotstar` | Aurora | Same package name as the phone app; Aurora delivers the TV build |
| Prime Video | `com.amazon.amazonvideo.livingroom` | Aurora | |
| Xstream Play | `tv.airtel.xstream.tvapp` | Aurora | Not `tv.accedo.airtel.wynk` (that is the phone app). Login by QR/TV code |
| Aurora Store | `com.aurora.store` | F-Droid | 4.8.4; F-Droid signer SHA-256 `5c83c767…f532` |

## Installing or updating an app with Aurora (easy way)

Aurora's own search is a small floating button for touchscreens and Aurora 4.8.4 has crash bugs, so open the
app's page directly from the Mac:

```bash
adb -s 192.168.1.130:5555 shell am start -a android.intent.action.VIEW \
  -d "market://details?id=<package>" -p com.aurora.store
```

1. The TV shows "Continue to Aurora Store?" — the default selection is **Cancel**: press **Right**, then **OK**.
2. On the app's page press **Install** / **Update** (sometimes it starts downloading by itself).
3. Check: `adb shell dumpsys package <package> | grep versionName`.

Updates: open Aurora → *Updates* tab, or use the same link for each app.

## Why Netflix is the phone version

- Netflix only lets Google Play deliver its apps to **certified** devices. Aurora shows "version 0, 0 B" and
  "App not supported" for both Netflix apps.
- The Netflix **TV** app (`com.netflix.ninja`) from APKMirror was genuine (Netflix key + Google Play stamp) and
  installed, but crashes ~6 s after opening every time: its graphics engine closes a file handle it doesn't own
  (`fdsan` abort / SIGSEGV on the render thread). Certified TVs ship a Netflix partner config
  (`com.netflix.partner.provider.dynamicconfig`) which this TV lacks. Turning off ADB root did not help.
- The **phone** app works. Limits: about 480p–720p, phone-style screens. Netflix's "new version found" prompt
  needs the Play Store — press **Cancel**.
- The firmware turns on **mouse mode** inside Netflix: move the pointer with the arrow keys, OK clicks. After
  leaving Netflix, TV Bridge switches back to arrow keys automatically (press **blue** if ever stuck).
- From TV Bridge 3.2 the pointer stays **off** in Netflix too; turn it on only when needed with the **blue** key
  or the phone remote's **Pointer** button.
- From TV Bridge 3.4 Netflix works with the **arrows + OK**: a white frame shows what is selected (TV Bridge
  moves it and clicks for Netflix, because the phone app can't do this itself).
- To reinstall Netflix: temporarily restore the Zeasn store, open Netflix's page in it, press Get, then remove
  the store again:

```bash
adb shell cmd package install-existing --user 0 zeasn.open.technical.tv.store
adb shell am start -a android.intent.action.VIEW -d "market://details?id=com.netflix.mediaclient" \
  -n zeasn.open.technical.tv.store/.ui.AppDetailActivity
# … press Get, wait for install …
adb shell pm uninstall -k --user 0 zeasn.open.technical.tv.store
```

- Netflix signer check: the installed APK has the Netflix "PPD Builder" key SHA-256
  `363863596ea99241eb71b1a985553aa604de3ea3c5f0c546742390e682164e6b` (same key as the Google Play build).

## Checking that an APK is genuine

```bash
~/Library/Android/sdk/build-tools/34.0.0/apksigner verify --print-certs <file.apk>
```

- The signer must be the app's real company (e.g. `O=Netflix, Inc.`), and ideally a **Source Stamp** from
  `O=Google Inc.` is present (it proves the file came from Google Play).
- APKMirror bundles (`.apkm`) are zip files: unzip, check `base.apk` and each `split_*.apk`, then
  `adb install-multiple -r base.apk split_config.armeabi_v7a.apk`.
- The TV runs **32-bit ARM** apps only (`armeabi-v7a`).

## Other app sources tried

| Source | Result |
|---|---|
| Zeasn store | Works but phones home every minute and has few TV apps. Kept removed; restore only for a one-off install |
| APKMirror | Genuine files; blocks automated downloads with a human check (Cloudflare). Fine to use from a normal browser |
| Google Play / certification | Impossible on this TV (the maker must certify the model; Google TV needs ≥ 2 GB RAM) |
| Netflix in full HD | Only with a certified streaming stick on HDMI (Fire TV, Google TV Streamer, Mi Stick) |
