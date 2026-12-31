#!/system/bin/sh
# X6711: optional automatic copy of photos, recordings and documents to the microSD card.
# OFF unless switched on in Settings > X6711 Extras. Copies go to a folder called PhoneBackup on the card.
# Copies new or changed files only, only while charging, never deletes the owner's files, never runs anything from the card.
SRC=${1:-/data/media/0}; CARDS=${2:-/mnt/media_rw}; PSU=${3:-/sys/class/power_supply/battery/status}
CFG=${X6711_CFG:-/data/user_de/0/org.x6711.extras/files/ctl/config}
MINFREE=524288   # KiB always left free on the card
MOUNTS=${X6711_MOUNTS:-/proc/mounts}; WAKE=/sys/power; NUDGE=${X6711_NUDGE:-/mnt/phh/x6711_copy}

enabled() { grep -qx "cardcopy=true" "$CFG" 2>/dev/null; }

# plugged in: with a charge limit or direct power the battery itself is not charging
charging() { case "$(cat "$PSU" 2>/dev/null)" in Charging|Full) return 0;; esac; [ "$(cat "${PSU%/*/*}/charger/online" 2>/dev/null)" = 1 ]; }
# only a mounted microSD card (block major 179), never a USB stick or a left-over empty folder in memory
is_card() { grep -q "^/dev/block/vold/public:179,[0-9]* $1 " "$MOUNTS"; }

say() { # one line for the app, which shows it as a message. The folder belongs to the app: never write or chown through a link.
    ctl=${CFG%/*}; t=$ctl/status.tmp; rm -rf "$t"; ( set -C; printf '%s\n' "$1" > "$t" ) 2>/dev/null || return
    chown -h "$(stat -c %u:%g "$ctl")" "$t"; restorecon "$t" 2>/dev/null; mv -f "$t" "$ctl/status"; }

# This shell counts with 32 bits: file sizes only with expr.
copy_one() { # source, target. An interrupted copy leaves only a .part file, which the next run overwrites.
    if [ -e "$2" ] && [ ! "$1" -nt "$2" ] && [ "$(stat -c %s "$1")" = "$(stat -c %s "$2")" ]; then return 0; fi
    free=$(df -k "$DST" | tail -n 1 | awk '{print $4}')
    need=$(expr "$(stat -c %s "$1")" / 1024 + $MINFREE)
    [ "${free:-0}" -gt "$need" ] || { [ "${free:-0}" -gt $MINFREE ] || : > $NUDGE.full; return 0; }
    case "$FS" in vfat|msdos) expr "$(stat -c %s "$1")" \< 4294967295 > /dev/null || return 0;; esac   # too big for a FAT32 card
    is_card "$c" && mkdir -p "${2%/*}" || return 1
    cat "$1" > "$2.part" && [ "$(stat -c %s "$1")" = "$(stat -c %s "$2.part")" ] && mv -f "$2.part" "$2" || { rm -f "$2.part"; return 1; }
}

run_once() {
    enabled || return 0; rm -f $NUDGE.full
    for c in "$CARDS"/*; do
        DST=$c/PhoneBackup; is_card "$c" || continue
        FS=$(grep "^/dev/block/vold/public:179,[0-9]* $c " "$MOUNTS" | head -n 1 | cut -d" " -f3)
        [ -e "$DST" ] || mkdir "$DST" 2>/dev/null
        [ -d "$DST" ] && [ ! -L "$DST" ] || continue
        for d in DCIM Pictures Movies Music Recordings Documents Download; do
            [ -d "$SRC/$d" ] || continue
            # skip hidden and unfinished files, and anything changed in the last 2 minutes
            find "$SRC/$d" -type f ! -path '*/.*' -mmin +2 | while IFS= read -r f; do
                charging && enabled && [ -d "$DST" ] || break
                copy_one "$f" "$DST/${f#"$SRC"/}"
            done
        done
    done
    # said once each time the card gets full
    if [ -e $NUDGE.full ]; then rm -f $NUDGE.full; [ -e $NUDGE.told ] || { : > $NUDGE.told; say "notice=The SD card is full. New files are no longer copied to it."; }; else rm -f $NUDGE.told; fi
}

[ "$X6711_ONCE" = 1 ] && { run_once; exit 0; }
# a timer stands still while the phone is suspended, so the extras helper also wakes this loop when a cable is plugged in
rm -f $NUDGE; mkfifo $NUDGE; exec 3<> $NUDGE
while :; do
    read -t 1800 x <&3
    if [ -d "$SRC/DCIM" ] && enabled && charging; then echo x6711copy > $WAKE/wake_lock; run_once; echo x6711copy > $WAKE/wake_unlock; fi
done
