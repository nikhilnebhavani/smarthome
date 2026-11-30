#!/bin/bash
# Usage: ./tv_check.sh <TV_IP>
# Checks whether an Android TV is genuine Google TV / certified, and its real RAM/storage/CPU.
IP="$1"
if [ -n "$IP" ]; then adb connect "$IP:5555"; sleep 2; fi
A="adb shell"
p() { $A getprop "$1" 2>/dev/null | tr -d '\r'; }

echo "===== DEVICE IDENTITY ====="
echo "Brand/Model     : $(p ro.product.brand) / $(p ro.product.model)"
echo "Manufacturer    : $(p ro.product.manufacturer)"
echo "Device/Board    : $(p ro.product.device) / $(p ro.product.board)"
echo "SoC platform    : $(p ro.board.platform)  $(p ro.soc.manufacturer) $(p ro.soc.model)"
echo "Android version : $(p ro.build.version.release)  (SDK $(p ro.build.version.sdk))"
echo "Security patch  : $(p ro.build.version.security_patch)"
echo "Fingerprint     : $(p ro.build.fingerprint)"
echo "Build tags/type : $(p ro.build.tags) / $(p ro.build.type)"
echo "Client ID (GMS) : $(p ro.com.google.clientidbase)"
echo "GMS version     : $(p ro.com.google.gmsversion)"

echo; echo "===== GOOGLE TV / ANDROID TV FEATURES ====="
F=$($A pm list features | tr -d '\r')
for f in android.software.leanback android.software.leanback_only com.google.android.tv.installed com.google.android.feature.GOOGLE_EXPERIENCE com.google.android.tv.operator_tier android.software.live_tv; do
  echo "$F" | grep -q "feature:$f" && echo "  [YES] $f" || echo "  [NO ] $f"
done

echo; echo "===== KEY GOOGLE PACKAGES ====="
P=$($A pm list packages | tr -d '\r')
for pkg in com.google.android.gms com.android.vending com.google.android.tvlauncher com.google.android.apps.tv.launcherx com.google.android.leanbacklauncher com.google.android.katniss com.google.android.youtube.tv com.netflix.ninja com.google.android.tungsten.setupwraith com.google.android.apps.tv.dreamx; do
  echo "$P" | grep -qx "package:$pkg" && echo "  [YES] $pkg" || echo "  [NO ] $pkg"
done
echo "  (launcherx = real Google TV home; tvlauncher/leanbacklauncher = Android TV home)"

echo; echo "===== HOME LAUNCHER IN USE ====="
$A cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1

echo; echo "===== SUSPICIOUS / PRE-INSTALLED 3RD-PARTY APPS ====="
echo "$P" | grep -iE "pika|oreo|thop|mxplayer|vidmate|tubemate|cinema|hd ?streamz|bee|vpn|kodi" || echo "  none matched common list"
echo "-- System apps not from google/android (vendor bloat) --"
$A pm list packages -s | tr -d '\r' | grep -vE "google|android|qualcomm|mediatek|realtek|amlogic" | head -40

echo; echo "===== RAM (real) ====="
$A cat /proc/meminfo | head -3
MT=$($A cat /proc/meminfo | awk '/MemTotal/{print $2}')
echo "MemTotal ≈ $((MT/1024)) MB  (a true 2 GB device shows ~1800-1950 MB; ~900-1000 MB means 1 GB)"
echo "Reported by system: $(p ro.config.low_ram)  (true = low-RAM 'Go' config)"
$A dumpsys meminfo | grep -E "Total RAM|Free RAM|Used RAM" | head -3

echo; echo "===== STORAGE ====="
$A df -h /data | tail -1

echo; echo "===== CPU ====="
$A cat /proc/cpuinfo | grep -E "Hardware|model name|CPU part|processor" | sort | uniq -c | head
echo "Cores: $($A nproc)"

echo; echo "===== DISPLAY ====="
$A wm size; $A wm density

echo; echo "===== PLAY PROTECT CERTIFICATION HINT ====="
$A dumpsys package com.android.vending | grep -m1 versionName
echo "Also check on TV: Play Store > Settings > About > 'Play Protect certification'"
