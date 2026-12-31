#!/bin/bash
# stress.sh MINUTES OUT : all 8 cores, storage and graphics busy; notes clocks and heat every 30 s, then looks for crashes. Phone on the cable; Android's own heat protection stays on.
M=$1; O=$2; : > "$O"; q(){ timeout 15 adb shell "$1" 2>/dev/null | tr -d '\r'; }
B=$(q 'cat /proc/sys/kernel/random/boot_id')
q 'input keyevent KEYCODE_WAKEUP; am start -W -n com.android.settings/.Settings' >/dev/null
adb shell "for i in 1 2 3 4 5 6 7 8; do timeout $((M*60)) sh -c 'while :; do :; done' & done; timeout $((M*60)) sh -c 'while :; do dd if=/dev/zero of=/data/local/tmp/st.bin bs=1M count=300 conv=fsync 2>/dev/null; sha256sum /data/local/tmp/st.bin >/dev/null; done' & timeout $((M*60)) sh -c 'while :; do input swipe 500 1700 500 500 200; input swipe 500 500 500 1700 200; done' & wait; rm -f /data/local/tmp/st.bin" >/dev/null 2>&1 &
for i in $(seq $((M*2))); do sleep 28; echo "$((i*30))s $(q 'P=/sys/devices/system/cpu/cpufreq; echo "little $(($(cat $P/policy0/scaling_cur_freq)/1000)) big $(($(cat $P/policy6/scaling_cur_freq)/1000)) $(dumpsys thermalservice | sed -n "/Current temperatures from HAL/,/Current cooling/p" | grep -oE "mValue=[0-9.]+, mType=[0-9]+, mName=[A-Za-z_0-9]+" | sed "s/mValue=//; s/, mType=[0-9]*, mName=/ /" | tr "\n" ";") status $(dumpsys thermalservice | grep -m1 -oE "Thermal Status: [0-9]+") free $(grep MemAvailable /proc/meminfo | tr -s " " | cut -d" " -f2)"')" >> "$O"; done; wait
[ "$(q 'cat /proc/sys/kernel/random/boot_id')" = "$B" ] && echo "no restart" >> "$O" || echo "FAIL: the phone restarted" >> "$O"
echo "app crashes $(q 'logcat -b crash -d | grep -c "FATAL EXCEPTION"') native $(q 'logcat -b crash -d | grep -c "Fatal signal"') not responding $(q 'logcat -b events -d | grep -c am_anr')" >> "$O"; cat "$O"
