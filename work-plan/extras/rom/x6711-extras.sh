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

number() { v=$(val "$1"); case "$v" in ''|*[!0-9]*) v=0;; esac; }   # digits only, anything else counts as 0
features_apply() { # forget copied text, SIM guard, battery health page
    number clip; case "$v" in 60|300|900) ;; *) v=0;; esac
    changed clip $v && { if [ $v = 0 ]; then cmd device_config delete clipboard auto_clear_timeout; else cmd device_config put clipboard auto_clear_timeout ${v}000; fi >/dev/null 2>&1; log "copied text kept for ${v}s (0 = standard)"; }
    # one-shot requests: the app resets them to 0 at every start, so nothing happens by itself after a restart
    number locknow; changed locknow "$v" && [ "$v" != 0 ] && { cmd lock_settings require-strong-auth STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN >/dev/null 2>&1; input keyevent 223; log "locked, PIN needed"; }
    number battinfo; changed battinfo "$v" && [ "$v" != 0 ] && { # the folder belongs to the app: as in tell(), never write or chown through a link
        t=$CTL/batt.tmp; rm -rf "$t"; ( set -C; printf 'health=%s\ncycles=%s\n' "$(cat $CHG/battery_health_percent 2>/dev/null)" "$(cat $CHG/tran_battery_cycle 2>/dev/null)" > "$t" ) 2>/dev/null \
            && { chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/batt"; }; }
    return 0
}

# ---- games. Every value is checked here again; anything unknown counts as "off". What outlives a restart is written down in /metadata first.
GUNDO=/metadata/phh; GQ=$RUN/x6711_gameq
gsay() { [ -p $GQ ] && [ "$(getprop init.svc.x6711-gameboost)" = running ] && echo "$1" 1<> $GQ; }
gameboost_off() { # asks the small process to let go and makes sure that it is gone; the maker's service then drops the request
    gsay quit; k=0; while [ "$(getprop init.svc.x6711-gameboost)" = running ] && [ $k -lt 10 ]; do sleep 0.2; k=$((k + 1)); done; stop x6711-gameboost; }
gid() { case "$1" in ''|*[!0-9]*|??????*) return 1;; esac; [ "$1" -ge 10000 ] && [ "$1" -le 19999 ]; }   # number of an ordinary app
gamenet_undo() {
    [ -f $GUNDO/x6711_gamenet ] || return 0; read -r was ids < $GUNDO/x6711_gamenet
    for u in $ids; do gid "$u" && cmd netpolicy remove restrict-background-whitelist "$u" >/dev/null 2>&1; done
    [ "$was" = off ] && cmd netpolicy set restrict-background false >/dev/null 2>&1; rm -f $GUNDO/x6711_gamenet; log "background data as before"; }
gamenet_do() { # $1 = numbers with commas: the game and the chat apps
    was=on; case "$(cmd netpolicy get restrict-background 2>/dev/null)" in *disabled*) was=off;; *enabled*) ;; *) log "background data: no answer"; return;; esac
    have=" $(cmd netpolicy list restrict-background-whitelist 2>/dev/null | tr -c '0-9\n' ' ' | tr '\n' ' ') "; ids=
    for u in $(echo "$1" | tr ',' ' '); do gid "$u" || continue; case "$have" in *" $u "*) ;; *) ids="$ids $u";; esac; done
    mkdir -p $GUNDO && echo "$was$ids" > $GUNDO/x6711_gamenet || return
    for u in $ids; do cmd netpolicy add restrict-background-whitelist "$u" >/dev/null 2>&1; done
    [ $was = on ] || cmd netpolicy set restrict-background true >/dev/null 2>&1; log "background data held for a game"; }
