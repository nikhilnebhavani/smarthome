# Design prompts for ChatGPT (image generation)

Screenshots of the current design are in `design/current/`.
Upload `SHEET_tv_os.jpg` with prompts 1–2, `SHEET_phone_remote.jpg` with prompts 3–4, and `boot_01_poweron_logo.png` + `boot_02_animation_preview.gif` with prompts 5–6.

Run each prompt in its own ChatGPT chat. If ChatGPT makes only one image, reply: **"Now make direction B"**, then **"Now make direction C"**.

---

## Shared brand brief (already included in every prompt below)

> Brand: "Nebhavani's TV", a private home TV system. Monochrome: true black (#000000) backgrounds, white (#FFFFFF) text and icons, greys for secondary text and card surfaces (#111, #1A1A1A, #8C8C8C). The only colour comes from app logos, and the focused app may glow softly in its own logo colour. Typeface: clean geometric sans (similar to Avenir Next / SF Pro). Minimal, calm, premium, like Apple TV meets Nothing OS. No gradients except very subtle black-to-charcoal. No stock photos, no people.

---

## 1. TV home screen: three design directions

```
Design the home screen for a smart TV operating system called "Nebhavani's TV". I've attached screenshots of the current version (black & white, cards in a grid). Redesign it to be simpler, more beautiful and faster to use with a TV remote (up/down/left/right/OK only, no mouse, no touch).

Brand: monochrome. True black (#000000) background, white text and icons, greys (#111, #1A1A1A, #8C8C8C) for cards and secondary text. The ONLY colour comes from the app logos themselves, and the currently focused app glows softly in its own logo colour (e.g. Netflix red, YouTube red, Prime blue). Clean geometric sans font (like Avenir Next / SF Pro). Premium and calm, like Apple TV meets Nothing OS.

Content to include:
- Top bar: time (large, thin), date, greeting ("Good evening"), small status pills: network (Ethernet/Wi-Fi) and free memory.
- "Continue / Most used" row FIRST: the 5–6 apps used most, shown large: YouTube, Netflix, Prime Video, JioHotstar, Airtel Xstream, SmartTube.
- "Inputs" row: HDMI 1, HDMI 2, AV, Live TV (show a small "connected" dot on AV).
- "All apps" row, smaller tiles.
- "Quick settings" row: Free up RAM (shows "196 MB free"), Settings, Network, Picture & Sound, Manage apps, Files.
- One item is focused (Netflix): it is clearly larger, has a white outline and a soft red glow. Focus must be obvious from 3 metres away.

Hard constraints (the TV is low-end, 512 MB RAM):
- Flat solid shapes only: no blur, no glassmorphism, no video or photo backgrounds, no big shadows.
- Everything visible should fit in a 1920x1080 screen with about 5% safe margins; at most 2.5 rows visible at once.
- Text minimum 24px at 1080p, high contrast.

Show 3 clearly different directions, each as a full 1920x1080 TV screen mockup:
A) "Hero": the focused app gets a big wide banner at the top with its name, rows below.
B) "Minimal": very sparse, big clock on the left, a single horizontal row of large apps, other sections one D-pad press down.
C) "Grid": compact, everything on one screen, small round icons, very tidy.
Label each mockup A, B, C.
```

## 2. TV home screen: the details (run after you pick a direction)

```
Using direction [A/B/C] from before, design these extra TV screens for "Nebhavani's TV" in the same black & white style (1920x1080 each):
1. The app options popup that opens when you hold OK on an app: Move left, Move right, Move to first, Hide, App info, Uninstall. Make it a clean dark sheet, focused option highlighted in white with black text.
2. The "Free up RAM" result: a small toast/pill at the bottom: "Freed 42 MB · 238 MB free", with a thin progress bar.
3. The phone pairing overlay shown on TV: big 4-digit code "5 2 2 5", text "Open the remote on your phone and enter this code", plus a small QR code to open the phone remote.
4. The home screen while an input (HDMI 1) is focused.
Same constraints: flat shapes, no blur, black background, only app logos are colourful.
```

---

## 3. Phone remote app: three design directions

```
Design a mobile phone remote control app (iPhone, 390x844) for a smart TV called "Nebhavani's TV". I've attached screenshots of the current version. It feels too complex: too many buttons, and when I tap, I can't tell if the TV received it, so I tap 2–3 times. Redesign it to be simpler and give clear feedback.

Brand: monochrome. True black background, white and grey UI, one accent: white. App icons keep their own colours. Clean sans font (SF Pro). Calm and premium, like Apple TV Remote meets Nothing OS.

Must have:
- A large D-pad / touchpad area as the main control (swipe = move, tap = OK). Back and Home buttons right below it, big and easy to reach with a thumb.
- Volume up/down and mute, play/pause. Fewer, bigger buttons; hide rare ones (Source, Power, Menu, rewind/forward) behind a "More" button or a swipe-up sheet.
- CLEAR TAP FEEDBACK: show the button's pressed state, then a small "sent" tick/pulse when the TV confirms, and a red "not delivered — retry" state if it fails. Show a connection pill at the top ("Connected to Living Room TV" with a green or grey dot).
- Bottom tabs: Remote, Type, Apps, TV.

Show 3 clearly different directions as phone mockups side by side:
A) "Touchpad first": a big touchpad fills most of the screen with a subtle ripple where you tap.
B) "Classic": a round D-pad wheel with the OK button in the middle, like Apple TV remote.
C) "Minimal": the screen is mostly empty with just 5 huge buttons; everything else is in a slide-up sheet.
Each mockup should show the moment just after tapping OK, with the "sent ✓" feedback visible.
```

## 4. Phone remote: the other tabs (run after you pick a direction)

```
Using direction [A/B/C], design the other screens of the "Nebhavani's TV" phone remote (iPhone 390x844, same black & white style):
1. Type tab: one big text field ("Search on TV…"), a big "Send to TV" button, a mic hint ("tap the mic on your keyboard to speak"), and a live preview line showing what the TV received.
2. Apps tab: apps sorted by most used, with the top 3 as big cards and the rest in a grid of colourful app icons (YouTube, Netflix, Prime Video, JioHotstar, Airtel Xstream, SmartTube, Settings, File Manager). Show one app in a "Opening on TV…" loading state.
3. TV tab: inputs (HDMI 1, HDMI 2, AV connected, Live TV), a free-memory meter (196 / 471 MB) with a "Free up RAM" button, Sleep, Settings.
4. Pairing screen: "Pair with your TV", big 4-digit code input, and a "Scan QR on TV" option.
5. Offline state: the TV is not reachable, with a friendly message and a "Retry" button.
```

---

## 5. Boot: static power-on logo ("N")

```
Design a monogram logo: a single letter "N" for a home TV brand called "Nebhavani's TV". It is shown as the very first image when the TV powers on, alone in the centre of a pure black 1920x1080 screen.

Style: white on true black, geometric, minimal and premium (think Nothing, Apple, Netflix's single "N" but NOT copying it). It must still look good when tiny and when scaled up, use only flat white (no gradients, no glow, no 3D), and be built from simple strokes so it can later be animated.

Show 4 different "N" monogram options on one sheet, each centred in its own black 16:9 frame, labelled 1–4:
1. Thin single-weight line "N" made from one continuous stroke.
2. Bold geometric "N" with a sharp diagonal cut.
3. Rounded, friendly "N".
4. "N" inside a thin outlined rounded square (app-icon style).
```

## 6. Boot: animation storyboard ("N" → "Nebhavani's TV")

```
Using monogram option [1/2/3/4], design a 6-frame storyboard for a 3-second TV boot animation, 1920x1080 frames on pure black, white only:
Frame 1: the "N" monogram alone in the centre (identical to the static power-on logo so the transition is seamless).
Frame 2: the "N" gently slides to the left.
Frame 3: the letters "ebhavani's TV" start appearing one by one to the right of the N, like being typed, with a thin white cursor.
Frame 4: halfway typed: "Nebhava|".
Frame 5: full wordmark "Nebhavani's TV" in clean geometric sans, the "N" now acting as the first letter, cursor still blinking.
Frame 6: final resting state: wordmark centred, cursor gone, a very thin white line fading in below.
No other text (no "Smart Home"). Show all 6 frames in a 3x2 grid, numbered.
```

---

## After you generate

Send me the images you like best (TV direction, phone direction, N monogram and storyboard). I'll build them, keeping everything light enough for the 512 MB TV.
