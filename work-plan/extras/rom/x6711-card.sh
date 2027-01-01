#!/system/bin/sh
# X6711 Extras: root side of the SD card tools. Started by init for one job, then gone; nothing runs while no job is asked for.
# The request (ctl/cardjob, ctl/cardlist, ctl/cardkey) is untrusted input: only known jobs, checked names and checked folders are used.
# This shell counts with 32 bits: every size goes through stat, expr or awk, never through $(( )). Every rm target uses ${x:?}, which stops the script if x is empty.
R=$X6711_ROOT; CTL=${X6711_CTL:-/data/user_de/0/org.x6711.extras/files/ctl}; CARDS=$R/mnt/media_rw; MEDIA=$R/data/media/0
W=$R/mnt/phh/x6711card; OPEN=$R/data/local/x6711card.open; OUT=; MARGIN=524288   # KiB always left free
JAR=/system/product/priv-app/X6711Extras/X6711Extras.apk
umask 077
tool() { if [ -n "$X6711_TOOL" ]; then $X6711_TOOL "$@"; else [ -n "$APK" ] || { APK=$(pm path --user 0 org.x6711.extras < /dev/null | sed -n '1s/^package://p'); [ -f "$APK" ] || APK=$JAR; }; CLASSPATH=$APK /system/bin/app_process /system/bin org.x6711.extras.CardTool "$@"; fi; }
log() { /system/bin/log -t x6711-card "$*" 2>/dev/null; return 0; }
put() { # name : content on stdin. The folder belongs to the app: never write, chown or relabel through a link that somebody put there
    local t=$CTL/$1.new; rm -rf "${t:?}"; ( set -C; cat > "$t" ) 2>/dev/null || return 0; chown -h "$(stat -c %u:%g "$CTL")" "$t"; chcon -h "$(stat -c %C "$CTL")" "$t" 2>/dev/null; mv -f -T "$t" "$CTL/$1"; }
say() { echo "$*" | put cardprogress; }                 # shown while the job runs
res() { printf '%s\n' "$1" >> $W/result; log "${1%%	*}"; }
finish_job() { sync; { echo "id=$ID"; cat $W/result 2>/dev/null; } | put cardresult; rm -rf "${W:?}"; }
val() { sed -n "s/^$1=//p" $W/cardjob | head -n 1; }
kib() { expr \( "${1:-0}" + 1023 \) / 1024 || :; }
freek() { stat -f -c '%a %S' "$1" | awk '{printf "%.0f\n", $1 * $2 / 1024}'; }
big() { [ "$FS" = vfat ] && expr "$1" \>= 4194000 > /dev/null; }                   # KiB: more than one file on a FAT32 card can hold
BIG="this card uses the old FAT32 format, which cannot hold a file over 4 GB"; GONE="the card was taken out"
fits() { [ -n "$2" ] && expr "$(freek "$1")" \> "$2" + $MARGIN > /dev/null; }        # folder, KiB
cold() { ( set -o pipefail; dd if="$1" bs=1M iflag=direct 2>/dev/null | sha256sum | cut -d' ' -f1 ); }   # reads the card itself, not the phone's memory
okpkg() { case "$1" in ''|*[!A-Za-z0-9._]*|.*|*.|*..*|[0-9]*) return 1;; *.*) [ ${#1} -lt 200 ];; *) return 1;; esac; }
okdate() { case "$1" in [0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]-[0-9][0-9][0-9][0-9][0-9][0-9]) ;; *) return 1;; esac; }
step() { [ -z "$X6711_DIE" ] || { local n=$(($(cat "$X6711_DIE") - 1)); echo $n > "$X6711_DIE"; [ $n -gt 0 ] || kill -9 0; }; }   # only the offline test sets this: a crash at the n-th step

