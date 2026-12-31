#!/system/bin/sh
# Keyboard, Settings, Phone, Contacts... are shipped in this image as "verify" only: they run interpreted until Android's own nightly
# job (needs charging AND an idle phone) reaches them. This compiles exactly these apps, once per system build, then never runs again.
M=/data/misc/x6711/aot; V=$(getprop ro.build.version.incremental)-$(getprop ro.build.date.utc)-$(stat -c %s-%Y /system/product/priv-app/Dialer/Dialer.apk)
[ "$(cat $M 2>/dev/null)" = "$V" ] && exit 0
# not during the setup wizard; low battery or battery saver: wait
i=0; while [ "$(settings get secure user_setup_complete)" != 1 ] || [ "$(cat /sys/class/power_supply/battery/capacity)" -lt 25 ] || [ "$(settings get global low_power)" = 1 ]; do
    i=$((i + 1)); [ $i -gt 120 ] && exit 0; sleep 60; done      # gives up after 2 hours; the next start tries again
sleep 60; bad=0
for p in com.android.inputmethod.latin com.android.settings com.android.dialer com.android.phone com.android.contacts com.android.messaging \
         com.android.documentsui com.android.permissioncontroller com.android.packageinstaller com.android.deskclock org.x6711.extras; do
    pm path $p >/dev/null 2>&1 || continue
    r=$(cmd package compile -m speed -p PRIORITY_BACKGROUND $p 2>&1 | tail -n 1); log -t x6711-aot "$p: $r"; [ "$r" = Success ] || bad=1
done
[ $bad = 0 ] && echo "$V" > $M
