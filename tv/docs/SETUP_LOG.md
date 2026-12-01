# Setup log: what we did, in order, and why

A plain-language history of the project (30 Nov – 1 Dec 2026). For the current state only, read
[SYSTEM.md](SYSTEM.md).

## Day 1 — 30 November 2026

### 1. Is it really a 2 GB Google TV?
- Connected over the network with ADB (the TV had network debugging available and no approval prompt).
- `tv_check.sh` read the real specs: **512 MB RAM, 4 GB storage, plain Android 14 with a Zeasn launcher,
  no Google services.** The "Google TV" and "2 GB" claims are false. The Pikashow app seen on the TV came
  from the Zeasn store, not Google.

### 2. Is it sending our data somewhere?
- Captured all TV traffic through the Mac (Internet Sharing over USB-C Ethernet + `tv_capture*.sh`,
  analysed with `tv_analyse.sh`).
- Result ([TV_TRAFFIC_REPORT.md](../TV_TRAFFIC_REPORT.md)): Zeasn uploads telemetry **every minute** to
  `log.saas.zeasn.tv`, even when idle. Google ad traffic matched YouTube's own ads (guest mode).
  No sign of malware.

### 3. Full backup first
- `tv_backup_ondevice.sh` copied **all 25 partitions** to the external hard disk with checksums, verified OK.
  (A first attempt was corrupted by running twice and unplugging the disk; a lock file now prevents that.)
- The disk is kept offline as `TV_BACKUP`. Nothing about the firmware can be lost.

### 4. Debloat
- Disabled 20 bloat/telemetry packages (`debloat_list.txt`); undo with `debloat_undo.sh`.
- Disabled the vendor OTA updater so an update can't undo our work.

### 5. Our own launcher
- Built `launcher/` without Gradle (aapt2 → javac (JDK 11) → d8 → zipalign → apksigner).
- Tested first in an emulator made to behave like the TV: AVD `AudioozSim`, AOSP userdebug, low-RAM mode,
  memory locked down to ~512 MB with `sim/limit_ram.sh`.
- Problem: the vendor kept resetting the home app to Zeasn and killing our apps.
  Fix: removed the Zeasn launcher for user 0, gave our launcher the HOME role, and added our apps to the
  vendor power-service whitelist (original kept as `.orig`).

### 6. Phone remote (TV Bridge)
- The TV remote has no voice/typing, so we built `tvbridge/`: an accessibility service with a small web
  server. The phone opens a web page; it can press keys, type (phone keyboard and dictation), launch apps,
  switch inputs and free RAM. Uses almost no TV memory.
- It is signed with the **public AOSP test platform key**, because this firmware is signed with the same key;
  that grants permission to inject key presses.
- Pairing uses a PIN shown on the TV; the phone keeps a token.

### 7. App store choice
- No Play Store and the TV can't be Google-certified. Chose **Aurora Store** (open source, from F-Droid):
  it downloads the original files from Google Play anonymously. Installed only after the Zeasn store was no
  longer needed. Activity Launcher (a temporary tool) was uninstalled.

### 8. Design and boot sequence
- Black-and-white theme; app logos keep their colours and glow in their own colour when selected.
- Boot: rounded "N" logo, then the animation "N → Nebhavani's TV". Three places were replaced:
  the `logo` partition (only the `bootup` image, CRC checked, round-trip verified), the second logo
  and the boot animation in `odm_ext`. Originals kept.
- Several redesigns; final home design = silk background, brand, greeting, clock, Most used (5 + All apps),
  Inputs, Quick settings as one panel.

### 9. Network
- Wi-Fi is 2.4 GHz only, flaky (packet loss, spikes). Moved the TV to **Ethernet** and turned Wi-Fi off for
  good. Disabled the Bluetooth software too (the TV has no Bluetooth chip; it only slowed boot). Boot ≈ 39 s.

### 10. Published
- Code pushed to GitHub `nikhilnebhavani/smarthome` (public). The home Wi-Fi name was scrubbed from history
  first. Backups, captures, APKs and keys are never committed.

## Day 2 — 1 December 2026

### 11. Phone remote feedback
- Every button now shows Sending… / ✓ Sent / ⚠ Not delivered · Tap to retry, and the TV only answers after
  the key was actually injected.

### 12. Aurora checked
- Aurora on the TV is byte-for-byte the F-Droid file with F-Droid's signature: **genuine**.
- Its crashes ("Key … was already used", "backstack cannot be empty") are bugs inside Aurora 4.8.4 itself
  (e.g. Prime Video listed twice). Its search button is a small floating 🔍 made for touchscreens.
- Workaround we now use: open an app's page directly with a link (see [APPS.md](APPS.md)).