# ---------- app data: put new content in place and keep the old one ----------
# .x6711new = unpacked copy from the card, .x6711mid = current data on its way out, .x6711in = new data on its way in, .x6711old = previous data, kept,
# .x6711del = previous data after "Keep", being deleted. .x6711-late-* = what the app wrote in the middle of an exchange: it always ends up beside the old data
items() { find "$1" -mindepth 1 -maxdepth 1 ! -name '.x6711*' ${2:+! -name cache ! -name code_cache ! -name lib} -print0; }
into() { while IFS= read -r -d '' e; do step; if [ -e "$1/${e##*/}" ] || [ -L "$1/${e##*/}" ]; then mv -T "$1/${e##*/}" "$2/.x6711-late-$(date +%s)-${e##*/}" || return 1; fi; mv "$e" "$1/" || return 1; done; }   # folder, place for what is in the way
outof() { while IFS= read -r -d '' e; do step; mv "$e" "$1/" || return 1; done; }
settle() { # finishes or takes back an interrupted exchange inside one folder
    local d=$1; [ -d "$d" ] && [ ! -L "$d" ] || return 0
    if [ -d "$d/.x6711in" ]; then items "$d/.x6711in" | into "$d" "$d/.x6711mid" && find "$d/.x6711in" -mindepth 1 -maxdepth 1 -name '.x6711*' -print0 | outof "$d/.x6711mid" || return 1; step; rmdir "$d/.x6711in" || return 1; fi
    [ -d "$d/.x6711mid" ] || return 0; step
    if [ -d "$d/.x6711new" ]; then items "$d/.x6711mid" | into "$d" "$d/.x6711new" && step && rmdir "$d/.x6711mid"; else mv -T "$d/.x6711mid" "$d/.x6711old"; fi
}
swap() { # .x6711new goes in, the current data goes to .x6711old
    [ ! -L "$1/.x6711new" ] && [ ! -e "$1/.x6711old" ] && [ ! -L "$1/.x6711old" ] || return 1
    step; mkdir "$1/.x6711mid" && { items "$1" 1 | outof "$1/.x6711mid"; } && step && mv -T "$1/.x6711new" "$1/.x6711in" && settle "$1"
}
# The list $OPEN names the folders of one restore or undo. GO in it means: everything is ready, finish it in ALL folders. Without GO: take it back in all.
recover_all() {
    [ -f $OPEN ] || return 0; [ -d $MEDIA/Android ] || return 1   # before the first unlock the folders cannot be seen: keep the list
    local d m=back r=0; ! grep -qx UNDO $OPEN || m=undo; ! grep -qx GO $OPEN || m=go
    while IFS= read -r d <&4; do case "$d" in *..*) continue;; "$R"/data/*) ;; *) continue;; esac; settle "$d" || { r=1; continue; }; [ -d "$d/.x6711new" ] || continue; step
        case $m in go) swap "$d" || r=1;; undo) mv -T "$d/.x6711new" "$d/.x6711old" || r=1;; back) rm -rf "${d:?}/.x6711new";; esac; done 4< $OPEN
    [ $r = 0 ] && sync && step && rm -f "${OPEN:?}"; }
repair() { # after a power loss or a stop: the app may be running again already, and must not see its files change
    local d; [ -f $OPEN ] || return 0; [ ! -d $MEDIA/Android ] || while IFS= read -r d <&4; do case "$d" in "$R"/data/user/0/*) ! okpkg "${d##*/}" || [ ! -d "$d" ] || halt "${d##*/}" "$(stat -c %u "$d")";; esac; done 4< $OPEN; recover_all; }
begin() { # the folders : writes the list before anything is changed. An exchange of another app that could not be finished must never share a list with this one: its GO would count for both
    [ ! -f $OPEN ] || repair || return 1; printf '%s\n' "$@" > $OPEN.new && [ "$(wc -l < $OPEN.new)" -eq $# ] && fsync $OPEN.new && mv -f -T $OPEN.new $OPEN && sync; }
NOLIST="an earlier restore is not finished yet, or the phone is full. Nothing was changed"
go() { sync; step; echo GO >> $OPEN && grep -qx GO $OPEN || { recover_all; return 2; }; fsync $OPEN; step; recover_all; }
notgone() { [ $1 = 2 ] && echo "the phone is full, nothing was changed" || echo "stopped half-way, it will be finished at the next start"; }

appdirs() { # sets CE DE EXT OBB MED for a package
    CE=$R/data/user/0/$1 DE=$R/data/user_de/0/$1 EXT=$MEDIA/Android/data/$1 OBB=$MEDIA/Android/obb/$1 MED=$MEDIA/Android/media/$1; }
dirof() { case "$1" in ce) echo "$CE";; de) echo "$DE";; ext) echo "$EXT";; obb) echo "$OBB";; media) echo "$MED";; esac; }
third() { pm list packages -3 --user 0 < /dev/null | grep -qxF "package:$1"; }
vcode() { pm list packages --user 0 --show-versioncode "$1" < /dev/null | sed -n "s/^package:$1 versionCode://p" | head -n 1; }
halt() { i=0; while [ $i -lt 5 ]; do am stop-app --user 0 "$1" < /dev/null > /dev/null 2>&1; pgrep -u "$2" > /dev/null || return 0; sleep 1; i=$((i + 1)); done; return 1; }
pack() { # folder: everything except caches, sockets and pipes (tar cannot store a socket)
    cd "$1" && { find . -mindepth 1 \( -path ./cache -o -path ./code_cache -o -path ./lib -o -path './.x6711*' \) -prune -o ! -type s ! -type p -print0 | tar -c --numeric-owner --null --no-recursion -T -; } 2> $W/tarerr; }
moving() { # package, after pack failed on media of a running app: fine when the app only removed files meanwhile. Anything else counts as a failure: after "short read" tar stops, and everything behind that file would be missing
    [ -s $W/tarerr ] && ! grep -vE '^(tar|find): (.*No such file or directory|had errors)$' $W/tarerr > /dev/null; }

# ---------- 1. apps with their data ----------
seal() { # package date part folder-to-write : data on stdin
    s=$(tool seal $W/key "app|$1|$2|$3" "$4/$3.x67" 2>> $W/err) || return 1; set -- "$1" "$2" "$3" "$4" $s
    [ -n "$7" ] && [ "$(cold "$4/$3.x67")" = "$7" ] || return 1; [ $3 = meta ] || echo "part $3 $5 $6" >> $W/meta; }
