#!/bin/bash
# Undo debloat: re-enables every package that debloat disabled.
cd "$(dirname "$0")"
./adbr.sh 'pm enable com.zeasn.deviceportal.asdprovider.xym_hisi351'
./adbr.sh 'pm enable com.stellamore.tvhotel'
./adbr.sh 'pm enable com.stm.factorytest'
./adbr.sh 'pm enable com.stellamore.guide'
./adbr.sh 'pm enable com.example.textreading'
./adbr.sh 'pm enable com.droidlogic.otaupgrade'
./adbr.sh 'pm enable com.droidlogic.miracast'
./adbr.sh 'pm enable com.android.providers.calendar'
./adbr.sh 'pm enable com.android.healthconnect.controller'
./adbr.sh 'pm enable com.android.health.connect.backuprestore'
./adbr.sh 'pm enable com.android.federatedcompute.services'
./adbr.sh 'pm enable com.android.ondevicepersonalization.services'
./adbr.sh 'pm enable com.android.adservices.api'
./adbr.sh 'pm enable com.android.dynsystem'
./adbr.sh 'pm enable com.android.managedprovisioning'
./adbr.sh 'pm enable com.android.devicelockcontroller'
./adbr.sh 'pm enable com.android.htmlviewer'
./adbr.sh 'pm enable com.android.hotspot2.osulogin'
./adbr.sh 'pm enable com.android.nearby.halfsheet'
./adbr.sh 'pm enable com.android.companiondevicemanager'

# Bring back the Zeasn launcher (it was removed for user 0, still present in /system) and make it home again
./adbr.sh 'cmd package install-existing --user 0 com.zeasn.launcher; cmd role add-role-holder --user 0 android.app.role.HOME com.zeasn.launcher'

# Bring back the Zeasn app store
./adbr.sh 'cmd package install-existing --user 0 zeasn.open.technical.tv.store'

# Turn the Bluetooth software back on (the TV has no Bluetooth chip, so this only matters for a USB dongle)
./adbr.sh 'pm enable com.android.bluetooth; settings put global bluetooth_on 1'

# Vendor mouse-mode pointer: was briefly disabled on 1 Dec 2026, re-enabled the same night (Netflix needs it)
./adbr.sh 'pm enable com.example.virtualkey'
