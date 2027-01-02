#!/system/bin/sh
# x6711-ota.sh install|boot|done|back : updates without a computer (see OtaRoot.java). Started by init only, as root.
# install = puts the downloaded update beside the running system; boot = counts starts of a new system and goes back to the old one when it does not come up; done = the new system is up; back = the owner wants the old version again
K=${X6711_OTA:-/metadata/x6711}; CTL=${X6711_CTL:-/data/user_de/0/org.x6711.extras/files/ctl}; SUPER=${X6711_SUPER:-/dev/block/by-name/super}
log() { echo "x6711-ota: $1" > /dev/kmsg 2>/dev/null; }
restart() { sync; if [ -n "$X6711_OTA" ]; then echo RESTART; else setprop sys.powerctl reboot,x6711-ota; sleep 60; reboot -f; fi; }
sum() { dd if="$1" bs=512 skip="$2" count="$3" 2>/dev/null | sha256sum | cut -d' ' -f1; }
give() { [ -d "$CTL" ] || return 0; t=$CTL/$1.tmp; rm -rf "$t"; ( set -C; cat > "$t" ) 2>/dev/null || return 0; chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/$1"; }   # the folder belongs to the app: never write or chown through a link
geo() { # the places of the map and the saved old one; nonsense = no
    [ -f $K/old.map ] && read -r a b n was < $K/old.at || return 1
    for x in "$a" "$b" "$n"; do case "$x" in ''|*[!0-9]*) return 1;; esac; done
    [ "$n" -ge 4096 ] && [ "$(stat -c %s $K/old.map)" = "$n" ] && [ $((a % 512 + b % 512 + n % 512)) = 0 ] && [ "$a" -ge 12288 ] && [ "$b" -gt "$a" ]; }
ver() { sed -n 's|^ro.system.build.fingerprint=.*/x6711\.\([0-9]*\):.*|\1|p' ${X6711_PROP:-/system/build.prop} 2>/dev/null; }   # not getprop: while it runs, the phone carries the maker's name
prop() { sha256sum < ${X6711_PROP:-/system/build.prop} 2>/dev/null | cut -d' ' -f1; }
old_map() { # writes the old map back, both copies, and reads them again. The first one counts for the start
    geo || return 1; want=$(sha256sum < $K/old.map | cut -d' ' -f1); ok=
    for x in "$a" "$b"; do dd if=$K/old.map of="$SUPER" bs=512 seek=$((x / 512)) conv=notrunc,fsync 2>/dev/null; [ "$(sum "$SUPER" $((x / 512)) $((n / 512)))" = "$want" ] && [ "$x" = "$a" ] && ok=1; done
    [ -n "$ok" ]; }
look() { # which system is in use? new = the one of the last update, old = the one before it, other = somebody else changed it since (a cable): then the old map leads to blocks that were written over, and must never come back.
    # A cable can put another system into the very same blocks, so the map alone says nothing: the version and the first look at the new system count too.
    st=other; geo || return 0; p=$(sum "$SUPER" $((a / 512)) $((n / 512))); q=$(sum "$SUPER" $((b / 512)) $((n / 512))); o=$(sha256sum < $K/old.map | cut -d' ' -f1); w=$(cat $K/new.sum 2>/dev/null); t=$(cat $K/new.ver 2>/dev/null); r=$(ver); [ -n "$r" ] || r=$t
    [ -z "$w" ] && [ -f $K/trial ] && [ "$p" != "$o" ] && { w=$p; t=$r; echo "$p" > $K/new.sum; echo "$r" > $K/new.ver; }   # version 31 and older did not write it down
    [ -n "$w" ] || return 0
    if [ "$p" = "$w" ] || { [ "$q" = "$w" ] && [ "$p" != "$o" ] && [ -f $K/going ]; }; then
        if [ "$r" = "$was" ] && [ "$(cat $K/trial 2>/dev/null)" = 0 ]; then st=new; return 0; fi   # installed, but the phone was not restarted yet
        [ "$r" = "$t" ] || return 0; [ ! -s $K/new.prop ] || [ "$(cat $K/new.prop)" = "$(prop)" ] || return 0
        st=new; [ "$p" != "$w" ] || [ "$q" = "$w" ] || [ -f $K/going ] || dd if="$SUPER" of="$SUPER" bs=512 skip=$((a / 512)) seek=$((b / 512)) count=$((n / 512)) conv=notrunc,fsync 2>/dev/null   # the power went away between the two copies
    elif [ "$p" = "$o" ] || [ "$q" = "$o" ]; then [ -z "$was" ] || [ "${r:-$was}" = "$was" ] || return 0; st=old; [ "$p" = "$q" ] || old_map; fi; }