backup_one() { # package
    local p=$1 n T uid u a try part d need m; appdirs $p; third $p || { res "fail	$p	not an app you installed"; return; }
    a=$(pm path --user 0 $p < /dev/null | sed -n 's/^package://p' | head -n 1); case "$a" in /mnt/expand/*) res "fail	$p	this app is on the SD card, move it back to the phone first"; return;; esac
    [ -d "$CE" ] && [ -d "$DE" ] || { res "fail	$p	no data folder"; return; }
    uid=$(stat -c %u "$CE"); a=$(pm path --user 0 $p < /dev/null | sed -n 's/^package://p'); [ -n "$a" ] || { res "fail	$p	app file not found"; return; }
    set --; for d in "$CE" "$DE" "$EXT" "$OBB" "$MED"; do [ -d "$d" ] && set -- "$@" "$d"; done
    need=$( { du -sk "$@"; echo "$a" | while IFS= read -r u; do du -k "$R$u"; done; } 2>/dev/null | awk '{s += $1} END {printf "%.0f\n", s}'); fits "$CARD" "$need" || { res "fail	$p	not enough space on the card"; return; }
    if [ "$FS" = vfat ]; then for d in "$@"; do u=$(du -sk "$d" | awk '{print $1}'); for part in cache code_cache .x6711old; do [ ! -d "$d/$part" ] || u=$(expr $u - "$(du -sk "$d/$part" | awk '{print $1}')"); done; ! big "$u" || { res "fail	$p	$BIG"; return; }; done; fi
    mount_ok || { res "fail	$p	$GONE"; return; }
    mkdir -p "$CARD/X6711/AppBackup/$p" || { res "fail	$p	cannot write to the card"; return; }; rm -rf "${CARD:?}/X6711/AppBackup/${p:?}/"*.part
    for try in 1 2 3; do late=
        n=$(date +%Y%m%d-%H%M%S); T=$CARD/X6711/AppBackup/$p/$n.part; mkdir "$T" || break
        { echo "pkg=$p"; echo "date=$n"; echo "version=$(vcode $p)"; echo "cert=$CERT"; echo "kib=$need"; ! pm list packages -i $p < /dev/null | grep -qxE "package:$p +installer=com\.android\.vending" || echo "play=1"; } > $W/meta
        ok=2; halt $p $uid || { rm -rf "${T:?}"; continue; }
        set -o pipefail; ok=1
        for part in ce de ext; do d=$(dirof $part); [ -d "$d" ] && [ ! -L "$d" ] || continue; ( pack "$d" ) | seal $p $n $part "$T" || { ok=0; break; }; done
        [ $ok = 0 ] || [ -z "$(pgrep -u $uid)" ] || { ok=2; log "$p ran during the copy, try $try"; rm -rf "${T:?}"; set +o pipefail; continue; }   # it may have changed its files
        # Media can take an hour and its files are only added, so here the app may run: a message must not throw the whole copy away
        [ $ok = 0 ] || { late=1; for part in obb media; do d=$(dirof $part); [ -d "$d" ] && [ ! -L "$d" ] || continue; ok=0; for m in 1 2 3; do rm -f "$T/$part.x67"; sed -i "/^part $part /d" $W/meta; ( pack "$d" || moving ) | seal $p $n $part "$T" && { ok=1; break; }; mount_ok && grep -q 'short read' $W/tarerr || break; log "$p changed a media file during the copy, try $m"; done; [ $ok = 1 ] || break; done; }
        [ $ok = 0 ] || { u=$(echo "$a" | head -n 1); ( cd "$R${u%/*}" && tar -c --numeric-owner $(ls | grep -E '^[A-Za-z0-9._-]+\.apk$') ) | seal $p $n apk "$T" || ok=0; }
        [ $ok = 0 ] || { seal $p $n meta "$T" < $W/meta || ok=0; }
        set +o pipefail
        if [ $ok = 1 ] && fsync "$T"/*.x67 && mv -T "$T" "${T%.part}" && sync; then
            res "ok	$p	$n"; ls -1 "$CARD/X6711/AppBackup/$p" | sort -r | while IFS= read -r d; do okdate "$d" && [ -f "$CARD/X6711/AppBackup/$p/$d/meta.x67" ] && echo "$d"; done | grep -vxF "$n" | tail -n +3 | while IFS= read -r d; do rm -rf "${CARD:?}/X6711/AppBackup/${p:?}/${d:?}"; done   # keeps this one and the two newest others, also when the clock of the phone was wrong
            return; fi
        leaving; rm -rf "${T:?}"; [ -z "$late" ] && mount_ok && [ -n "$(pgrep -u $uid)" ] || break   # the app was not in the way: a second try would fail as well
    done
    mount_ok || { res "fail	$p	$GONE"; return; }
    res "fail	$p	$([ "$ok" = 2 ] && echo 'the app kept starting itself' || echo 'could not be copied')"
}
unpack() { # part folder : into a new root-only folder, nothing visible to the app yet
    [ ! -e "$2/.x6711new" ] && [ ! -L "$2/.x6711new" ] && mkdir "$2/.x6711new" || return 1
    ( set -o pipefail; tool open $W/key "app|$P|$N|$1" "$B/$1.x67" 2>> $W/err | tar -x -v -o -C "$2/.x6711new" 2>> $W/err > $W/names ); }
restore_one() { # package date
    P=$1 N=$2 B=$CARD/X6711/AppBackup/$1/$2; local d part uid gid lab v kb c; appdirs $P
    ( set -o pipefail; tool open $W/key "app|$P|$N|meta" "$B/meta.x67" 2>> $W/err | head -c 65536 > $W/meta ) && grep -qx "pkg=$P" $W/meta && grep -qx "date=$N" $W/meta || { res "fail	$P	the backup is damaged or the password is different"; return; }
    v=$(sed -n 's/^version=\([0-9]*\)$/\1/p' $W/meta | head -n 1); kb=$(awk '$1 == "part" {s += $4} END {printf "%.0f\n", s / 1024 * 1.1}' $W/meta); fits "$R/data" "$kb" || { res "fail	$P	not enough space on the phone"; return; }
    if [ -z "$(pm path --user 0 $P < /dev/null)" ]; then install_apk || { res "fail	$P	the app could not be installed"; return; }
    else third $P || { res "fail	$P	not an app you installed"; return; }
        c=$(sed -n 's/^cert=//p' $W/meta | head -n 1); if [ -n "$c" ]; then case ",$CERT," in *",$c,"*) ;; *) res "fail	$P	the app on the phone has the same name but another maker than the one in the backup"; return;; esac; fi   # otherwise a copycat would get the data
        case "$(pm path --user 0 $P < /dev/null | head -n 1)" in package:/mnt/expand/*) res "fail	$P	this app is on the SD card, move it back to the phone first"; return;; esac; [ -n "$v" ] && expr "$(vcode $P)" \>= "$v" > /dev/null || { res "fail	$P	the backup is from a newer version, update the app first"; return; }; fi
    [ -d "$CE" ] && [ -d "$DE" ] || { res "fail	$P	no data folder"; return; }
    uid=$(stat -c %u "$CE"); [ "$uid" -ge ${X6711_MINUID:-10000} ] || { res "fail	$P	not an app you installed"; return; }
    ! half_kept || drop_old || { res "fail	$P	the old data of the last restore could not be removed"; return; }
    for d in "$CE" "$DE" "$EXT"; do if [ -e "$d/.x6711old" ] || [ -L "$d/.x6711old" ]; then res "fail	$P	first choose Keep or Undo for the last restore of this app"; return; fi; done
    halt $P $uid || { res "fail	$P	the app cannot be stopped"; return; }
    begin "$CE" "$DE" "$EXT" || { res "fail	$P	$NOLIST"; return; }
    for part in ce de ext; do
        grep -q "^part $part " $W/meta || continue; d=$(dirof $part)
        if [ $part = ext ] && [ ! -d "$d" ]; then mkdir "$d" && chown $uid:1078 "$d" && chmod 2770 "$d" && chcon "$(stat -c %C "${d%/*}")" "$d" || { recover_all; res "fail	$P	could not create a folder"; return; }; fi
        gid=$(stat -c %g "$d"); lab=$(stat -c %C "$d")
        unpack $part "$d" && chown -hR "$uid:$gid" "$d/.x6711new" && chcon -hR "$lab" "$d/.x6711new" || { recover_all; res "fail	$P	the backup could not be read, nothing was changed"; return; }
    done
    halt $P $uid || { recover_all; res "fail	$P	the app cannot be stopped"; return; }
    go || { res "fail	$P	$(notgone $?)"; return; }; halt $P $uid   # a message may have started it in between
    for part in obb media; do ! grep -q "^part $part " $W/meta || merge $part || res "note	$P	some media files were not restored"; done
    res "ok	$P	$N"
}
merge() { # adds files that are missing, never replaces one
    local d bad x; d=$(dirof $1); [ -d "$d" ] || { mkdir "$d" && chown "$(stat -c %u:%g "${d%/*}")" "$d" && chcon "$(stat -c %C "${d%/*}")" "$d" && chmod 2775 "$d"; } || return 1
    rm -rf "${d:?}/.x6711new"; unpack $1 "$d" || { bad=1; x=$(tail -n 1 $W/names 2>/dev/null); [ -n "$x" ] && [ -e "$d/.x6711new/$x" ] && { [ -d "$d/.x6711new/$x" ] || rm -f "$d/.x6711new/$x"; } || { rm -rf "${d:?}/.x6711new"; return 1; }; }   # a damaged end: the whole files before it still come back, the last one is cut off
    chown -hR "$(stat -c %u:%g "$d")" "$d/.x6711new"; chcon -hR "$(stat -c %C "$d")" "$d/.x6711new"
    ( cd "$d/.x6711new" && find . -type d -print0 | while IFS= read -r -d '' e; do [ -d "../$e" ] || { mkdir "../$e"; chown "$(stat -c %u:%g .)" "../$e"; chcon "$(stat -c %C .)" "../$e"; chmod 2775 "../$e"; }; done; find . -type f -print0 | while IFS= read -r -d '' e; do [ -e "../$e" ] || { chmod 664 "$e"; mv -n "$e" "../$e"; }; done )
    rm -rf "${d:?}/.x6711new"; [ -z "$bad" ]; }
install_apk() {
    local t=$R/data/local/tmp/x6711apk s f i=; rm -rf "${t:?}"; mkdir "$t" || return 1; ! grep -qx "play=1" $W/meta || [ -z "$(pm path --user 0 com.android.vending < /dev/null)" ] || i="-i com.android.vending"   # came from the Play Store: it goes on updating the app
    ( set -o pipefail; tool open $W/key "app|$P|$N|apk" "$B/apk.x67" 2>> $W/err | tar -x -o -C "$t" ) || { rm -rf "${t:?}"; return 1; }
    s=$(pm install-create -r -f --user 0 $i < /dev/null | sed -n 's/.*\[\([0-9]*\)\].*/\1/p'); [ -n "$s" ] || { rm -rf "${t:?}"; return 1; }
    # through a pipe: SELinux does not let the system read a file of /data/local/tmp, only what we send
    for f in "$t"/*.apk; do cat "$f" | pm install-write -S "$(stat -c %s "$f")" "$s" "${f##*/}" - | grep -q Success || { pm install-abandon "$s" < /dev/null > /dev/null; rm -rf "${t:?}"; return 1; }; done
    pm install-commit "$s" < /dev/null | grep -q Success; f=$?; rm -rf "${t:?}"; return $f; }