gamemusic_undo() { [ -f $GUNDO/x6711_gamemusic ] || return 0; read -r u < $GUNDO/x6711_gamemusic; gid "$u" && cmd appops set "$u" TAKE_AUDIO_FOCUS default >/dev/null 2>&1; rm -f $GUNDO/x6711_gamemusic; }
game_apply() {
    v=$(val gboost); case "$v" in max:60:[01]|max:90:[01]|max:120:[01]|smooth:60:[01]|smooth:90:[01]|smooth:120:[01]|net:60:1|net:90:1|net:120:1) ;; *) v=off;; esac
    o=$(cat $RUN/x6711_gboost 2>/dev/null || echo off)
    [ "$o" = "$v" ] || { echo "$v" > $RUN/x6711_gboost; if [ $v = off ]; then gameboost_off; elif ! gsay "set $v"; then start x6711-gameboost; fi; log "game boost $v"; }
    v=$(val gbeat); case "$v" in ''|*[!0-9]*) v=0;; esac; [ "$v" = "$(cat $RUN/x6711_gbeat 2>/dev/null || echo 0)" ] || { echo "$v" > $RUN/x6711_gbeat; [ "$v" = 0 ] || gsay beat; }
    v=$(val gedge); case "$v" in 1|3) ;; *) v=0;; esac; [ "$v" = "$(cat $RUN/x6711_gedge 2>/dev/null || echo 0)" ] || { echo "$v" > $RUN/x6711_gedge; w "$v" /proc/border_suppression; }
    v=$(val gnet); case "$v" in ''|*[!0-9,]*) v=off;; esac
    [ "$v" = "$(cat $RUN/x6711_gnet 2>/dev/null || echo off)" ] && { [ "$v" != off ] || [ ! -f $GUNDO/x6711_gamenet ]; } || { echo "$v" > $RUN/x6711_gnet; gamenet_undo; [ "$v" = off ] || gamenet_do "$v"; }
    v=$(val gmusic); gid "$v" || v=0; m=$(cat $GUNDO/x6711_gamemusic 2>/dev/null || echo 0)
    [ "$v" = "$m" ] || { gamemusic_undo; [ "$v" = 0 ] || { mkdir -p $GUNDO && echo "$v" > $GUNDO/x6711_gamemusic && cmd appops set "$v" TAKE_AUDIO_FOCUS ignore >/dev/null 2>&1; }; }
    # the right to use Do Not Disturb, only while a game option needs it. No word about it (early start) = change nothing. The mark keeps us from taking away a right that the owner gave himself.
    case "$(val gdnd)" in
        true) [ -f $GUNDO/x6711_gamednd ] || { mkdir -p $GUNDO && : > $GUNDO/x6711_gamednd && cmd notification allow_dnd org.x6711.extras >/dev/null 2>&1; };;
        false) [ -f $GUNDO/x6711_gamednd ] && { cmd notification disallow_dnd org.x6711.extras >/dev/null 2>&1; rm -f $GUNDO/x6711_gamednd; };;
    esac
    return 0
}
gameboost() { # the service x6711-gameboost: our own small program that talks to the maker's performance service
    [ -p $GQ ] || { rm -f $GQ; mkfifo -m 600 $GQ; }; exec 0<> $GQ
    v=$(cat $RUN/x6711_gboost 2>/dev/null); case "$v" in max:*|smooth:*|net:*) ;; *) exit 0;; esac
    a=$(pm path org.x6711.extras | head -n 1); a=${a#package:}; [ -f "$a" ] || exit 1
    CLASSPATH=$a exec app_process /system/bin --nice-name=x6711-gameboost org.x6711.extras.GameHal "$v"; }

# ---- game panel. While game mode is on the app may draw over games, record the screen without a question and show chat bubbles; afterwards everything is as before.
gameui_apply() {
    m=${GUMARK:-/metadata/phh}/x6711_gameui
    case "$(val gameui)" in
        true) [ -f $RUN/x6711_gameui ] || { mkdir -p "${m%/*}" && : > $m || return 0; : > $RUN/x6711_gameui; cmd appops set org.x6711.extras SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1; cmd appops set org.x6711.extras PROJECT_MEDIA allow >/dev/null 2>&1; cmd notification set_bubbles org.x6711.extras 1 >/dev/null 2>&1; log "game panel allowed"; };;
        false) [ -f $m ] && { cmd appops set org.x6711.extras SYSTEM_ALERT_WINDOW default >/dev/null 2>&1; cmd appops set org.x6711.extras PROJECT_MEDIA default >/dev/null 2>&1; cmd notification set_bubbles org.x6711.extras 0 >/dev/null 2>&1; rm -f $m $RUN/x6711_gameui; log "game panel off"; };;
    esac
    # one picture for each new number; the app sets it back to 0 when it starts, so nothing is taken by itself after a restart
    v=$(val gameshot); case "$v" in ''|*[!0-9]*) v=0;; esac
    changed gameshot "$v" && [ "$v" != 0 ] && { t=$CTL/shot.tmp; rm -rf "$t"
        if ( set -C; umask 077; screencap -p > "$t" ) 2>/dev/null; then chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/shot.png"; else rm -f "$t"; log "no picture"; fi; }
    return 0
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
    [ "$(val cardcopy)" = true ] && [ "$(val gfront)" != 1 ] && [ -p $RUN/x6711_copy ] && echo go 1<> $RUN/x6711_copy
    v=$(val usbdrive); case "$v" in ro|rw|iso) ;; *) v=off;; esac
    changed usbdrive $v && case $v in ro) usb_on 1;; rw) usb_on 0;; iso) usb_iso;; off) usb_off;; esac
    features_apply
    game_apply
    gameui_apply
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
    gameboost) gameboost;;
    y) case "$3" in                            # called by inotifyd: event, folder, file
        config) apply;;
        cardjob) i=0; while [ "$(getprop init.svc.x6711-cardjob)" = running ] && [ $i -lt 20 ]; do sleep 0.2; i=$((i + 1)); done; start x6711-cardjob;;   # the last job may still be leaving
        cardstop) sh /system/bin/x6711-card.sh stop;;
        esac;;
    watch) mkdir -p $RUN; gameboost_off; rm -f $RUN/x6711_gboost; rm -f $RUN/x6711_clip $RUN/x6711_locknow $RUN/x6711_battinfo; rm -f $RUN/x6711_vib $RUN/x6711_dt2w $RUN/x6711_chglimit $RUN/x6711_usbdrive
        i=0; while [ ! -f "$CTL/config" ] && [ $i -lt 60 ]; do sleep 2; i=$((i + 1)); done
        apply; exec inotifyd "$0" "$CTL:y";;
esac
