#!/system/bin/sh
# Root side of the X6711 Extras app. Started once after boot, then sleeps in inotifyd until the app saves a new config.
# The config is untrusted input: only known keys with known values are acted on.
CTL=${X6711_CTL:-/data/user_de/0/org.x6711.extras/files/ctl}; CHG=/sys/devices/platform/charger; BAT=/sys/class/power_supply/battery
G=/config/usb_gadget/g1; RUN=/mnt/phh; M=$G/functions/mass_storage.x6711
val() { sed -n "s/^$1=//p" "$CTL/config" 2>/dev/null | head -n 1; }
log() { /system/bin/log -t x6711-extras "$*"; }
NL='
'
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
    udc_up; [ -n "$(cat $G/UDC)" ] || { r=1; log "usb: the controller did not take the drive"; }   # no connection = the computer sees nothing: say so instead of "on"
    return $r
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

usb_turn() { # in the background: a full or slow card can take minutes, and no other switch may wait for it. One at a time; the last wish counts.
    mkdir $RUN/x6711_usbbusy 2>/dev/null || return 0; u=
    while v=$(cat $RUN/x6711_usbdrive 2>/dev/null); [ "$v" != "$u" ]; do u=$v; timeout 300 sh "$0" usb "$v" || tell "usbdrive=off The USB drive did not answer. Try again"; done
    rmdir $RUN/x6711_usbbusy; [ "$(cat $RUN/x6711_usbdrive 2>/dev/null)" = "$u" ] || usb_turn; }
usb_iso() { # the newest disc or disk image in Download, always read only
    usb_off
    f=$(ls -t /data/media/0/Download/*.iso /data/media/0/Download/*.ISO /data/media/0/Download/*.img 2>/dev/null | head -n 1); [ -f "$f" ] || { tell "usbdrive=off No .iso or .img file in the Download folder"; return; }
    if ms_on "$f" 1; then tell "USB drive: ${f##*/}"; else usb_off; tell "usbdrive=off This file could not be used as a USB drive"; fi
}

