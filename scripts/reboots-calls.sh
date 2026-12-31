#!/bin/bash
# reboots-calls.sh COUNT CALLS OUTDIR : restart COUNT times; after the first CALLS restarts make one 20 s call to the free operator line 199 about 45 s after the start,
# measure the call recording, delete it from the phone, then run health.sh about 2.5 minutes after the start. Temporary (DSU) system only: it is kept enabled.
set -u; cd "$(dirname "$0")/.."; O=$3; mkdir -p "$O"; ok=0; D="/sdcard/Recordings/Call recordings"
q(){ timeout 15 adb shell "$1" 2>/dev/null | tr -d '\r'; }
q 'gsi_tool enable' >/dev/null
for i in $(seq 1 "$1"); do
  old=$(q 'cat /proc/sys/kernel/random/boot_id'); [ -n "$old" ] || { echo "no phone"; exit 1; }
  adb reboot; b=$SECONDS; up=0
  while [ $((SECONDS-b)) -lt 240 ]; do sleep 2; s=$(q 'echo "$(cat /proc/sys/kernel/random/boot_id)|$(getprop sys.boot_completed)|$(getprop ro.build.version.release)"')
    case "$s" in "$old|"*|"") ;; *"|1|17") up=1; break;; *"|1|"*) echo "restart $i: WRONG SYSTEM $s"; exit 3;; esac; done
  [ $up = 1 ] || { echo "restart $i: NOT UP after 240 s"; exit 2; }
  B=$SECONDS; echo "restart $i: up after $((B-b)) s"
  if [ "$i" -le "$2" ]; then sleep 45; echo "  sim $(q 'getprop gsm.sim.state') net $(q 'getprop gsm.network.type')"
    q 'input keyevent KEYCODE_WAKEUP; am start -a android.intent.action.CALL -d tel:199' >/dev/null; sleep 9; st=$(q 'dumpsys telecom | grep -m1 -oE "\[state: [A-Z]+|state=[A-Z]+|mCallState: [A-Z]+"'); m=$(q 'dumpsys audio | grep -m1 -oE "MODE_[A-Z_]+"'); sleep 16
    q 'input keyevent KEYCODE_ENDCALL'; sleep 6; f=$(q "ls -t '$D' | head -1")
    if [ -n "$f" ]; then adb pull -q "$D/$f" "$O/call$i.m4a" >/dev/null 2>&1; echo "  call: $st $m, recording $(ffmpeg -hide_banner -i "$O/call$i.m4a" -af volumedetect -f null - 2>&1 | grep -oE 'Duration: [0-9:.]+|(mean|max)_volume: [-0-9.]+ dB' | tr '\n' ' ')"; n=$(q "ls '$D' | wc -l"); [ "$n" = 1 ] && q "content delete --uri content://media/external/audio/media --where \"relative_path LIKE '%Call recordings%'\"; rm -f '$D'/*" >/dev/null
    else echo "  call: $st $m, NO RECORDING"; fi; q 'input keyevent HOME'
  fi
  w=$((150-(SECONDS-B))); [ $w -gt 0 ] && sleep $w
  work-plan/tests/health.sh "restart $i" > "$O/health$i.txt" 2>&1 && { ok=$((ok+1)); echo "  healthy; $(grep -h 'INFO memory' "$O/health$i.txt" | cut -c1-60)"; } || { echo "  PROBLEM:"; grep FAIL "$O/health$i.txt"; }
done; echo "RESTARTS: $ok of $1 healthy"; [ "$ok" = "$1" ]
