#!/bin/bash
# callprobe.sh LABEL SECONDS: full log + call states. 20 s after each answer, switch the driver from the Transsion relay to the direct
# modem path (SET_TRAN_AI_NR=0); after the call, put it back (=1). Shows which path is silent.
umask 077; d="$(dirname "$0")/../tests/$1"; mkdir -p "$d"; cd "$d" || exit 1
P='CLASSPATH=/data/local/tmp/p.dex app_process /system/bin P set'
adb logcat -b main,system,radio,kernel -v threadtime -T 1 > live.txt & L=$!; trap 'kill $L 2>/dev/null' EXIT
end=$((SECONDS+$2)); last=""; t0=0; sw=0; n=0
while [ $SECONDS -lt $end ]; do
  s=$(timeout 8 adb shell 'dumpsys audio 2>/dev/null | grep -m1 -oE "MODE_(NORMAL|RINGTONE|IN_CALL|IN_COMMUNICATION)"' 2>/dev/null | tr -d '\r\n')
  if [ -n "$s" ] && [ "$s" != "$last" ]; then echo "$(date +%T) $s" >> calls.log
    if [ "$s" = MODE_IN_CALL ]; then t0=$SECONDS; sw=0; n=$((n+1)); echo "$(date +%T) call $n answered, relay path" >> calls.log; fi
    if [ "$last" = MODE_IN_CALL ] && [ $sw = 1 ]; then adb shell "$P SET_TRAN_AI_NR=1" >> calls.log; echo "$(date +%T) relay path restored" >> calls.log; fi; last=$s; fi
  if [ "$s" = MODE_IN_CALL ] && [ $sw = 0 ] && [ $((SECONDS-t0)) -ge 20 ]; then echo "$(date +%T) switching to direct path" >> calls.log; adb shell "$P SET_TRAN_AI_NR=0" >> calls.log; sw=1; fi
  sleep 1
done; echo "$(date +%T) end" >> calls.log
