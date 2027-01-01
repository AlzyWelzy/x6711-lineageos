#!/system/bin/sh
# Keyboard, Settings, Phone, Contacts... are shipped in this image as "verify" only: they run interpreted until Android's own nightly
# job (needs charging AND an idle phone) reaches them. This compiles exactly these apps, once per system build, then never runs again.
# LIST = number of the list below: count it up when the list changes, then it runs once more. Three starts at most, also if an app never compiles or the phone restarts in the middle.
LIST=2; C=/sys/class/power_supply/battery
M=/data/misc/x6711/aot; V=$(getprop ro.build.version.incremental)-$(getprop ro.build.date.utc)-$(stat -c %s-%Y /system/product/priv-app/Dialer/Dialer.apk)-$LIST
[ "$(cat $M 2>/dev/null)" = "$V" ] && exit 0
# not during the setup wizard; low battery, battery saver or a warm phone (40 degrees): wait. Two hours of waiting in all, then the next start tries again.
i=0; ready() { [ "$(settings get secure user_setup_complete)" = 1 ] && [ "$(cat $C/capacity)" -ge 25 ] && [ "$(settings get global low_power)" != 1 ] && { t=$(cat $C/temp 2>/dev/null); [ "${t:-0}" -lt 400 ]; }; }
pause() { while ! ready; do i=$((i + 1)); [ $i -gt 120 ] && { [ -z "$n" ] || echo "$V $((n - 1))" > $M.try; exit 0; }; sleep 60; done; }   # a start that only waited does not count
n=; pause; sleep 60; bad=0
n=$(cat $M.try 2>/dev/null); case "$n" in "$V "[0-9]) n=${n##* };; *) n=0;; esac; [ $n -lt 3 ] || { echo "$V" > $M; rm -f $M.try; log -t x6711-aot "given up"; exit 0; }
n=$((n + 1)); echo "$V $n" > $M.try
for p in com.android.inputmethod.latin com.android.settings com.android.dialer com.android.phone com.android.contacts com.android.messaging \
         com.android.documentsui com.android.permissioncontroller com.android.packageinstaller com.android.deskclock org.x6711.extras \
         com.android.intentresolver com.android.networkstack com.android.providers.contacts com.android.providers.telephony com.android.providers.downloads com.android.providers.calendar \
         com.android.settings.intelligence com.android.credentialmanager com.android.carrierconfig org.lineageos.lineageparts; do
    pm path $p >/dev/null 2>&1 || continue; pause
    r=$(timeout 600 cmd package compile -m speed -p PRIORITY_BACKGROUND $p 2>&1 | tail -n 1); log -t x6711-aot "$p: $r"; [ "$r" = Success ] || bad=1
done
if [ $bad = 0 ] || [ $n -ge 3 ]; then echo "$V" > $M; rm -f $M.try; fi