new_build() { # once after each system update: rights that a newer version of this app needs, and no old app list. Rights the owner refused stay refused.
    m=/data/misc/x6711/build; b=$(stat -c %s-%Y /system/product/priv-app/X6711Extras/X6711Extras.apk); [ "$(cat $m 2>/dev/null)" != "$b" ] || return 0
    d=$(dumpsys package org.x6711.extras)
    for p in $(grep -o 'permission name="[^"]*"' /system/product/etc/default-permissions/default-permissions-org.x6711.extras.xml | cut -d'"' -f2); do
        l=$(echo "$d" | grep -m 1 "$p: granted=false") || continue
        case "$l" in *USER_SET*|*USER_FIXED*|*POLICY_FIXED*|*ONE_TIME*) ;; *) pm grant org.x6711.extras "$p" </dev/null >/dev/null 2>&1; log "right after update: $p rc=$?";; esac
    done
    rm -rf /data/system/package_cache/*; mkdir -p ${m%/*} && echo "$b" > $m; log "new build $b"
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
    number ota; changed ota "$v" && [ "$v" != 0 ] && start x6711-ota
    number otaback; changed otaback "$v" && [ "$v" != 0 ] && start x6711-otaback
    number smsop; changed smsop "$v" && { [ "$v" != 0 ] && { m=allow; r=allow; } || { m=default; r=ignore; }; cmd appops set org.x6711.extras READ_RESTRICTED_MESSAGES $r >/dev/null 2>&1; cmd appops set org.x6711.extras WRITE_SMS $m >/dev/null 2>&1; }   # only while a backup is saved or restored. Without the first, Android 17 shows no message at all and no error
    number diary; changed diary "$v" && [ "$v" != 0 ] && { diary_out </dev/null >/dev/null 2>&1 & }   # takes some seconds: the switches must not wait
    return 0
}
diary_out() { # the page Battery health is open: from Android's own notes only level, cable, heat, voltage, screen, and the number of the app that kept the phone awake
    t=$CTL/diary.tmp; rm -rf "$t"; ( set -C; { timeout 60 dumpsys -t 70 batterystats -c --history 2>/dev/null; echo "end $?"; } | awk -F, '
        $1 == "end 0" { ok = 1 }
        $2 == "hsp" { u[$3] = $4; next }
        $2 != "h" { next }
        { n = split($3, a, ":"); t += a[1]; if (n > 1) { if (a[2] == "RESET") print t, "START"; if ($3 ~ /TIME:/) print t, "TIME", a[n]; else if (a[2] == "START" || a[2] == "SHUTDOWN") print t, a[2]; next }
          o = ""; for (i = 4; i <= NF; i++) { k = $i
            if (k ~ /^B[lptv]=/ || k ~ /^[+-][Sr]$/) o = o " " k
            else if (k ~ /^-w/) o = o " -w"
            else if (k ~ /^[+]?w=[0-9]+$/) { sub(/^[+]?w=/, "", k); o = o " w=" (k in u ? u[k] : 1000) } }
          if (o != "") print t o }
        END { exit !ok }' > "$t" ) 2>/dev/null && [ -s "$t" ] || { rm -rf "$t"; return 0; }; chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/diary"; }

# ---- games. Every value is checked here again; anything unknown counts as "off". What outlives a restart is written down in /metadata first.
GUNDO=/metadata/phh; GQ=$RUN/x6711_gameq
gsay() { [ -p $GQ ] && [ "$(getprop init.svc.x6711-gameboost)" = running ] && echo "$1" 1<> $GQ; }
gameboost_off() { # asks the small process to let go and makes sure that it is gone; the maker's service then drops the request
    gsay quit; k=0; while [ "$(getprop init.svc.x6711-gameboost)" = running ] && [ $k -lt 10 ]; do sleep 0.2; k=$((k + 1)); done; stop x6711-gameboost; }
gid() { case "$1" in ''|*[!0-9]*|??????*) return 1;; esac; [ "$1" -ge 10000 ] && [ "$1" -le 19999 ]; }   # number of an ordinary app
gamenet_undo() {
    [ -f $GUNDO/x6711_gamenet ] || return 0; read -r was ids < $GUNDO/x6711_gamenet
    for u in $ids; do gid "$u" && cmd netpolicy remove restrict-background-whitelist "$u" >/dev/null 2>&1; done
    if [ "$was" = off ]; then cmd netpolicy set restrict-background false >/dev/null 2>&1
        case "$(cmd netpolicy get restrict-background 2>/dev/null)" in *disabled*) ;; *) log "background data: no answer, tried again at the next change"; return 1;; esac; fi
    rm -f $GUNDO/x6711_gamenet; log "background data as before"; return 0; }
gamenet_do() { # $1 = numbers with commas: the game and the chat apps
    was=on; case "$(cmd netpolicy get restrict-background 2>/dev/null)" in *disabled*) was=off;; *enabled*) ;; *) log "background data: no answer"; return;; esac
    have=" $(cmd netpolicy list restrict-background-whitelist 2>/dev/null | tr -c '0-9\n' ' ' | tr '\n' ' ') "; ids=
    for u in $(echo "$1" | tr ',' ' '); do gid "$u" || continue; case "$have" in *" $u "*) ;; *) ids="$ids $u";; esac; done
    mkdir -p $GUNDO && echo "$was$ids" > $GUNDO/x6711_gamenet || return
    for u in $ids; do cmd netpolicy add restrict-background-whitelist "$u" >/dev/null 2>&1; done
    [ $was = on ] || cmd netpolicy set restrict-background true >/dev/null 2>&1; log "background data held for a game"; }
gamemusic_undo() { [ -f $GUNDO/x6711_gamemusic ] || return 0; read -r gm < $GUNDO/x6711_gamemusic; for u in $(echo "$gm" | tr ',' ' '); do gid "$u" && cmd appops set "$u" TAKE_AUDIO_FOCUS default >/dev/null 2>&1; done; rm -f $GUNDO/x6711_gamemusic; }
game_apply() {
    v=$(val gboost); case "$v" in max:60:[01]|max:90:[01]|max:120:[01]|smooth:60:[01]|smooth:90:[01]|smooth:120:[01]|net:60:1|net:90:1|net:120:1) ;; *) v=off;; esac
    o=$(cat $RUN/x6711_gboost 2>/dev/null || echo off)
    [ "$o" = "$v" ] || { echo "$v" > $RUN/x6711_gboost; if [ $v = off ]; then gameboost_off; elif ! gsay "set $v"; then start x6711-gameboost; fi; log "game boost $v"; }
    v=$(val gbeat); case "$v" in ''|*[!0-9]*) v=0;; esac; [ "$v" = "$(cat $RUN/x6711_gbeat 2>/dev/null || echo 0)" ] || { echo "$v" > $RUN/x6711_gbeat; [ "$v" = 0 ] || gsay beat || [ "$(cat $RUN/x6711_gboost 2>/dev/null || echo off)" = off ] || [ "$(getprop init.svc.x6711-gameboost)" = running ] || { log "game boost was gone, started again"; start x6711-gameboost; }; }
    v=$(val gedge); case "$v" in 1|3) ;; *) v=0;; esac; [ "$v" = "$(cat $RUN/x6711_gedge 2>/dev/null || echo 0)" ] || { echo "$v" > $RUN/x6711_gedge; w "$v" /proc/border_suppression; }
    v=$(val gnet); case "$v" in ''|*[!0-9,]*) v=off;; esac
    [ "$v" = "$(cat $RUN/x6711_gnet 2>/dev/null || echo off)" ] && { [ "$v" != off ] || [ ! -f $GUNDO/x6711_gamenet ]; } || { echo "$v" > $RUN/x6711_gnet; gamenet_undo && [ "$v" != off ] && gamenet_do "$v"; }
    # numbers of all games that may not stop the music, also while none is open: Android looks at this only in the moment when a game asks for the sound. "Reset app preferences" clears it, so the first one is looked up.
    v=$(val gmusic); case "$v" in ''|*[!0-9,]*) v=0;; esac; m=$(cat $GUNDO/x6711_gamemusic 2>/dev/null || echo 0)
    [ "$v" = "$m" ] || { gamemusic_undo; m=; }
    [ "$v" = 0 ] || { [ -n "$m" ] && case "$(cmd appops get "${v%%,*}" TAKE_AUDIO_FOCUS 2>/dev/null)" in *ignore*) true;; *) false;; esac; } || { mkdir -p $GUNDO && echo "$v" > $GUNDO/x6711_gamemusic && for u in $(echo "$v" | tr ',' ' '); do gid "$u" && cmd appops set "$u" TAKE_AUDIO_FOCUS ignore >/dev/null 2>&1; done; }
    # the right to use Do Not Disturb, only while a game option needs it. No word about it (early start) = change nothing. The mark keeps us from taking away a right that the owner gave himself.
    case "$(val gdnd)" in
        true) [ -f $GUNDO/x6711_gamednd ] && [ -z "$(val gdndask)" ] || { mkdir -p $GUNDO && : > $GUNDO/x6711_gamednd && cmd notification allow_dnd org.x6711.extras >/dev/null 2>&1; };;   # gdndask: the app does not have it, for example after "Reset app preferences"
        false) [ -f $GUNDO/x6711_gamednd ] && { cmd notification disallow_dnd org.x6711.extras >/dev/null 2>&1; rm -f $GUNDO/x6711_gamednd; };;
    esac
    return 0
}
gameboost() { # the service x6711-gameboost: our own small program that talks to the maker's performance service
    [ -p $GQ ] || { rm -f $GQ; mkfifo -m 600 $GQ; }; exec 0<> $GQ
    v=$(cat $RUN/x6711_gboost 2>/dev/null); case "$v" in max:*|smooth:*|net:*) ;; *) exit 0;; esac
    a=$(pm path org.x6711.extras </dev/null | head -n 1);   # not our pipe: the system may not read it and the call would fail
    a=${a#package:}; [ -f "$a" ] || { log "game boost: own app file not found"; exit 1; }
    CLASSPATH=$a exec app_process /system/bin --nice-name=x6711-gameboost org.x6711.extras.GameHal "$v"; }

# ---- game panel. While game mode is on the app may draw over games, record the screen without a question and show chat bubbles; afterwards everything is as before.
gameui_apply() { # looks at the real right: "Reset app preferences" takes it away, and the short "false" with which the app asks again can be missed while another switch takes long
    m=${GUMARK:-/metadata/phh}/x6711_gameui
    case "$(val gameui)" in
        true) [ -f $RUN/x6711_gameui ] && case "$(cmd appops get org.x6711.extras SYSTEM_ALERT_WINDOW 2>/dev/null)" in *"SYSTEM_ALERT_WINDOW: allow"*) true;; *) false;; esac || { mkdir -p "${m%/*}" && : > $m || return 0; : > $RUN/x6711_gameui; cmd appops set org.x6711.extras SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1; cmd appops set org.x6711.extras PROJECT_MEDIA allow >/dev/null 2>&1; cmd notification set_bubbles org.x6711.extras 1 >/dev/null 2>&1; log "game panel allowed"; };;
        false) [ -f $m ] && { cmd appops set org.x6711.extras SYSTEM_ALERT_WINDOW default >/dev/null 2>&1; cmd appops set org.x6711.extras PROJECT_MEDIA default >/dev/null 2>&1; cmd notification set_bubbles org.x6711.extras 0 >/dev/null 2>&1; rm -f $m $RUN/x6711_gameui; log "game panel off"; };;
    esac
    # one picture for each new number; the app sets it back to 0 when it starts, so nothing is taken by itself after a restart
    v=$(val gameshot); case "$v" in ''|*[!0-9]*) v=0;; esac
    changed gameshot "$v" && [ "$v" != 0 ] && { t=$CTL/shot.tmp; rm -rf "$t"
        if ( set -C; umask 077; timeout 4 screencap -p </dev/null > "$t" ) 2>/dev/null; then chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/shot.png"; else rm -f "$t"; log "no picture"; fi; }
    return 0
}

# ---- more help for games: message line, game stays alive, other apps wait, cooling before charging. Values are checked here again; anything unknown counts as "off".
GMBOX=org.x6711.extras/org.x6711.extras.GameInboxService; UPT=${X6711_UPTIME:-/proc/uptime}
gpkg() { case "$1" in ''|.*|*[!A-Za-z0-9_.]*) return 1;; esac; [ ${#1} -le 150 ]; }   # name of an app
gamehold_undo() { # one step gives everybody the internet back; the marks are cleaned afterwards. All of this is gone after a restart anyway.
    [ -f $RUN/x6711_ghold ] || return 0; k=0; while cmd connectivity set-chain3-enabled false >/dev/null 2>&1; case "$(cmd connectivity get-chain3-enabled 2>/dev/null)" in *disabled*) false;; *) [ $k -lt 5 ];; esac; do k=$((k + 1)); sleep 1; done
    read -r gl < $RUN/x6711_ghold
    for p in $(echo "$gl" | tr ',*?[' ' '); do gpkg "$p" && cmd connectivity set-package-networking-enabled true "$p" >/dev/null 2>&1; done
    [ $k -lt 5 ] || { log "no answer: tried again at the next change"; return 1; }; rm -f $RUN/x6711_ghold; log "all apps have internet again"; }
gamehold_do() { # $1 = names with commas
    case "$(cmd connectivity get-chain3-enabled 2>/dev/null)" in *disabled*) ;; *) log "other apps do not wait: the list is not free"; return;; esac
    echo "$1" > $RUN/x6711_ghold || return; n=0
    for p in $(echo "$1" | tr ',' ' '); do gpkg "$p" && [ $n -lt 80 ] && { n=$((n + 1)); cmd connectivity set-package-networking-enabled false "$p" >/dev/null 2>&1; }; done
    cmd connectivity set-chain3-enabled true >/dev/null 2>&1; log "$n apps wait for the game"; }
gamekeep_undo() {
    [ -f $GUNDO/x6711_gamekeep ] || return 0; read -r o < $GUNDO/x6711_gamekeep
    case "$o" in ''|*[!0-9]*) cmd device_config delete activity_manager max_previous_time >/dev/null 2>&1; o=;; *) cmd device_config put activity_manager max_previous_time "$o" >/dev/null 2>&1;; esac
    [ "$(cmd device_config get activity_manager max_previous_time 2>/dev/null)" = 600000 ] && [ "$o" != 600000 ] || rm -f $GUNDO/x6711_gamekeep; }   # not done yet: tried again at the next change
KBOX=org.x6711.extras/org.x6711.extras.KeepService
keep_apply() { # "Keep messages": the right to see notifications, only while it is on. No word about it (early start) = change nothing. Android takes the right for Do Not Disturb away together with it: a game that needs it gets it back.
    case "$(val kbox)" in
        true) [ -f $RUN/x6711_kbox ] && case "$(cmd settings get secure enabled_notification_listeners 2>/dev/null)" in *org.x6711.extras/*KeepService*) true;; *) false;; esac || { mkdir -p $GUNDO && : > $GUNDO/x6711_kbox && cmd notification allow_listener $KBOX >/dev/null 2>&1 && : > $RUN/x6711_kbox; };;   # looked up every time: "Reset app preferences" takes it away
        false) rm -f $RUN/x6711_kbox; [ -f $GUNDO/x6711_kbox ] && cmd notification disallow_listener $KBOX >/dev/null 2>&1 && { rm -f $GUNDO/x6711_kbox; [ "$(val gdnd)" != true ] || cmd notification allow_dnd org.x6711.extras >/dev/null 2>&1; };;
    esac
    return 0
}
gamemore_apply() {
    # messages during play: the right to see notifications. No word about it (early start) = change nothing. The mark keeps us from taking away a right that the owner gave himself.
    case "$(val ginbox)" in
        true) case "$(cmd settings get secure enabled_notification_listeners 2>/dev/null)" in *org.x6711.extras/*GameInboxService*) ;; *) mkdir -p $GUNDO && : > $GUNDO/x6711_ginbox && cmd notification allow_listener $GMBOX >/dev/null 2>&1;; esac;;   # looked up every time: "Reset app preferences" takes it away
        false) [ -f $GUNDO/x6711_ginbox ] && { cmd notification disallow_listener $GMBOX >/dev/null 2>&1; rm -f $GUNDO/x6711_ginbox; [ "$(val gdnd)" != true ] || cmd notification allow_dnd org.x6711.extras >/dev/null 2>&1; };;
    esac
    # the game stays the "last app" for ten minutes instead of one, and for five minutes after leaving it Android does not cut its internet
    v=$(val gkeep); case "$v" in front) ;; away:*:*) p=${v##*:}; k=${v#away:}; k=${k%%:*}; case "$k" in ''|*[!0-9]*) v=;; esac; gpkg "$p" && [ "$v" = "away:$k:$p" ] || v=;; *) v=;; esac
    if [ -z "$v" ]; then
        gamekeep_undo; [ ! -f $RUN/x6711_gkeep ] || { read -r p < $RUN/x6711_gkeep; p=${p##*:}; [ "$p" = front ] || { gpkg "$p" && cmd deviceidle tempwhitelist -r "$p" >/dev/null 2>&1; }; rm -f $RUN/x6711_gkeep; }
    elif changed gkeep "$v"; then
        [ -f $GUNDO/x6711_gamekeep ] || { o=$(cmd device_config get activity_manager max_previous_time 2>/dev/null); mkdir -p $GUNDO && echo "$o" > $GUNDO/x6711_gamekeep && cmd device_config put activity_manager max_previous_time 600000 >/dev/null 2>&1; }
        [ "$v" = front ] || cmd deviceidle tempwhitelist -d 300000 "$p" >/dev/null 2>&1
    fi
    v=$(val ghold); case "$v" in *[!A-Za-z0-9_.,]*) v=;; esac
    [ "$v" = "$(cat $RUN/x6711_ghold 2>/dev/null)" ] || { gamehold_undo && [ -n "$v" ] && gamehold_do "$v"; }
    # charging waits until the battery has cooled down: only for a time in the next 20 minutes
    v=$(val gcool); case "$v" in ''|*[!0-9]*|??????????*) v=0;; esac; [ "$v" = 0 ] || cooling "$v" || v=0
    [ "$v" = "$(cat $RUN/x6711_cooling 2>/dev/null || echo 0)" ] || { stop x6711-cooldown; cool_end; [ "$v" = 0 ] || { echo "$v" > $RUN/x6711_cooling; start x6711-cooldown; log "charging waits for a cool battery"; }; }
    return 0
}
cooling() { # is this end time (seconds since the start of the phone, without a word: the noted one) still ahead, and at most 20 minutes away?
    ce=$1; [ -n "$ce" ] || ce=$(cat $RUN/x6711_cooling 2>/dev/null); case "$ce" in ''|*[!0-9]*) return 1;; esac
    read -r cn cx < $UPT; cn=${cn%%.*}; case "$cn" in ''|*[!0-9]*) return 1;; esac; [ "$ce" -gt "$cn" ] && [ "$ce" -le $((cn + 1230)) ]; }
cool_end() { [ -f $RUN/x6711_cooling ] || return 0; [ "$(getprop init.svc.x6711-chglimit)" = running ] && echo x6711chg > ${WAKE:-/sys/power}/wake_lock   # stay awake until the charge limit has looked again (within 30 seconds, it lets go by itself)
    w 0 $CHG/tran_aichg_disable_charger; echo x6711cool > ${WAKE:-/sys/power}/wake_unlock 2>/dev/null; rm -f $RUN/x6711_cooling; log "charging as usual"; }   # the mark goes last: killed in between, everything is done once more
cooldown() { # the service x6711-cooldown. If it is killed Android starts it again, so charging can never stay off: every way out ends in cool_end.
    cooling && echo x6711cool > ${WAKE:-/sys/power}/wake_lock
    while cooling; do
        t=$(cat $BAT/temp 2>/dev/null); c=$(cat $BAT/capacity 2>/dev/null); case "$t" in ''|*[!0-9]*) break;; esac; case "$c" in ''|*[!0-9]*) break;; esac
        [ "$t" -gt 370 ] && [ "$t" -lt 800 ] && [ "$c" -ge 21 ] && [ "$(val gcool)" = "$ce" ] || break
        hw 1 $CHG/tran_aichg_disable_charger; sleep 10
    done
    cool_end; echo x6711cool > ${WAKE:-/sys/power}/wake_unlock 2>/dev/null; stop x6711-cooldown; }


# ---- "Remove apps": what the owner ticked. The request is untrusted too: only names of apps, and never a part of the system.
apps_out() { # $CTL/appjob = "id=N", then lines "remove|keep|forget NAME" (keep = the data stays, forget = delete the data of an app that is gone). $CTL/appdone gets one line for each app, "end" at last
    l=$(head -n 101 "$CTL/appjob" 2>/dev/null); rm -rf "$CTL/appjob"; r=${l%%$NL*}; case "$r" in id=*[!0-9]*|id=) return;; id=*) ;; *) return;; esac   # away at once: nothing is ever removed a second time
    printf '%s\n' "$l" | sed 1d | { while read -r v p x; do
        gpkg "$p" || continue; s=NO_SUCH_APP; log "$v $p"
        case "$v" in
            remove|keep) k=; [ $v = keep ] && k=-k; pm list packages -3 --user 0 </dev/null | grep -qxF "package:$p" && s=$(timeout 90 pm uninstall $k --user 0 "$p" </dev/null 2>&1 | tail -n 1);;
            forget) if [ -n "$(pm path --user 0 "$p" </dev/null)" ]; then s=INSTALLED_AGAIN   # never the app itself
                elif pm list packages -u -3 --user 0 </dev/null | grep -qxF "package:$p"; then
                    u=; case "$(pm install-existing --user 0 "$p" </dev/null 2>&1)" in *" installed for user"*) u="--user 0";; esac   # another user has the app: only our part may go
                    s=$(timeout 90 pm uninstall $u "$p" </dev/null 2>&1 | tail -n 1); fi;;
            *) continue;;
        esac; r="$r$NL$p	$s"; give appdone "$r"; log "$v $p: $s"
    done; give appdone "$r${NL}end"; }; }
give() { t=$CTL/$1.tmp; rm -rf "$t"; ( set -C; printf '%s\n' "$2" > "$t" ) 2>/dev/null || return 0; chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/$1"; }   # as in tell()

direct_ok() { # direct power does not charge the battery: only from 20 %, and once it is on down to 15 %. No number = charge as usual.
    c=$(cat $BAT/capacity 2>/dev/null); case "$c" in ''|*[!0-9]*|????*) return 1;; esac
    if [ "$(cat $CHG/bypass_charger 2>/dev/null)" = 1 ]; then [ "$c" -ge 15 ]; else [ "$c" -ge 20 ]; fi; }

# ---- routines. Values are checked here again; no word = change nothing.
prof() { settings --lineage "$@" </dev/null 2>/dev/null; }
# saved networks, one "net=NAME" a line. Android prints number (12 wide), name and kinds of security in columns and without quotes, so the known kinds are cut off at the end.
wifi_saved() {
    s='(open|wep|owe|dpp|unknown|wpa2-psk|wpa3-sae|wpa2-enterprise|wpa3 enterprise( 192-bit)?|wapi-psk|wapi-cert|passpoint r1/r2|passpoint r3)\^?'
    cmd wifi list-networks </dev/null 2>/dev/null | LC_ALL=C sed -nE "s#^[0-9][0-9 ]{11} (.*[^ ]) +$s(/$s)* *\$#net=\\1#p" | head -n 100; }
auto_apply() {
    # LineageOS "System profiles" would work against the routines: off as long as a routine is switched on. The old value is noted first and given back unless somebody has changed it since.
    m=$GUNDO/x6711_profiles; k=system_profiles_enabled
    case "$(val aprof)" in
        true) [ -f $m ] || { o=$(prof get system $k); case "$o" in 0) ;; 1|null) mkdir -p $GUNDO && echo "$o" > $m && { prof put system $k 0; log "system profiles off"; };; esac; };;
        false) [ -f $m ] && { read -r o < $m; if [ "$(prof get system $k)" = 0 ]; then case "$o" in null) prof delete system $k >/dev/null;; *) prof put system $k 1;; esac; fi; rm -f $m; log "system profiles as before"; };;
    esac
    # the sound mode, once for each wish and only when it is fresh: an old line must not change anything after a restart
    v=$(val aring); u=${v%%:*}; o=${v#*:}; case "$o" in silent) o=SILENT;; vibrate) o=VIBRATE;; ring) o=NORMAL;; *) u=;; esac
    case "$u" in ''|*[!0-9]*|??????????*) ;; *) read -r n x < $UPT; n=${n%%.*}; [ "$u" -le $((n + 5)) ] && [ "$u" -ge $((n - 60)) ] && changed aring "$v" && { cmd audio set-ringer-mode $o </dev/null >/dev/null 2>&1; log "sound mode $o"; };; esac
    # the name of the Wi-Fi in use, asked once for each connection; with ":all" also the names of the saved ones, for the list on the page
    v=$(val awifi); u=${v%:all}; case "$u" in ''|*[!0-9]*|??????????*) u=;; esac
    [ -z "$u" ] || { changed awifi "$v" && { a="id=$u${NL}now=$(cmd wifi status </dev/null 2>/dev/null | sed -n 's/^Wifi is connected to "\(.*\)"$/\1/p' | head -n 1)"
        [ "$v" = "$u" ] || a="$a$NL$(wifi_saved)"; give wifi "$a"; }; }
    return 0
}

apply() {
    [ -f "$CTL/config" ] || return
    v=$(val bypass);  case "$v" in true) direct_ok && v=1 || v=0;; *) v=0;; esac; hw $v $CHG/bypass_charger
    v=$(val vib);     case "$v" in 0x49|0x64) ;; *) v=0x80;; esac; changed vib $v && w $v /sys/class/leds/vibrator_single/gain   # the factory settings app allows 0x30 to 0x80
    v=$(val dt2w);    case "$v" in true) v=cc1;; *) v=cc2;; esac; changed dt2w $v && w $v /proc/gesture_function
    v=$(val callgain); case "$v" in moderate|off) ;; *) v=strong;; esac
    if [ "$(cat /metadata/phh/x6711_callgain 2>/dev/null || echo strong)" != "$v" ]; then mkdir -p /metadata/phh; echo $v > /metadata/phh/x6711_callgain; log "call gain $v from next start"; fi
    v=$(val chglimit); case "$v" in 80|85|90) ;; *) v=0;; esac; changed chglimit $v && { stop x6711-chglimit; echo x6711chg > /sys/power/wake_unlock 2>/dev/null; w 0 $CHG/tran_aichg_disable_charger; [ $v = 0 ] || start x6711-chglimit; }
    # stay awake until the limit loop has looked once (it lets go by itself); a cable may just have been plugged in while asleep
    [ "$(getprop init.svc.x6711-chglimit)" = running ] && echo x6711chg > /sys/power/wake_lock
    [ "$(val cardcopy)" = true ] && [ "$(val gfront)" != 1 ] && [ -p $RUN/x6711_copy ] && echo go 1<> $RUN/x6711_copy
    v=$(val usbdrive); case "$v" in ro|rw|iso) ;; *) v=off;; esac
    changed usbdrive $v && { usb_turn </dev/null >/dev/null 2>&1 & }
    features_apply
    game_apply
    gameui_apply
    gamemore_apply
    auto_apply
    keep_apply
}

limit() { # stops charging at the limit, starts again 3 points lower. Holds the phone awake only while it is really charging towards the limit.
    L=$(cat $RUN/x6711_chglimit); case "$L" in 80|85|90) ;; *) stop x6711-chglimit; exit 0;; esac   # stop: init would start it again for ever
    trap 'echo 0 > $CHG/tran_aichg_disable_charger; echo x6711chg > /sys/power/wake_unlock; exit 0' TERM INT
    off=0
    while :; do
        c=$(cat $BAT/capacity)
        if [ "$c" -ge "$L" ]; then off=1; elif [ "$c" -le $((L - 3)) ]; then off=0; fi
        if cooling; then hw 1 $CHG/tran_aichg_disable_charger; else hw $off $CHG/tran_aichg_disable_charger; fi   # a hot battery after a game cools down first
        if [ $off = 0 ] && [ "$(cat $BAT/status)" = Charging ]; then echo x6711chg > /sys/power/wake_lock; else echo x6711chg > /sys/power/wake_unlock 2>/dev/null; fi
        sleep 30 & wait $!
    done
}

case "$1" in
    apply) apply;;
    limit) limit;;
    usb) case "$2" in ro) usb_on 1;; rw) usb_on 0;; iso) usb_iso;; off) usb_off;; esac; exit 0;;
    gameboost) gameboost;;
    cooldown) cooldown;;
    y) case "$3" in                            # called by inotifyd: event, folder, file
        config|again) timeout 150 sh "$0" apply || log "a switch did not finish: $?";;   # one thing that hangs must never block all later switches
        cardjob) i=0; while [ "$(getprop init.svc.x6711-cardjob)" = running ] && [ $i -lt 20 ]; do sleep 0.2; i=$((i + 1)); done; start x6711-cardjob;;   # the last job may still be leaving
        appjob) apps_out </dev/null >/dev/null 2>&1 &;;   # takes a while: the switches must not wait for it
        cardstop) sh /system/bin/x6711-card.sh stop;;
        multi) read -r c v < "$CTL/multi"; rm -f "$CTL/multi"; case "$c:$v" in *[!0-9:]*|:*|*:|??????*) ;; *:0|*:1) timeout 5 service call audio "$c" i32 "$v" </dev/null >/dev/null 2>&1;; esac;;   # Android's own switch for "Music goes on when another app plays sound"
        esac;;
    watch) mkdir -p $RUN; rm -rf "$CTL/appjob"; gameboost_off; rm -f $RUN/x6711_gboost; rm -f $RUN/x6711_clip $RUN/x6711_locknow $RUN/x6711_battinfo $RUN/x6711_diary $RUN/x6711_ota $RUN/x6711_otaback $RUN/x6711_smsop; rm -f $RUN/x6711_vib $RUN/x6711_dt2w $RUN/x6711_chglimit $RUN/x6711_usbdrive; rmdir $RUN/x6711_usbbusy 2>/dev/null
        i=0; while [ ! -f "$CTL/config" ] && [ $i -lt 60 ]; do sleep 2; i=$((i + 1)); done
        new_build; timeout 300 sh "$0" apply; ( sleep 1; t=$CTL/again.tmp; rm -rf "$t"; ( set -C; : > "$t" ) 2>/dev/null && mv -f "$t" "$CTL/again" ) &   # one more look once inotifyd watches: a switch saved during the first look would be missed
        exec inotifyd "$0" "$CTL:y";;
esac
