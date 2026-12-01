# Smart Home

Our home's own systems, built and run locally: no cloud and no accounts.
Each system has its own folder with its own README and docs.

| Folder | What it is |
|---|---|
| [`tv/`](tv) | **Nebhavani's TV**: custom home screen, phone remote and boot sequence for a budget Android TV. |
| [`wifi/`](wifi) | **Wi-Fi QR cards**: scan to join home or guest Wi-Fi, show on a screen or print. |

## Layout rules

- One folder per system (`tv/`, `wifi/`, …). Each has a `README.md`; bigger ones have a `docs/` folder.
- Shared Python environment at the root: `.venv/` (Pillow, segno). Create it with
  `python3 -m venv .venv && .venv/bin/pip install pillow segno`.
- The repo is public. Private data (backups, captures, keys, APKs, Wi-Fi passwords, generated QR cards)
  stays local; see [`.gitignore`](.gitignore).
