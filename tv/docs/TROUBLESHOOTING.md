# Troubleshooting

| Problem | Cause | Fix |
|---|---|---|
| Pointer appears / no highlight after leaving Netflix | TV still in **mouse mode** (`sys.keymouse.state=mouse`); the firmware turns it on for Netflix. TV Bridge 3.2 normally switches it off automatically | Check TV Bridge is running; press **blue** once (or `adb shell input keyevent 483`). Don't disable `com.example.virtualkey` |
| Netflix: no white frame / arrows do nothing | TV Bridge not running, pointer on, or keyboard open | Press **blue** if the pointer is showing; check `settings get secure enabled_accessibility_services` lists TV Bridge; reboot fixes it (BootReceiver re-enables) |
| Netflix: frame lands on a half-hidden poster | Netflix's see-through top/bottom bars cover part of the list | Press the arrow again; OK still opens the framed item |
| Free up RAM seems to do nothing | Before launcher 4.1 its message was a Toast, which this firmware can't show (no SystemUI); also the vendor already closes background apps on every switch | Launcher 4.1 shows "Freed N MB" or "Already clean · N MB free" at the bottom |
| Pointer came back in Netflix by itself | Before 3.5: TV Bridge mistook the firmware's switch (Netflix restarting) for the blue key | Fixed in 3.5; press **blue** once if it ever happens |
| Need the pointer in Netflix or another phone-style app | TV Bridge 3.2+ keeps it off by default | Press **blue**, or the phone remote's **Pointer** button (More section) |
| Netflix shows its screen but no button works | Pointer app disabled, so mouse mode has no pointer | `adb shell pm enable com.example.virtualkey`; in Netflix move the pointer with the arrows, OK = click |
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