half_kept() { [ -d "$CE/.x6711del" ] || [ -d "$DE/.x6711del" ] || [ -d "$EXT/.x6711del" ]; }
drop_old() { # "Keep". First all get another name, then they are deleted: a half deleted copy must never be offered as the old data
    local d; for d in "$CE" "$DE" "$EXT"; do step; [ ! -d "$d/.x6711old" ] || [ -L "$d/.x6711old" ] || mv -T "$d/.x6711old" "$d/.x6711del" || return 1; done; sync
    for d in "$CE" "$DE" "$EXT"; do step; [ -L "$d" ] || rm -rf "${d:?}/.x6711del" || return 1; done; }
each_old() { # undo = previous data back (the restored data becomes the kept one), keep = free the space of the previous data
    local d n=0; appdirs $1
    if half_kept; then drop_old && [ $2 = keep ] && res "ok	$1	kept" || res "fail	$1	nothing to do"; return; fi   # "Keep" was chosen before and cut off
    for d in "$CE" "$DE" "$EXT"; do [ ! -d "$d/.x6711old" ] || [ -L "$d/.x6711old" ] || n=1; done; [ $n = 1 ] || { res "fail	$1	nothing to do"; return; }
    if [ $2 = keep ]; then drop_old && res "ok	$1	kept" || res "fail	$1	the old data could not be removed"; return; fi
    halt $1 "$(stat -c %u "$CE")" || { res "fail	$1	the app cannot be stopped"; return; }
    begin "$CE" "$DE" "$EXT" UNDO || { res "fail	$1	$NOLIST"; return; }
    for d in "$CE" "$DE" "$EXT"; do step; [ ! -d "$d/.x6711old" ] || mv -T "$d/.x6711old" "$d/.x6711new" || { recover_all; res "fail	$1	could not be undone"; return; }; done
    go || { res "fail	$1	$(notgone $?)"; return; }; halt $1 "$(stat -c %u "$CE")"; res "ok	$1	undone"; }