forget() { rm -f $K/trial $K/old.map $K/old.at $K/new.sum $K/new.ver $K/new.prop; sync; rm -f $K/going; sync; }
undo() { # back to the old system. Without power in the middle, the next start goes on with it
    echo "$1" > $K/going; sync; old_map || return 1; echo "$1" > $K/result; forget; restart; }
last() { was=; [ -f $K/old.map ] && [ ! -f $K/trial ] && read -r a b n was < $K/old.at; printf 'result=%s\nback=%s\n' "$1" "$was" | give update.last; }
case "$1" in boot|done) [ "$(getprop ro.gsid.image_running)" != 1 ] || exit 0;; esac   # another system is only tried out: not our business
case "$1" in
    install) # the app has put the file there and asked for it; it is checked by its signature
        a=$(pm path org.x6711.extras | sed -n '1s/^package://p'); v=$(ver)
        U=$CTL/update.xup; T=/data/local/x6711-ota.state; slot=$(getprop ro.boot.slot_suffix)
        [ "$slot" = _b ] && [ "$(getprop ro.gsid.image_running)" != 1 ] && [ -n "$a" ] && [ -n "$v" ] && [ -f "$U" ] && [ ! -L "$U" ] || { log "not possible here"; printf 'failed\n0\nAn update is not possible right now. Nothing was changed.\n' | give update.state; exit 1; }
        mkdir -p $K; chmod 700 $K; rm -rf $T; echo "busy
0
Starting" > $T
        rm -f $T.end; ( while :; do [ -f $T.end ] && e=1 || e=; give update.state < $T; [ -n "$e" ] && break; sleep 1; done; rm -f $T $T.end ) &
        CLASSPATH=$a app_process /system/bin --nice-name=x6711-ota org.x6711.extras.OtaRoot install "$SUPER" 1 system_b "$U" "$v" $K $T /system/etc/x6711-ota.der; r=$?; log "install: $r"
        grep -q '^busy' $T && printf 'failed\n0\nThe update stopped. Nothing was changed.\n' > $T; : > $T.end; rm -f "$U"; wait; last;;   # a refused update keeps the way back, a started one ends it
    boot) # early in every start: nothing to do unless a new system is on trial or going back was cut off
        if [ -f $K/going ]; then look; g=$(cat $K/going); log "going back was cut off: $st"; case $st in new) undo "${g:-failed}"; log "the old map was not stored";; old) echo "${g:-failed}" > $K/result; forget;; *) forget;; esac; exit 0; fi
        [ -f $K/trial ] || exit 0; look; case $st in other) log "the system was changed by something else"; forget; exit 0;; old) log "the new system was never switched on"; echo failed > $K/result; forget; exit 0;; esac
        read -r n < $K/trial; case "$n" in ''|*[!0-9]*) n=0;; esac; n=$((n + 1)); log "new system, start $n"
        if [ $n -le 3 ]; then echo $n > $K/trial.new; sync; mv $K/trial.new $K/trial; sync
            i=0; while [ $i -lt 48 ]; do sleep 10; [ "$(getprop sys.boot_completed)" = 1 ] && exit 0; i=$((i + 1)); done; log "the new system hangs"; restart; exit 0; fi
        log "the new system did not start: back to the old one"; undo failed || log "the old map was not stored";;
    done) # Android has started completely
        [ "$(cat $K/trial 2>/dev/null)" != 0 ] || exit 0   # only Android started again, not the phone: the new system still waits for its first start
        [ -f $K/old.at ] && { look; case $st in other) log "no way back any more"; forget;; old) [ -s $K/result ] || echo failed > $K/result; forget;; esac; }
        [ -f $K/trial ] && { prop > $K/new.prop; echo ok > $K/result; sync; rm -f $K/trial; sync; log "the new system is up"; }
        last "$(cat $K/result 2>/dev/null)"; rm -f $K/result; exit 0;;
    back) [ "$(getprop ro.gsid.image_running)" != 1 ] || exit 1; look; [ $st = new ] || { log "no way back"; forget; last; exit 1; }
        undo back || { log "the old map was not stored"; exit 1; };;
esac
