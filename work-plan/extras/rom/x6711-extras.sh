#!/system/bin/sh
# Root side of the X6711 Extras app. Started once after boot, then sleeps in inotifyd until the app saves a new config.
# The config is untrusted input: only known keys with known values are acted on.
CTL=${X6711_CTL:-/data/user_de/0/org.x6711.extras/files/ctl}; CHG=/sys/devices/platform/charger; BAT=/sys/class/power_supply/battery
G=/config/usb_gadget/g1; RUN=/mnt/phh; M=$G/functions/mass_storage.x6711
val() { sed -n "s/^$1=//p" "$CTL/config" 2>/dev/null | head -n 1; }
log() { /system/bin/log -t x6711-extras "$*"; }
w() { [ -e "$2" ] && echo "$1" > "$2" 2>/dev/null; log "$2 <- $1 rc=$?"; }
hw() { [ "$(cat "$2" 2>/dev/null)" = "$1" ] || w "$1" "$2"; }   # compares with the hardware: the charger driver clears its switches when the cable is pulled out
tell() { # the folder belongs to the app: never write or chown through a link that somebody put there
    t=$CTL/status.tmp; rm -rf "$t"; ( set -C; printf '%s\n' "$1" > "$t" ) 2>/dev/null || { log "no status: $1"; return; }
    chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/status"; log "$1"; }
changed() { [ "$(cat "$RUN/x6711_$1" 2>/dev/null)" != "$2" ] || return 1; echo "$2" > "$RUN/x6711_$1"; }   # act only on a change

udc_up() { # Android usually reconnects USB by itself within a second; help only if it does not
    i=0; while [ -z "$(cat $G/UDC)" ] && [ $i -lt 5 ]; do sleep 1; i=$((i + 1)); done; [ -n "$(cat $G/UDC)" ] || getprop sys.usb.controller > $G/UDC; }
ms_on() { # $1 = disk or file, $2 = 1 read only. The function can only be added in the short moment while USB is disconnected.
    mkdir -p $M && echo "" > $M/lun.0/file; echo "$2" > $M/lun.0/ro && echo 1 > $M/lun.0/removable && printf '%s\n' "$1" > $M/lun.0/file || return 1
    k=0; r=1; while [ $k -lt 5 ] && [ $r != 0 ]; do echo none > $G/UDC; ln -s $M $G/configs/b.1/x6711ms 2>/dev/null; r=$?; k=$((k + 1)); [ $r = 0 ] || sleep 2; done
    udc_up; return $r
}
ms_off() { if [ -L $G/configs/b.1/x6711ms ]; then echo none > $G/UDC; rm -f $G/configs/b.1/x6711ms; udc_up; fi; echo "" > $M/lun.0/file; rmdir $M; }
usb_off() { [ -d $M ] || return 0; ms_off; for v in $(sm list-volumes public | awk '$2=="unmounted"{print $1}'); do sm mount "$v"; done; log "usb drive off"; }
usb_on() { # $1 = 1 read only, 0 read and write
    usb_off
    d=$(sm list-disks | head -n 1); [ -n "$d" ] || { tell "usbdrive=off No SD card found"; return; }
    n=${d#disk:}; [ -z "$(sm list-volumes private | grep "^private:${n%,*},")" ] || { tell "usbdrive=off This card is joined with the phone storage, so it cannot be shared"; return; }
    for v in $(sm list-volumes public | awk '$2=="mounted"{print $1}'); do sm unmount "$v"; done
    [ -z "$(sm list-volumes public | grep "^public:${n%,*},.* mounted")" ] || { tell "usbdrive=off The card is in use. Close apps that use it and try again"; return; }
    if grep -q "^/dev/block/vold/public:${n%,*}," /proc/mounts; then tell "usbdrive=off The card is in use. Close apps that use it and try again"; return; fi   # two writers would destroy the card
    b=/dev/block/vold/$d; [ -b "$b" ] || { tell "usbdrive=off No SD card found"; return; }
    if ms_on "$b" "$1"; then tell "The SD card is now a USB drive"; else usb_off; tell "usbdrive=off The USB drive could not be started"; fi
}

usb_iso() { # the newest disc or disk image in Download, always read only
    usb_off
    f=$(ls -t /data/media/0/Download/*.iso /data/media/0/Download/*.ISO /data/media/0/Download/*.img 2>/dev/null | head -n 1); [ -f "$f" ] || { tell "usbdrive=off No .iso or .img file in the Download folder"; return; }
    if ms_on "$f" 1; then tell "USB drive: ${f##*/}"; else usb_off; tell "usbdrive=off This file could not be used as a USB drive"; fi
}

apply() {
    [ -f "$CTL/config" ] || return
    v=$(val bypass);  case "$v" in true) v=1;; *) v=0;; esac; hw $v $CHG/bypass_charger
    v=$(val vib);     case "$v" in 0x49|0x64) ;; *) v=0x80;; esac; changed vib $v && w $v /sys/class/leds/vibrator_single/gain   # the factory settings app allows 0x30 to 0x80
    v=$(val dt2w);    case "$v" in true) v=cc1;; *) v=cc2;; esac; changed dt2w $v && w $v /proc/gesture_function
    v=$(val callgain); case "$v" in moderate|off) ;; *) v=strong;; esac
    if [ "$(cat /metadata/phh/x6711_callgain 2>/dev/null || echo strong)" != "$v" ]; then mkdir -p /metadata/phh; echo $v > /metadata/phh/x6711_callgain; log "call gain $v from next start"; fi
    v=$(val chglimit); case "$v" in 80|85|90) ;; *) v=0;; esac; changed chglimit $v && { stop x6711-chglimit; echo x6711chg > /sys/power/wake_unlock 2>/dev/null; w 0 $CHG/tran_aichg_disable_charger; [ $v = 0 ] || start x6711-chglimit; }
    # stay awake until the limit loop has looked once (it lets go by itself); a cable may just have been plugged in while asleep
    [ "$(getprop init.svc.x6711-chglimit)" = running ] && echo x6711chg > /sys/power/wake_lock
    [ "$(val cardcopy)" = true ] && [ -p $RUN/x6711_copy ] && echo go 1<> $RUN/x6711_copy
    v=$(val usbdrive); case "$v" in ro|rw|iso) ;; *) v=off;; esac
    changed usbdrive $v && case $v in ro) usb_on 1;; rw) usb_on 0;; iso) usb_iso;; off) usb_off;; esac
}