# ---------- 2. old photos, videos and recordings to the card ----------
# Copies and proves the copy. It never deletes: the app removes the phone's file afterwards, and only for lines that say "ok".
okmedia() { case "$1" in DCIM/?*|Movies/?*|Pictures/?*|Recordings/?*|Music/?*|Download/?*|Documents/?*) ;; *) return 1;; esac; case "/$1/" in *//*|*/.*) return 1;; esac; case "$1" in *[[:cntrl:]]*) return 1;; esac; }
# Eject kills every process that has a file of the card open. So only a child ( ... ) opens one: this shell lives on and tells the app. It must not start the next file then, or the card could not be ejected
leaving() { [ "$(sm list-volumes public < /dev/null | awk -v u="${CARD##*/}" '$3 == u {print $2; exit}')" != mounted ] && OUT=1; }
move_one() {
    local f=$1 s=$MEDIA/$1 z m h t T b x i; okmedia "$f" && [ -f "$s" ] && [ ! -L "$s" ] && [ "$(realpath "$s")" = "$(realpath "$MEDIA")/$f" ] || { res "fail	$(printf %s "$f" | tr -d '[:cntrl:]')	not a photo, video or document"; return; }
    z=$(stat -c %s "$s") m=$(stat -c %Y "$s"); [ "$m" -lt "$(expr "$(date +%s)" - 120)" ] || { res "fail	$f	still in use"; return; }
    ! big "$(kib $z)" || { res "fail	$f	$BIG"; return; }; fits "$CARD" "$(kib $z)" || { res "fail	$f	not enough space on the card"; return; }
    h=$(sha256sum < "$s" | cut -d' ' -f1); t="Moved from phone/$(printf %s "$f" | tr ':*?"<>|\\' '________')"; x=${t##*/}; case "$x" in *.*) x=.${x##*.}; b=${t%.*};; *) x= b=$t;; esac; i=1
    while [ -e "$CARD/$t" ] && [ "$(cold "$CARD/$t")" != "$h" ]; do t="$b ($i)$x"; i=$((i + 1)); done; T=$CARD/$t
    mount_ok || { res "fail	$f	$GONE"; return; }
    if [ ! -e "$T" ]; then mkdir -p "${T%/*}" && ( cat "$s" > "$T.x6711part" ) && fsync "$T.x6711part" && [ "$(cold "$T.x6711part")" = "$h" ] && touch -m -r "$s" "$T.x6711part" && mv -n -T "$T.x6711part" "$T" && [ ! -e "$T.x6711part" ] || { rm -f "${T:?}.x6711part"; if leaving; then res "fail	$f	$GONE"; else res "fail	$f	the card did not return the same data"; fi; return; }; fi
    [ "$(stat -c %s "$s")" = "$z" ] && [ "$(stat -c %Y "$s")" = "$m" ] || { res "fail	$f	changed during the copy"; return; }
    printf '%s\t%s\t%s\t%s\t%s\n' "$h" "$z" "$m" "$f" "$t" >> "$CARD/Moved from phone/moved.tsv"; res "ok	$z	$m	$h	$f	$t"
}

check_one() { # "sha256 id": is this locked file really on the card? Asked before the app offers to remove an original.
    local h=${1%% *} f=${1#* }; case "$h$f" in *[!0-9a-f]*) h=;; esac; [ ${#h} = 64 ] && [ ${#f} = 32 ] || { res "fail	-	bad name"; return; }
    [ "$(cold "$CARD/X6711/Locked/$f.x67")" = "$h" ] && res "ok	$f" || res "fail	$f	the card did not return the same data"; }

# ---------- 3. card test ----------
vol() { sm list-volumes public < /dev/null | awk -v u="${CARD##*/}" '$3 == u {print $1; exit}'; }
hexbyte() { printf %s "$1" | cut -c $(($2 * 2 + 1))-$(($2 * 2 + 2)); }
rating() { # SD status register: what the card promises
    local s=$1 v; [ ${#s} -eq 128 ] || return; case "$(hexbyte $s 8)" in 01) v=2;; 02) v=4;; 03) v=6;; 04) v=10;; *) v=0;; esac
    case "$(hexbyte $s 14)" in 1?) v=10;; 3?) v=30;; esac; i=$(printf %d "0x$(hexbyte $s 15)"); [ $i -gt $v ] && [ $i -le 90 ] && v=$i
    case "$(hexbyte $s 21)" in ?1) i=1;; ?2) i=2;; *) i=0;; esac; res "rated	$v	$i"; }   # guaranteed MB/s, app class A1/A2
speed() {
    local v d f a b k; v=$(vol); d=${v#public:}; [ -n "$v" ] || { res "fail	card	not found"; return; }
    s=/sys/dev/block/${d%,*}:0/device; [ -z "$X6711_ROOT" ] || s=$R/sysdev; [ "$(cat $s/type 2>/dev/null)" = SD ] && { rating "$(cat $s/ssr)"; res "made	$(cat $s/date)"; }
    if [ "$(getprop ro.gsid.image_running 2>/dev/null)" = 1 ] || [ -e $R/metadata/gsi/dsu/booted ]; then res "test	1"; fi   # a temporary test system: its keys are erased with every new version, the page warns about it
    fits "$CARD" 131072 || { res "fail	card	not enough free space for the test"; return; }; mkdir -p "$CARD/X6711"; f=$CARD/X6711/speedtest.tmp; rm -f "${f:?}"
    say "Writing"; a=$(date +%s%N); dd if=/dev/zero of="$f" bs=1M count=128 oflag=direct conv=fsync 2>/dev/null || { rm -f "${f:?}"; res "fail	card	writing failed"; return; }; b=$(date +%s%N); res "write	$(expr 134217728000 / \( \( $b - $a \) / 1000 + 1 \) / 1000 )"
    say "Reading"; a=$(date +%s%N); dd if="$f" of=/dev/null bs=1M iflag=direct 2>/dev/null; b=$(date +%s%N); res "read	$(expr 134217728000 / \( \( $b - $a \) / 1000 + 1 \) / 1000 )"
    say "Small files"; k=$(tool iops "${X6711_DEV:-/dev/block/vold/$v}" "$f" 2>> $W/err) && res "iops	$k"; rm -f "${f:?}"
    k=$(dmesg 2>/dev/null | grep -ciE 'mmcblk0.*(error|timeout)|exfat.*error'); res "errors	${k:-0}"; }
take() { # takes the card away from Android. Sets v and b
    v=$(vol); [ -n "$v" ] || { res "fail	card	not found"; return 1; }; b=${X6711_DEV:-/dev/block/vold/$v}
    say "Disconnecting the card"; sm unmount $v < /dev/null; [ "$(sm list-volumes public < /dev/null | awk -v v=$v '$1 == v {print $2}')" = unmounted ] || { sm mount $v < /dev/null; res "fail	card	in use, close other apps and try again"; return 1; }; }
left() { [ -f $UNDO ] && res "undo	1" || res "undo	0"; }   # tells the app whether something still has to be put back on this card
mend() { # after a test that was cut off (power loss): the card is given back whatever happens. The list is removed by the tool, and only when all is done
    local v b k; [ -f $UNDO ] || { res "ok	0"; left; return; }; take || { left; return; }
    say "Putting the old content back"; k=$(tool undo $b $UNDO 2>> $W/err) && res "ok	${k#undone=}" || res "fail	card	$(tail -n 1 $W/err | tr -d '[:cntrl:]')"; left; sm mount $v < /dev/null; }
probe() { # the card is taken away from Android for a minute, and given back whatever happens
    local v b r; take || { left; return; }
    if [ -f $UNDO ] && ! tool undo $b $UNDO 2> $W/uerr; then r=$(tail -n 1 $W/uerr | tr -d '[:cntrl:]'); case "$r" in *"bad undo file"|*"this is another card") mv -f $UNDO $UNDO.other;;   # of no use for this card
        *) res "fail	card	the old content of the last test could not be put back, so no new test was started: $r"; left; sm mount $v < /dev/null; return;; esac; fi
    say "Testing the size"; r=$(tool probe $b $UNDO ${X6711_FLUSH-/system/bin/blockdev --flushbufs $b} 2>> $W/err) && res "probe	$r" || res "fail	card	the test could not run: $(tail -n 1 $W/err | tr -d '[:cntrl:]')"
    left; sm mount $v < /dev/null; }