### 13. Streaming apps
- **YouTube TV** updated to 7.32 via Aurora.
- **Netflix** was the hard one:
  - Google Play refuses to deliver Netflix to uncertified devices (Aurora gets "version 0, 0 B").
  - The Netflix **TV** app (`com.netflix.ninja` 13.2.4) from APKMirror — verified Netflix + Google Play
    signatures — installed but **crashes ~6 s after opening every time** (Netflix's graphics engine trips
    Android's file-descriptor checker; the TV lacks the Netflix partner config that certified TVs have).
    Not fixable from our side. Uninstalled.
  - Final: the Netflix **phone** app 9.23 from the Zeasn store (store turned on for a few minutes, then
    removed again). Signature verified as Netflix's. It works; quality is limited (≈480p–720p) because
    the TV is not certified.
- **Prime Video TV**, **JioHotstar TV** and **Xstream Play – Android TV** installed via Aurora. All open.
- APKMirror's "verify you are human" check blocks automated downloads; it needs a human click.

### 14. The pointer problem
- A pointer appeared in some apps: the vendor's "mouse mode" (`com.example.virtualkey`), toggled by the
  **blue** key. Disabled it, but the system was still in mouse state, so arrows did nothing and no highlight
  showed. Found the switch in the TV's code (`sys.keymouse.state` = `key`/`mouse`) and set it back to `key`.
  See [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

### 15. Security audit
- Full check of ports, connections, permissions, certificates, proxy/VPN and system settings.
  Results and open items in [SECURITY.md](SECURITY.md).

### 16. The pointer, part 2 (lesson learned)
- After disabling the pointer app, Netflix showed its screen but no button worked, and the highlight vanished
  again after leaving it. The TV's code showed why: the firmware **forces mouse mode whenever Netflix opens**
  (its phone app needs a pointer). Re-enabled `com.example.virtualkey`. Now Netflix has a pointer; on leaving,
  press **blue** (keycode 483) if there is no highlight. Then built **TV Bridge 3.1**: when the home screen or a TV
  app comes to the front while mouse mode is on, it presses the toggle key (483) once. Tested: Netflix → mouse
  mode with pointer → Home → arrow keys and highlight back automatically.

### 17. Pointer only when you want it (TV Bridge 3.2)
- The owner doesn't want the pointer in Netflix and wants a shortcut to switch it, like on a phone.
- TV Bridge 3.2 switches the firmware's automatic pointer off everywhere and keeps it only when the user turns it
  on (the remote's **blue** key, or the new **Pointer** button in the phone remote's More section).
- Built on the Mac while away from home, installed the same evening (1 Dec). Tested on the TV:
  opening Netflix → firmware turns mouse mode on → TV Bridge turns it off ~0.5 s later and it stays off;
  blue key (483) → pointer on and stays on; blue again → off; Home with pointer on → back to arrow keys.
  The owner then found Netflix unusable with arrows: nothing looked selected and nothing worked.

### 18. Netflix with arrows + OK (TV Bridge 3.3 → 3.4)
- Cause: the phone app moves focus invisibly (no highlight) and its main buttons (Play, Search, tabs) can't take
  key focus at all; it also doesn't scroll a focused poster into view.
- 3.3 drew a white frame around Android's focused item: fine on "Who's Watching?", useless on the home screen.
- 3.4 does the navigation itself while Netflix is in front: arrows move the frame to the nearest clickable item
  in that direction and scroll the row/page; OK clicks it. Needed `flagIncludeNotImportantViews` (else the page
  list is hidden and Down scrolled rows sideways) and a wait for scroll animations.
- Found: `adb shell input keyevent` bypasses the accessibility key filter; tested with real key events via
  `sendevent` to `/dev/input/event0` (IR keypad). Tested: profile pick, home rows Down/Up/Right, opening a title,
  Back. Not yet tested: the video player and the phone remote's arrows in Netflix.

### 19. Pointer came back in Netflix; hardware check (TV Bridge 3.5)
- After the TV closed Netflix for lack of memory and it was opened again, the pointer stayed on: TV Bridge
  guessed the firmware's switch was the user's blue key (no window event nearby).
- 3.5 stops guessing: it sees the real blue key in its key filter and toggles the pointer itself (the
  firmware's blue → 483 mapping didn't fire). Tested: blue on/off, Netflix force-stop + start (pointer
  undone after ~0.4 s), frame starts on the first profile.
- Hardware read over ADB: Amlogic T950S, 4× Cortex-A53 1.46 GHz (32-bit Android), Mali GPU, 512 MB soldered
  RAM (board name says `512m`), zram 374 MB lz4, UI already at 1280×720. RAM can't be upgraded.

### 20. Faster animations, Free up RAM message, smoother Netflix rows (launcher 4.1, TV Bridge 3.6)
- Animation scales set to 0.5 (owner asked for faster animations).
- "Free up RAM does nothing": it did run, but its result was a Toast and this firmware has **no SystemUI**,
  which draws Toasts on Android 14. Also the vendor power service already kills background apps on every app
  switch, so there's rarely anything left. Launcher 4.1 shows its own bottom message ("Already clean · N MB
  free"); the phone remote shows the same result.
- Smooth drag-scrolling was tried (accessibility gestures) and dropped: the TV declares no touchscreen /
  faketouch feature, so Android refuses every injected gesture.
- TV Bridge 3.6 instead: Up/Down move exactly one row (Up takes a row partly under Netflix's see-through top
  bar instead of jumping a page), whole posters on Continue Watching, start on Play, fresh positions after
  each scroll (`clearCache()`). Tested Down ×5 and Up ×5 on the home rows.
