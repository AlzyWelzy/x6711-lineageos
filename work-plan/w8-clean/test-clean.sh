#!/system/bin/sh
# X6711 clean-up test. Run as root on a TEST build. Nothing is written to a partition; "undo" or a restart brings the daemons back.
#   test-clean.sh check   read only: what runs, memory, log cost
#   test-clean.sh stop    stop the maker daemons, wait 60 s, check that they stay stopped and that the phone is healthy
#   test-clean.sh undo    start them again
#   test-clean.sh apps-off / apps-on   disable / enable the apps planned for removal (restart afterwards, then test calls and the Play Store)
S="tran_ihh_cloudctl getgameserver vendor.datacenter vendor.tranradionet vendor.hap_hal deviceauthen_hal_service paytrigger_hal_service vendor.tranhwinfo-1-0 transtorage vendor.transsion.hardware.tranfacaidl-service"
P="tran_ihh_cloudctl getgameserver trandatacenter tranradionet vendor.transsion.hardware.security.hap@1.0-service vendor.transsion.hardware.security.deviceauthen@2.0-service vendor.mediatek.hardware.paytrigger@1.0-service vendor.mediatek.hardware.tranHwInfo@1.0-service vendor.storage@1.0-service vendor.transsion.hardware.tranfacaidl-service"
A="com.android.imsstack com.android.telephony.imsmedia com.google.android.partnersetup com.android.localtransport com.android.eyedropper"
pidn() { ps -A -o PID,ARGS | awk -v n="$1" '{c=$2; sub(".*/","",c); if (c==n) print $1}' | head -1; }
ticks() { awk '{print $14+$15}' "/proc/$(pidof logd)/stat"; }
health() {
    for h in system_server surfaceflinger cameraserver audioserver netd vold com.android.phone; do echo "  $h pid $(pidof $h)"; done
    echo "  zygote restarts: $(getprop sys.system_server.start_count)"
}
check() {
    n=0
    for p in $P; do i=$(pidn "$p"); if [ -n "$i" ]; then n=$((n+1)); echo "  runs: $p $(grep -m1 '^Pss:' "/proc/$i/smaps_rollup" 2>/dev/null)"; fi; done
    echo "maker daemons running: $n of 10"
    for a in $A; do echo "  app $a: $(pidof $a >/dev/null && echo runs || echo 'not running')"; done
    t=$(ticks); sleep 60; echo "log service: $(( $(ticks) - t )) ticks in 60 s (100 ticks = 1 s of processor time)"
    echo "kernel lines in log: $(logcat -b kernel -d 2>/dev/null | wc -l)"
    health
}
[ "$(id -u)" = 0 ] || { echo "needs root"; exit 1; }
case "$1" in
check) check ;;
stop)
    echo "before"; health; for s in $S; do setprop ctl.stop "$s"; done; sleep 60; echo "after 60 s"; check
    echo "refusals:"; logcat -d -b all | grep -E "avc: +denied" | grep -iE "ctl_|init" | tail -5
    echo "Now try: fingerprint unlock, front camera, a call, Wi-Fi off/on, charging, a game. Then run: check" ;;
undo) for s in $S; do setprop ctl.start "$s"; done; sleep 5; for p in $P; do echo "  $p $(pidn "$p")"; done ;;
apps-off) for a in $A; do pm disable-user --user 0 "$a"; done; echo "Restart, then test: call on VoLTE, SMS, Play Store install, backup screen. Undo: apps-on" ;;
apps-on) for a in $A; do pm enable "$a"; done ;;
*) sed -n 2,7p "$0" ;;
esac