# ---------- 4. room for apps on the card ----------
# Android's own "adoptable storage": the part for apps is encrypted and belongs to this phone only. The settings pages of Android offer it for a whole card only.
joined() { sm list-volumes private < /dev/null | awk '$1 ~ /^private:179,/ && $2 == "mounted" && $3 ~ /^[0-9a-fA-F-]+$/ {print $3; exit}'; }
join() { # percent-for-files (0 = everything for apps) ERASE name-of-the-card . Erases the card.
    local r w n d v i u; set -f; set -- $1; set +f; r=$1 w=$2 n=$3; case "$r" in 0|25|50|75) ;; *) res "fail	card	bad choice"; return;; esac
    [ "$w" = ERASE ] && [ "$n" = "${CARD##*/}" ] || { res "fail	card	not confirmed, nothing was erased"; return; }
    v=$(vol); d=$(sm list-disks < /dev/null | grep -x "disk:179,[0-9]*"); case "$v" in public:179,*) ;; *) res "fail	card	this is not an SD card, nothing was erased"; return;; esac
    [ "$(echo "$d" | wc -l)" = 1 ] && [ -n "$d" ] || { res "fail	card	not found, nothing was erased"; return; }; [ -z "$(sm list-volumes private < /dev/null | grep '^private:179,')" ] || { res "fail	card	this card already has room for apps"; return; }
    [ ! -f $UNDO ] || mv -f $UNDO $UNDO.other     # a test that was interrupted earlier has nothing left to put back
    say "Erasing and preparing the card"; if [ $r = 0 ]; then sm partition $d private < /dev/null 2>> $W/err; else sm partition $d mixed $r < /dev/null 2>> $W/err; fi   # sm says nothing when it fails, so look at the result
    i=0; while u=$(joined); [ -z "$u" ] && [ $i -lt 60 ]; do sleep ${X6711_WAIT:-2}; i=$((i + 1)); done; [ -n "$u" ] || { res "fail	card	the card was erased but could not be prepared, open Storage and format it"; return; }
    if [ $r != 0 ]; then i=0; while [ -z "$(sm list-volumes public < /dev/null | awk '$1 ~ /^public:179,/ && $2 == "mounted"')" ] && [ $i -lt 30 ]; do sleep ${X6711_WAIT:-2}; i=$((i + 1)); done; fi
    res "ok	$r	$u"; }
