#!/system/bin/sh
# X6711: optional automatic copy of photos, recordings and documents to the microSD card.
# OFF unless switched on in Settings > X6711 Extras. Copies go to a folder called PhoneBackup on the card.
# Copies new or changed files only, only while charging, never deletes the owner's files, never runs anything from the card.
# A copy on the card is never replaced by other content: it may be the only copy of an older file with the same name.
SRC=${1:-/data/media/0}; CARDS=${2:-/mnt/media_rw}; PSU=${3:-/sys/class/power_supply/battery/status}
CFG=${X6711_CFG:-/data/user_de/0/org.x6711.extras/files/ctl/config}
MINFREE=524288   # KiB always left free on the card
MOUNTS=${X6711_MOUNTS:-/proc/mounts}; WAKE=/sys/power; NUDGE=${X6711_NUDGE:-/mnt/phh/x6711_copy}
TOLD=${X6711_TOLD:-/data/local/x6711-notcopied}   # files that are too big, already said to the owner

enabled() { grep -qx "cardcopy=true" "$CFG" 2>/dev/null; }

# plugged in: with a charge limit or direct power the battery itself is not charging
charging() { case "$(cat "$PSU" 2>/dev/null)" in Charging|Full) return 0;; esac; [ "$(cat "${PSU%/*/*}/charger/online" 2>/dev/null)" = 1 ]; }
# only a mounted microSD card (block major 179), never a USB stick or a left-over empty folder in memory
is_card() { grep -q "^/dev/block/vold/public:179,[0-9]* $1 " "$MOUNTS"; }

# Eject kills what has a file of the card open, one file after the other, and gives up after three times: nothing new may be started then
ejecting() { case "$(sm list-volumes public < /dev/null 2>/dev/null | awk -v u="${c##*/}" '$3 == u {print $2; exit}')" in ''|mounted|mounted_ro) return 1;; esac; }

say() { # one line for the app, which shows it as a message. The folder belongs to the app: never write or chown through a link.
    ctl=${CFG%/*}; t=$ctl/status.tmp; rm -rf "$t"; ( set -C; printf '%s\n' "$1" > "$t" ) 2>/dev/null || return
    chown -h "$(stat -c %u:%g "$ctl")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$ctl/status"; }

# This shell counts with 32 bits: file sizes only with expr.
bad() { printf '%s\n' "${1#"$CARDS"/}" >> $NUDGE.bad; }   # the card did not take this file
skip() { printf '%s\n' "$1 ${2#"$CARDS"/}" >> $NUDGE.skip; }   # reason, target
copy_one() { # source, target. An interrupted copy leaves only one .x6711part file, which the next run removes. Returns 1 only when the card is to blame.
    if [ -e "$2" ]; then
        if [ "$(stat -c %s "$1")" = "$(stat -c %s "$2")" ]; then [ "$1" -nt "$2" ] || return 0; ! cmp -s "$1" "$2" || { touch "$2"; return 0; }; fi
        [ -s "$1" ] || return 0   # a damaged, empty file says nothing new
        # a big download that goes on (a torrent has its full size from the start): again only after 6 quiet hours
        case "$1" in "$SRC"/Download/*) [ -z "$(find "$1" -size +104857600c -mmin -360)" ] || return 0;; esac
    fi
    case "$FS" in vfat|msdos) expr "$(stat -c %s "$1")" \< 4294967295 > /dev/null || { skip fat "$2"; return 0; };; esac   # too big for a FAT32 card
    free=$(df -k "$DST" | tail -n 1 | awk '{print $4}')
    need=$(expr "$(stat -c %s "$1")" / 1024 + $MINFREE)
    [ "${free:-0}" -gt "$need" ] || { if [ "${free:-0}" -gt $MINFREE ]; then skip room "$2"; else : > $NUDGE.full; fi; return 0; }
    is_card "$c" || return 0; mkdir -p "${2%/*}" || return 1; t=$DST/.x6711part; s=$(stat -c %s "$1")   # a short name of its own: the longest allowed file name has no room for an ending
    cat "$1" > "$t" && [ "$s" = "$(stat -c %s "$t")" ] && fsync "$t" || { rm -f "$t"; [ "$s" != "$(stat -c %s "$1" 2>/dev/null)" ]; return; }   # removed or still written on the phone: not the card's fault
    if [ -s "$2" ]; then   # the older content keeps its place on the card under another name. mv -n says nothing when it did not move, so look
        x=${2##*/}; case "$x" in *.*) x=.${x##*.}; b=${2%.*};; *) x=; b=$2;; esac; [ "$(bytes "$x")" -le 20 ] || { x=; b=$2; }
        set -U; while [ "$(bytes "${b##*/}$x")" -gt 229 ]; do b=${b%?}; done; set +U   # whole letters, and room for " (copy of 20270101-120000)"
        o=$(stat -c %s "$2"); ! expr "$o" \< "$s" > /dev/null || ! head -c "$o" "$1" | cmp -s - "$2" || { mv -f -T "$t" "$2"; return; }   # a download that went on: the old part is in the new file
        o=; for v in "$b (copy of "*")$x"; do [ ! -f "$v" ] || ! cmp -s "$2" "$v" || { o=1; break; }; done   # kept before already: "a.jpg" and "A.jpg" are one name on the card and would take turns for ever
        [ -n "$o" ] || { mv -n -T "$2" "$b (copy of $(date +%Y%m%d-%H%M%S))$x" && [ ! -e "$2" ]; } || { rm -f "$t"; return 1; }
    fi
    mv -f -T "$t" "$2" || { rm -f "$t"; return 1; }
}
left_out() { # text about the files that are too big, for each file once
    [ -s $NUDGE.skip ] || return 0; [ -f "$TOLD" ] || : > "$TOLD"; grep -vxFf "$TOLD" $NUDGE.skip > $NUDGE.new; rm -f $NUDGE.skip
    n=$(wc -l < $NUDGE.new); [ "$n" -gt 0 ] && cat $NUDGE.new >> "$TOLD" || return 0
    x=$(head -n 1 $NUDGE.new | tr -d '[:cntrl:]'); case "$x" in fat*) w="too big for this card (FAT32 format, at most 4 GB for one file)";; *) w="not enough room on the card";; esac
    if [ "$n" = 1 ]; then echo "${x##*/} was not copied to the SD card: $w."; else echo "$n files were not copied to the SD card, for example ${x##*/}: $w."; fi
}