limit() { # stops charging at the limit, starts again 3 points lower. Holds the phone awake only while it is really charging towards the limit.
    L=$(cat $RUN/x6711_chglimit); case "$L" in 80|85|90) ;; *) exit 0;; esac
    trap 'echo 0 > $CHG/tran_aichg_disable_charger; echo x6711chg > /sys/power/wake_unlock; exit 0' TERM INT
    off=0
    while :; do
        c=$(cat $BAT/capacity)
        if [ "$c" -ge "$L" ]; then off=1; elif [ "$c" -le $((L - 3)) ]; then off=0; fi
        hw $off $CHG/tran_aichg_disable_charger
        if [ $off = 0 ] && [ "$(cat $BAT/status)" = Charging ]; then echo x6711chg > /sys/power/wake_lock; else echo x6711chg > /sys/power/wake_unlock 2>/dev/null; fi
        sleep 30 & wait $!
    done
}

case "$1" in
    limit) limit;;
    y) [ "$3" = config ] && apply;;            # called by inotifyd: event, folder, file
    watch) mkdir -p $RUN; rm -f $RUN/x6711_vib $RUN/x6711_dt2w $RUN/x6711_chglimit $RUN/x6711_usbdrive
        i=0; while [ ! -f "$CTL/config" ] && [ $i -lt 60 ]; do sleep 2; i=$((i + 1)); done
        apply; exec inotifyd "$0" "$CTL:y";;
esac
