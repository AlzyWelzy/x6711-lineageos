#!/system/bin/sh
# x6711-ota.sh install|boot|done|back : updates without a computer (see OtaRoot.java). Started by init only, as root.
# install = puts the downloaded update beside the running system; boot = counts starts of a new system and goes back to the old one when it does not come up; done = the new system is up; back = the owner wants the old version again
K=${X6711_OTA:-/metadata/x6711}; CTL=${X6711_CTL:-/data/user_de/0/org.x6711.extras/files/ctl}; SUPER=${X6711_SUPER:-/dev/block/by-name/super}
log() { echo "x6711-ota: $1" > /dev/kmsg 2>/dev/null; }
restart() { sync; if [ -n "$X6711_OTA" ]; then echo RESTART; else setprop sys.powerctl reboot,x6711-ota; sleep 60; reboot -f; fi; }
sum() { dd if="$1" bs=512 skip="$2" count="$3" 2>/dev/null | sha256sum | cut -d' ' -f1; }
give() { [ -d "$CTL" ] || return 0; t=$CTL/$1.tmp; rm -rf "$t"; ( set -C; cat > "$t" ) 2>/dev/null || return 0; chown -h "$(stat -c %u:%g "$CTL")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$CTL/$1"; }   # the folder belongs to the app: never write or chown through a link
old_map() { # writes the old map back, both copies, and reads them again
    [ -f $K/old.map ] && read -r a b n was < $K/old.at || return 1
    for x in "$a" "$b" "$n"; do case "$x" in ''|*[!0-9]*) return 1;; esac; done
    [ "$n" -ge 4096 ] && [ "$(stat -c %s $K/old.map)" = "$n" ] && [ $((a % 512 + b % 512 + n % 512)) = 0 ] && [ "$a" -ge 12288 ] && [ "$b" -gt "$a" ] || return 1
    want=$(sha256sum < $K/old.map | cut -d' ' -f1); ok=0
    for x in "$a" "$b"; do dd if=$K/old.map of="$SUPER" bs=512 seek=$((x / 512)) conv=notrunc,fsync 2>/dev/null; [ "$(sum "$SUPER" $((x / 512)) $((n / 512)))" = "$want" ] && ok=$((ok + 1)); done
    [ $ok -ge 1 ]; }
case "$1" in
    install) # the app has put the file there and asked for it; it is checked by its signature
        a=$(pm path org.x6711.extras | sed -n '1s/^package://p'); v=$(sed -n 's|^ro.system.build.fingerprint=.*/x6711\.\([0-9]*\):.*|\1|p' ${X6711_PROP:-/system/build.prop})   # not getprop: while it runs, the phone carries the maker's name
        U=$CTL/update.xup; T=/data/local/x6711-ota.state; slot=$(getprop ro.boot.slot_suffix)
        [ "$slot" = _b ] && [ "$(getprop ro.gsid.image_running)" != 1 ] && [ -n "$a" ] && [ -n "$v" ] && [ -f "$U" ] && [ ! -L "$U" ] || { log "not possible here"; printf 'failed\n0\nAn update is not possible right now. Nothing was changed.\n' | give update.state; exit 1; }
        mkdir -p $K; chmod 700 $K; rm -rf $T; echo "busy
0
Starting" > $T
        rm -f $T.end; ( while :; do [ -f $T.end ] && e=1 || e=; give update.state < $T; [ -n "$e" ] && break; sleep 1; done; rm -f $T $T.end ) &
        CLASSPATH=$a app_process /system/bin --nice-name=x6711-ota org.x6711.extras.OtaRoot install "$SUPER" 1 system_b "$U" "$v" $K $T /system/etc/x6711-ota.der; r=$?; log "install: $r"
        grep -q '^busy' $T && printf 'failed\n0\nThe update stopped. Nothing was changed.\n' > $T; : > $T.end; rm -f "$U"; wait;;
    boot) # early in every start: nothing to do unless a new system is on trial
        [ -f $K/trial ] || exit 0; read -r n < $K/trial; case "$n" in ''|*[!0-9]*) n=0;; esac; n=$((n + 1)); log "new system, start $n"
        if [ $n -le 3 ]; then echo $n > $K/trial.new; sync; mv $K/trial.new $K/trial; sync
            i=0; while [ $i -lt 48 ]; do sleep 10; [ "$(getprop sys.boot_completed)" = 1 ] && exit 0; i=$((i + 1)); done; log "the new system hangs"; restart; exit 0; fi
        rm -f $K/trial; echo failed > $K/result; sync; old_map && { log "the new system did not start: back to the old one"; rm -f $K/old.map $K/old.at; restart; };;
    done) # Android has started completely
        [ -f $K/trial ] && { rm -f $K/trial; echo ok > $K/result; sync; log "the new system is up"; }
        was=; [ -f $K/old.map ] && read -r a b n was < $K/old.at; printf 'result=%s\nback=%s\n' "$(cat $K/result 2>/dev/null)" "$was" | give update.last; rm -f $K/result; exit 0;;
    back) [ -f $K/trial ] && t=1 || t=; rm -f $K/trial; echo back > $K/result; old_map && { rm -f $K/old.map $K/old.at; restart; } || { [ -n "$t" ] && echo 0 > $K/trial; log "no way back"; exit 1; };;
esac