move_app() { # package card|phone . Android copies the app and its data, checks it, and removes the old copy itself.
    local p=${1%% *} to=${1#* } u o a; okpkg "$p" || { res "fail	-	bad name"; return; }; third $p || { res "fail	$p	not an app you installed"; return; }
    u=$(joined); [ -n "$u" ] || { res "fail	$p	the card has no room for apps"; return; }; case "$to" in card) ;; phone) ;; *) res "fail	-	bad name"; return;; esac
    appdirs $p; for a in "$CE" "$DE" "$EXT"; do if [ -e "$a/.x6711old" ]; then res "fail	$p	first choose Keep or Undo for the last restore of this app"; return; fi; done
    a=$(pm path --user 0 $p < /dev/null | head -n 1); case "$to $a" in "card package:/mnt/expand/$u/"*|"phone package:/data/"*) res "ok	$p	$to"; return;; esac
    if [ $to = card ]; then o=$(pm move-package $p "$u" < /dev/null 2>&1); else o=$(pm move-package $p internal < /dev/null 2>&1); fi
    a=$(pm path --user 0 $p < /dev/null | head -n 1); case "$to $a" in "card package:/mnt/expand/$u/"*|"phone package:/data/"*) res "ok	$p	$to"; return;; esac
    case "$o" in *"[-1]"*) o="not enough free space";; *"[-8]"*) o="this app manages the phone and cannot be moved";; *) o="Android did not move it, it is still where it was. Is there enough free space?";; esac; res "fail	$p	$o"; }

mount_ok() { # sets FS. OUT = the card is being ejected. Only a mounted microSD card (block major 179): never a USB stick, never a left-over empty folder, which would fill the memory
    [ -z "$OUT" ] && [ -d "$CARD" ] && [ ! -L "$CARD" ] || return 1
    if [ -n "$X6711_ROOT" ]; then FS=${X6711_FS:-exfat}; else FS=$(awk -v c="$CARD" '$2 == c && $1 ~ /^\/dev\/block\/vold\/public:179,/ {print $3; exit}' /proc/mounts); fi; [ -n "$FS" ]; }
