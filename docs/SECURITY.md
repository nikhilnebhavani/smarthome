# Security audit (1 December 2026)

Checked over ADB as root on the live TV.

## What is clean ✅

| Check | Result |
|---|---|
| Listening ports | Only ADB `5555`, TV Bridge `8080` (PIN-paired), mDNS `5353`, DHCP client |
| Running processes | Only our launcher, TV Bridge, the TV input service, mDNS. No Zeasn process |
| Outgoing connections | Only Google servers, from apps that were just used |
| Accessibility services | Only `com.smarthome.tvbridge` |
| Notification listeners / device admins | None |
| Draw-over-apps | None |
| HTTP proxy / VPN | None |
| User-added CA certificates (traffic interception) | None |
| Installed apps | Our two + Aurora, YouTube, Netflix, Prime Video, JioHotstar, Xstream Play — all signatures checked |
| Zeasn telemetry | Device portal disabled; launcher and store removed for user 0 |

## Open items ⚠️

### 1. Public IPv6 address (most important)
The internet provider gives the TV a **public IPv6 address**, and ADB (`5555`) and TV Bridge (`8080`) listen on
IPv6 too. They are only private if the **router's IPv6 firewall blocks incoming connections**. ADB here has no
approval prompt, so if it were reachable, anyone could control the TV.

- **Test:** phone on mobile data (Wi-Fi off) → open `http://[<TV's IPv6 address>]:8080`. Get the address with
  `adb shell ip -6 addr show eth0` (the global one, not `fe80:…`; it can change). If the page loads, it's exposed.
- **Router fix:** turn on the IPv6 firewall / block unsolicited inbound IPv6.
- **TV-side fix (proposed, not done yet):** make TV Bridge accept only home-network (IPv4 private / link-local)
  clients. ADB itself cannot be restricted without root boot scripts.

### 2. Install permission open for every app
This firmware's default lets any app that asks be allowed to install apps (`REQUEST_INSTALL_PACKAGES` default
`allow`). Android still asks before each install. Proposed: allow only Aurora:
`adb shell appops set <pkg> REQUEST_INSTALL_PACKAGES deny` for the others.

### 3. Firmware weaknesses we cannot fix
- **SELinux is disabled** (no containment if an app is malicious).
- Security patch **2023-10-05**, no updates coming.
- `userdebug` build with test keys, unlocked bootloader, setuid `su` for the shell user.
- ADB without authentication (`ro.adb.secure` unset).

**Practical rules:** install only from Aurora or checked files; don't browse random websites on the TV; keep the
TV on the home network behind the router; keep ADB root off when not needed (`adb unroot`).

## Earlier finding (30 Nov 2026)
Before debloating, Zeasn uploaded telemetry every minute. Details: [../TV_TRAFFIC_REPORT.md](../TV_TRAFFIC_REPORT.md).