bytes() { printf %s "$1" | wc -c; }
broken() { # text about files the card did not take, once until a run without such a fault
    [ -s $NUDGE.bad ] || { rm -f $NUDGE.badtold; return 0; }; n=$(wc -l < $NUDGE.bad); x=$(head -n 1 $NUDGE.bad | tr -d '[:cntrl:]'); rm -f $NUDGE.bad; [ ! -e $NUDGE.badtold ] || return 0; : > $NUDGE.badtold
    if [ "$n" = 1 ]; then w="${x##*/}"; elif [ "$n" -ge 20 ]; then w="Many files, for example ${x##*/},"; else w="$n files, for example ${x##*/},"; fi; echo "$w could not be written to the SD card. The card may be damaged or write-protected."
}

run_once() {
    enabled || return 0; rm -f $NUDGE.full $NUDGE.skip $NUDGE.bad
    for c in "$CARDS"/*; do
        DST=$c/PhoneBackup; is_card "$c" || continue
        FS=$(grep "^/dev/block/vold/public:179,[0-9]* $c " "$MOUNTS" | head -n 1 | cut -d" " -f3)
        [ -e "$DST" ] || mkdir "$DST" 2>/dev/null
        [ -d "$DST" ] && [ ! -L "$DST" ] || { ! is_card "$c" || bad PhoneBackup; continue; }; rm -f "$DST/.x6711part"
        for d in DCIM Pictures Movies Music Recordings Documents Download; do
            [ -d "$SRC/$d" ] || continue
            # skip hidden and unfinished files, and anything changed in the last 2 minutes.
            find "$SRC/$d" -type f ! -path '*/.*' -mmin +2 | while IFS= read -r f; do
                charging && enabled && [ -d "$DST" ] || break
                g=${f#"$SRC"/}; case "$g" in *[:\*\?\"\<\>\|\\]*) g=$(printf %s "$g" | tr ':*?"<>|\\' '________');; esac   # letters that exFAT and FAT32 refuse
                copy_one "$f" "$DST/$g" && continue; is_card "$c" && charging || break; ! ejecting || exit 3; bad "$DST/$g"
                [ "$(wc -l < $NUDGE.bad)" -lt 20 ] || break   # a dying card takes long for every single file
            done || ! ejecting || break 2   # the signal can also end the loop itself
        done
    done
    # said once each time the card gets full. The app shows one line, so both texts go into it
    m=; if [ -e $NUDGE.full ]; then rm -f $NUDGE.full; [ -e $NUDGE.told ] || { : > $NUDGE.told; m="The SD card is full. New files are no longer copied to it."; }; else rm -f $NUDGE.told; fi
    for l in "$(left_out)" "$(broken)"; do m="$m${m:+${l:+ }}$l"; done; [ -z "$m" ] || say "notice=$m"
}

[ "$X6711_ONCE" = 1 ] && { run_once; exit 0; }
# a timer stands still while the phone is suspended, so the extras helper also wakes this loop when a cable is plugged in
rm -f $NUDGE; mkfifo $NUDGE; exec 3<> $NUDGE
while :; do
    read -t 1800 x <&3
    if [ -d "$SRC/DCIM" ] && enabled && charging; then
        echo x6711copy > $WAKE/wake_lock
        while read -t 0.1 x <&3; do :; done   # the extras helper sends a word for every saved switch: one search answers all that are waiting, a word during the search gets one more
        run_once; echo x6711copy > $WAKE/wake_unlock
    fi
done