no_links() { case "$FS" in vfat|exfat) return 0;; esac; [ -z "$(find "$CARD/X6711" "$CARD/Moved from phone" -type l 2>/dev/null | head -n 1)" ]; }   # a card made on a computer (ext4) could lead root out of the card
unmerged() { local d; for d in $MEDIA/Android/obb/* $MEDIA/Android/media/*; do [ ! -d "$d/.x6711new" ] || [ -L "$d" ] || rm -rf "${d:?}/.x6711new"; done; }   # media unpacked by a restore that was cut off: the card still has all of it
litter() { rm -rf "${CARD:?}"/X6711/AppBackup/*/*.part "$R/data/local/tmp/x6711apk"; rm -f "${CARD:?}/X6711/speedtest.tmp"; [ ! -d "$CARD/Moved from phone" ] || find "$CARD/Moved from phone" -type f -name '*.x6711part' -exec rm -f {} +; }   # left over from a stopped job
job() {
    rm -rf "${W:?}"; mkdir -p $W || exit 1
    for f in cardjob cardlist cardkey; do [ -f "$CTL/$f" ] && [ ! -L "$CTL/$f" ] && cat "$CTL/$f" > $W/$f; rm -f "${CTL:?}/${f:?}"; done; [ ! -f $W/cardkey ] || mv $W/cardkey $W/key; [ -f $W/cardlist ] || : > $W/cardlist
    ID=$(val id); case "$ID" in ''|*[!0-9]*) rm -rf "${W:?}"; exit 1;; esac; OP=$(val op); c=$(val card); : > $W/result
    [ ! -f $OPEN ] || [ -n "$X6711_ROOT" ] || [ ! -d $MEDIA/Android ] || { stop x6711-cardfix; sleep 1; }   # only one of us may finish an interrupted restore
    repair || case "$OP" in backup|restore|undo|keep|apps) res "fail	-	an earlier restore could not be finished"; finish_job; exit 0;; esac   # the other jobs have nothing to do with apps
    unmerged
    case "$c" in ''|*[!A-Za-z0-9-]*) res "fail	card	No SD card found"; finish_job; exit 0;; esac; CARD=$CARDS/$c; UNDO=$R/data/local/x6711probe-$c.undo   # one list per card, so a second card never pushes the first one aside
    case "$OP" in apps|undo|keep) ;; *) mount_ok || { res "fail	card	No SD card found"; finish_job; exit 0; }   # those three need no card, or one that is used for apps only
        no_links || { res "fail	card	this card holds links that lead somewhere else, so it is not used"; finish_job; exit 0; }; litter;; esac
    n=$(wc -l < $W/cardlist); j=0
    case "$OP" in
        backup|restore|undo|keep|move|check|apps) while IFS= read -r l <&3; do j=$((j + 1)); say "$j/$n ${l##*/}"
            x=${l%% *}; case $OP in backup|restore|move) mount_ok || { [ $OP != move ] || x=$(printf %s "$l" | tr -d '[:cntrl:]'); res "fail	$x	$GONE"; continue; };; esac
            case $OP in
                move) move_one "$l";;
                check) check_one "$l";;
                apps) move_app "$l";;
                backup) p=${l%% *}; CERT=${l#* }; case "$CERT" in *[!0-9a-f]*) CERT=;; esac; if okpkg "$p"; then backup_one "$p"; else res "fail	-	bad name"; fi;;
                restore) p=${l%% *}; d=${l#* }; CERT=${d#* }; d=${d%% *}; case "$CERT" in *[!0-9a-f,]*) CERT=;; esac; if okpkg "$p" && okdate "$d"; then restore_one "$p" "$d"; else res "fail	-	bad name"; fi;;
                *) if okpkg "$l"; then each_old "$l" $OP; else res "fail	-	bad name"; fi;;
            esac; done 3< $W/cardlist;;
        speed) speed;;
        probe) probe;;
        mend) mend;;
        join) join "$(head -n 1 $W/cardlist)";;
        *) res "fail	-	unknown job";;
    esac
    [ ! -s $W/err ] || log "$(tail -n 3 $W/err)"; finish_job
}
case "$1" in
    job) job;;
    stop) case "$(val op)" in backup|restore|move|check|speed|undo) stop x6711-cardjob; i=0; while [ "$(getprop init.svc.x6711-cardjob)" = running ] && [ $i -lt 10 ]; do sleep 1; i=$((i + 1)); done; c=$(val card); rm -rf "${W:?}"; repair; unmerged; case "$c" in ''|*[!A-Za-z0-9-]*) ;; *) CARD=$CARDS/$c; ! mount_ok || ! no_links || litter;; esac;; esac; rm -f "${CTL:?}/cardstop";;   # never in the middle of a card test, of preparing a card or of moving an app
    fix) rm -f "${CTL:?}/cardkey" "${CTL:?}/cardkey.tmp"; [ -f $OPEN ] || exit 0; while [ ! -d $MEDIA/Android ]; do sleep ${X6711_WAIT:-2}; done; repair;;   # after a power loss during a restore; the data is readable only after the first unlock
esac
