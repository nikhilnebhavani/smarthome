# Troubleshooting

| Problem | Cause | Fix |
|---|---|---|
| Arrow keys do nothing, nothing is highlighted, or a pointer appears | Blue key switched the TV to **mouse mode** (`sys.keymouse.state=mouse`) | Press **blue** again, or `adb shell setprop sys.keymouse.state key`, or restart the TV |
| Home button opens the Zeasn launcher | Vendor re-enabled it | `adb shell pm uninstall -k --user 0 com.zeasn.launcher` and `adb shell cmd role add-role-holder --user 0 android.app.role.HOME com.smarthome.launcher` |
| Phone remote: "Not delivered" / can't connect | TV Bridge stopped or accessibility service off | `adb shell settings put secure enabled_accessibility_services com.smarthome.tvbridge/com.smarthome.tvbridge.BridgeService`; check `whitelist_config.xml` still lists `com.smarthome.tvbridge` |
| Phone remote typing doesn't reach the text box | No focused text field | Select the search box with the remote first, then type |
| Most used row is empty / wrong | Usage access missing | `adb shell appops set com.smarthome.launcher GET_USAGE_STATS allow` |
| Aurora closes by itself | Aurora 4.8.4 bugs (duplicate list items, back navigation) | Open the app page by link (see [APPS.md](APPS.md)); clearing Aurora data doesn't fix it |
| Aurora "App not supported" | The app is restricted to certified devices (Netflix) | See [APPS.md](APPS.md) |
| Netflix asks "New version found" | Update needs the Play Store | Press **Cancel** |
| Netflix TV app (`com.netflix.ninja`) closes after a few seconds | Not compatible with this uncertified TV | Use the phone app (see [APPS.md](APPS.md)) |
| Netflix screenshots are black | Netflix blocks screenshots (secure window) | Normal; look at the TV |
| ADB "No route to host" / "offline" | Two adb servers, or connection dropped | `adb kill-server && adb connect 192.168.1.130:5555`; use `./adbr.sh` |
| `adb root` commands fail | ADB is in non-root mode | `adb root` (then `adb connect` again) |
| TV slow, apps reload | 512 MB RAM | *Free up RAM* in Quick settings or the phone remote; avoid many apps at once |
| Want the original firmware look back | — | `debloat_undo.sh`, then restore files from `tv_backup/` (see [SYSTEM.md](SYSTEM.md) §6) |
| Emergency: TV won't boot | — | Full partition backup on the external disk `TV_BACKUP`; restore needs the Amlogic USB burning tool or root `dd` |
