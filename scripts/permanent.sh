#!/bin/bash
# permanent.sh check|install|update|restore|verify
#   check    look only: files on the computer, state of the phone. Writes nothing, restarts nothing.
#   install  replace the stock system with the built one. ERASES THE PHONE.
#   update   newer build over an installed one. Data stays.
#   verify   after the first start of an installed system (USB debugging on): is the storage really set up? Writes nothing.
#   restore  put the stock system back. ERASES THE PHONE. Also works when Android no longer starts (phone in fastboot).
# Settings: X6711_IMAGE=system.img (its folder must hold SHA256SUMS), X6711_STOCK=folder with the stock images and SHA256SUMS.
# install, update and restore ask for a typed word before the first write.
# Never touches: preloader, lk, seccfg, nvram, nvdata, nvcfg, persist, protect1/2, proinfo, the other slot. Never locks, never set_active.
set -u; cd "$(dirname "$0")/.." || exit 1
MODE=${1:-check}; D=images/rom-los24-final16; [ -d "$D" ] || D=images/rom-los24-final; IMG=${X6711_IMAGE:-$D/system.img}; STOCK=${X6711_STOCK:-restore}
SUPER_MAX=10635837440   # largest total of all partitions in the group main_b
BOOT_PARTS="vbmeta_b"; STOCK_LOGICAL="system_b system_ext_b product_b vendor_b"
KEYS="1) hold Power about 15 seconds until the phone is off; 2) hold Volume Up and Power until the logo; 3) if a robot with 'No command' appears, hold Power and press Volume Up once; 4) choose 'Reboot to bootloader' or 'Enter fastboot' with the volume keys and confirm with Power. A dark screen may already be fastboot: run the check"
soft(){ [ "$MODE" = restore ] && say "note: $*" || stop "$*"; }   # restore goes on when Android is half dead
say(){ echo "$(date +%H:%M:%S) $*"; }; stop(){ echo; echo "STOP: $*"; exit 1; }
case "$MODE" in check|install|update|restore|verify) ;; *) sed -n '2,9p' "$0"; exit 2;; esac
PATH=$PATH:/usr/sbin:/sbin; for t in adb fastboot sha256sum mke2fs debugfs e2fsck; do command -v $t >/dev/null || stop "the program $t is missing"; done

a(){ timeout 20 adb shell "$1" </dev/null 2>/dev/null | tr -d '\r'; }
fb(){ timeout "${T:-60}" fastboot "$@" </dev/null 2>&1; }
# getvar answers on stderr: "name: value"
var(){ fb getvar "$1" | tr -d '\r' | sed -n "s/^$1: *//p" | head -1; }
size(){ local v; v=$(var "partition-size:$1"); [[ $v =~ ^0x[0-9a-fA-F]+$ ]] && echo $((v)); }
where(){ # android, recovery, bootloader, fastbootd or none
  local s; s=$(timeout 10 adb get-state </dev/null 2>/dev/null); case "$s" in device) echo android; return;; recovery|sideload) echo recovery; return;; esac
  if [ -n "$(timeout 10 fastboot devices </dev/null 2>/dev/null)" ]; then case "$(T=5 var is-userspace)" in yes) echo fastbootd;; no) echo bootloader;; *) echo none;; esac; else echo none; fi; }
waitfor(){ local i n=${2:-60} end; end=$((SECONDS+3*n)); for i in $(seq "$n"); do [ "$(where)" = "$1" ] && return 0; [ $SECONDS -lt $end ] || break; [ $((i%15)) = 0 ] && say "still waiting for $1"; sleep 2; done; return 1; }
one_phone(){ local n; timeout 10 adb devices </dev/null 2>/dev/null | grep -q unauthorized && stop "unlock the phone and accept the USB debugging question, then start again"; n=$(( $(timeout 10 adb devices </dev/null 2>/dev/null | grep -c $'\t') + $(timeout 10 fastboot devices </dev/null 2>/dev/null | grep -c fastboot) )); [ "$n" != 0 ] || stop "no phone answers. Android runs: switch on USB debugging and accept the question on the phone. Android does not run: $KEYS"; [ "$n" = 1 ] || stop "exactly one phone must be connected, found $n"; }

files(){ # FOLDER NAMES...: every name must be listed in SHA256SUMS and match
  local d=$1 n w h; shift; [ -f "$d/SHA256SUMS" ] || stop "$d/SHA256SUMS is missing"
  for n in "$@"; do [ -s "$d/$n" ] || stop "$d/$n is missing"; w=$(awk -v n="$n" '$2==n{print $1}' "$d/SHA256SUMS"); [ -n "$w" ] || stop "$n is not listed in $d/SHA256SUMS"
    h=$(sha256sum "$d/$n" | cut -d' ' -f1); [ "$h" = "$w" ] || stop "$d/$n is damaged (checksum differs)"; say "file ok: $d/$n"; done; }
check_files(){
  files "$STOCK" vbmeta_b.img system_b.img system_ext_b.img product_b.img vendor_b.img boot_b.img vendor_boot_b.img dtbo_b.img vbmeta_system_b.img vbmeta_vendor_b.img
  [ "$(head -c4 "$STOCK/vbmeta_b.img")" = AVB0 ] || stop "vbmeta_b.img is not a vbmeta image"
  [ "$MODE" = restore ] && return
  files "$(dirname "$IMG")" "$(basename "$IMG")"; ISIZE=$(stat -L -c %s "$IMG")
  local need=$((ISIZE + $(stat -L -c %s "$STOCK/system_ext_b.img") + $(stat -L -c %s "$STOCK/vendor_b.img")))
  [ "$need" -lt "$SUPER_MAX" ] || stop "the image does not fit ($need of $SUPER_MAX bytes)"; say "fits: $((need/1048576)) of $((SUPER_MAX/1048576)) MB"; }
check_android(){
  local v; v=$(a 'getprop ro.product.vendor.device'); case "$v" in *X6711*) ;; *) stop "this is not an X6711 (the phone says '$v')";; esac
  [ "$(a 'getprop ro.boot.slot_suffix')" = _b ] || stop "the phone does not run from slot b; the files here are for slot b"
  # the built system tells apps "locked" on purpose, so only the bootloader is asked (to_bootloader)
  v=$(a 'dumpsys battery' | awk '/^ *level:/{print $2; exit}'); case "$v" in ''|*[!0-9]*) soft "the battery level could not be read";; *) [ "$v" -ge 50 ] || stop "battery at $v %, at least 50 % needed";; esac
  say "phone ok: X6711, slot b, battery $v %"
  say "temporary system: $(a 'gsi_tool status' | tr '\n' ' ')"; }
holds_data(){ # things of the owner in the system that runs now
  local f p; f=$(a 'find /sdcard/ -type f ! -path "*/.*" ! -path "/sdcard/Android/data/*" 2>/dev/null | wc -l; echo SCANNED'); p=$(a 'pm list packages -3 && echo SCANNED')
  case "$f" in *SCANNED) ;; *) soft "could not look through the phone's files";; esac; case "$p" in *SCANNED) ;; *) soft "could not list the apps";; esac
  ACC=$(a 'dumpsys account' | grep -c 'Account {'); say "in the system that runs now: $(echo "$f" | head -1) files, $(echo "$p" | grep -c '^package:') own apps, $ACC accounts"
  [ "$ACC" = 0 ] || say "IMPORTANT: remove the Google account and the screen lock in Settings first, or be sure that you know both passwords. The phone may ask for them after it is erased."
  [ -z "$(a 'sm list-volumes private' | grep '^private:')" ] || soft "the SD card is joined with the phone storage. Erasing the phone would make the card unreadable. Move the data off it and format it as portable storage first"; }
confirm(){ echo; echo "$1"; printf 'Type %s to go on: ' "$2"; local r=; read -r r || true; [ "$r" = "$2" ] || stop "nothing was changed"; }

to_bootloader(){
  case "$(where)" in android|recovery) timeout 20 adb reboot bootloader </dev/null;; fastbootd) fb reboot bootloader >/dev/null;; bootloader) ;; *) stop "no phone found. Hold Volume Up and Power, choose fastboot, and start again";; esac
  waitfor bootloader 60 || stop "the phone did not reach fastboot. Nothing was written in this step"
  local p; p=$(var product); case "$p" in *[xX]6711*|*6833*) ;; *) stop "unexpected phone in fastboot: '$p'";; esac
  [ "$(var unlocked)" = yes ] || stop "the bootloader says it is locked"; [ "$(var current-slot)" = b ] || stop "the bootloader does not use slot b"; [ "$(var battery-soc-ok)" = no ] && stop "the bootloader says the battery is too low"; say "bootloader ok"; }
to_fastbootd(){
  fb reboot fastboot >/dev/null; waitfor fastbootd 90 || stop "the phone did not reach the fastbootd screen. Start this command again"
  [ "$(var current-slot)" = b ] || stop "fastbootd does not use slot b"
  local s; s=$(var snapshot-update-status); [ "$s" = none ] || stop "a system update is half finished (state '$s'). Start stock Android once and let it finish"
  [ "$(var is-logical:system_b)" = yes ] || stop "system_b was not found"; say "fastbootd ok, no update under way"; }
drop(){ # remove a logical partition if it is there
  if [ "$(var "is-logical:$1")" = yes ]; then fb delete-logical-partition "$1" >/dev/null || stop "could not remove $1. $2"; [ "$(var "is-logical:$1")" = yes ] && stop "$1 is still there. $2"; say "removed $1"; else [ "$(var is-logical:system_b)" = yes ] || stop "the phone does not answer. $2"; say "$1 is not there, fine"; fi; }
write(){ # PARTITION FILE HINT [fastboot options]
  local p=$1 f=$2 hint=$3 o; shift 3; say "writing $p ($(($(stat -L -c %s "$f")/1048576)) MB)"
  o=$(T=1800 fb "$@" flash "$p" "$f"); if [ $? != 0 ] || grep -qi 'FAILED\|error:' <<<"$o"; then echo "$o" | tail -5; stop "writing $p failed. $hint"; fi; }
logical(){ # PARTITION FILE HINT: write and compare the size
  write "$@"; local s w; s=$(size "$1"); w=$(stat -L -c %s "$2"); [ "${s:-0}" -ge "$w" ] || stop "$1 has ${s:-unknown} bytes, expected $w. $3"; say "$1 written, size ok"; }
wipe(){ # userdata: erased, Android formats it at the first start. metadata holds the key of userdata.
  # The built system does NOT format an empty metadata (00-fix-metadata.sh puts a RAM disk there, and the key would be lost at the next restart), so a ready, empty ext4 is written.
  local p m ok=; T=900 fb erase userdata >/dev/null || MANUAL=1; m=$(mktemp) || stop "no room for a temporary file"
  if [ "$MODE" = restore ]; then T=300 fb erase metadata >/dev/null || MANUAL=1
  else empty_metadata "$m" || stop "the empty metadata image could not be made. Run this command again"; T=300 fb flash metadata "$m" >/dev/null || MANUAL=1; fi; rm -f "$m"
  if [ "${MANUAL:-}" = 1 ]; then [ "$(where)" = fastbootd ] || stop "the phone went away before it was erased. Connect it and run this command again"; fi
  if [ "${MANUAL:-}" = 1 ]; then say "could not erase everything from here"; fb reboot recovery >/dev/null; END="ONE STEP BY HAND IS STILL NEEDED: on the phone choose 'Wipe data / factory reset', confirm, then 'Reboot system now'."
  elif fb reboot >/dev/null; then END="DONE."; else END="DONE, but the phone did not take the restart command: choose 'Reboot system now' on its screen."; fi; }
empty_metadata(){ # FILE: same size, kind and label as on this phone
  truncate -s 33554432 "$1" && mke2fs -q -F -t ext4 -b 4096 -I 512 -m 1 -E root_owner=0:0 -O ^orphan_file,^metadata_csum,^metadata_csum_seed,^64bit,^resize_inode,^flex_bg "$1" >/dev/null 2>&1 &&
  printf 'u:object_r:metadata_file:s0\0' > "$1.l" && debugfs -w -R "ea_set -f $1.l <2> security.selinux" "$1" >/dev/null 2>&1; rm -f "$1.l"
  debugfs -R "ea_get <2> security.selinux" "$1" 2>/dev/null | grep -q metadata_file && e2fsck -fn "$1" >/dev/null 2>&1; }

HELP="The phone is not lost: bring it to fastboot, then run: bash scripts/permanent.sh restore. To fastboot: $KEYS"
case "$MODE" in
verify) one_phone; [ "$(where)" = android ] || stop "Android does not run, or USB debugging is off"
  [ "$(a 'getprop ro.build.version.release')" = 17 ] || stop "this is not the built system"; [ -z "$(a 'gsi_tool status' | grep running)" ] || stop "this is the temporary system"
  m=$(a 'cat /proc/mounts' | awk '$2=="/metadata"{print $1, $3}'); case "$m" in /dev/block/*ext4) say "storage ok: /metadata is $m";; *) stop "the key storage is not on the disk ('$m'). Do NOT put anything on the phone. In recovery choose 'Wipe data / factory reset'";; esac
  say "free: $(a 'df -h /data | tail -1' | awk '{print $4}'), started $(a 'getprop sys.boot.reason')"; echo; echo "VERIFY: PASS";;
check) check_files; w=$(where); say "phone: $w"; echo; if [ "$w" != android ]; then echo "FILES: PASS. The phone was NOT checked (state: $w). Start Android, connect the cable, accept the USB debugging question on the phone, then run this again. Nothing was changed."; exit 3; fi
  one_phone; check_android; holds_data; echo; echo "CHECK: PASS. Nothing was changed.";;
install)
  one_phone; check_files; [ "$(where)" = android ] || [ "$(where)" = bootloader ] || [ "$(where)" = fastbootd ] || stop "no phone found"
  if [ "$(where)" = android ]; then check_android; holds_data; fi
  confirm "This replaces the stock system and ERASES EVERYTHING on the phone, also the temporary system. The SD card is not written to, but a card used as combined phone storage becomes unreadable. If a Google account or screen lock was on the phone, the setup may ask for it." ERASE
  if [ "$(where)" = android ]; then
    # leave the temporary system, then remove it from stock
    if a 'gsi_tool status' | grep -q running; then a 'gsi_tool disable' >/dev/null; timeout 20 adb reboot </dev/null; sleep 20; up=; for i in $(seq 120); do case "$(a 'echo $(getprop sys.boot_completed)$(gsi_tool status | head -1)')" in 1normal|1installed) up=1; break;; esac; sleep 2; done; [ "$up" = 1 ] || stop "stock did not start. Nothing was written"; fi
    a 'gsi_tool wipe' >/dev/null; a 'gsi_tool status' | grep -q '^normal' || stop "the temporary system could not be removed. Nothing was written"; say "temporary system removed"
  fi
  to_bootloader; write vbmeta_b "$STOCK/vbmeta_b.img" "Run this command again, or: $HELP" --disable-verity --disable-verification; say "vbmeta_b written, check switched off"
  to_fastbootd; drop product_b-cow "$HELP"; drop product_b "$HELP"; logical system_b "$IMG" "Run install again (not update), or: $HELP"
  wipe; echo; echo "$END The first start takes up to 10 minutes and ends at the page 'Hello'."; echo "At 'Hello', BEFORE the setup: restart the phone once (hold Power and Volume Up). That makes calls work and proves that the storage opens again."; echo "If the page does not come: $HELP";;
update)
  one_phone; check_files; [ "$(where)" = none ] && stop "no phone found"; [ "$(where)" = android ] && check_android; confirm "This writes the newer system. Your data stays." UPDATE
  to_bootloader; to_fastbootd; [ "$(var is-logical:product_b)" = yes ] && stop "the stock system seems to be installed; use install"
  [ "$(size system_b)" = "$(stat -L -c %s "$STOCK/system_b.img")" ] && stop "the installation was not finished; use install"
  logical system_b "$IMG" "Run this command again, or: $HELP"; to_bootloader; write vbmeta_b "$STOCK/vbmeta_b.img" "Run this command again" --disable-verity --disable-verification; fb reboot >/dev/null; echo; echo "DONE. The phone restarts with the new build.";;
restore)
  one_phone; check_files; [ "$(where)" = android ] && { check_android; holds_data; }
  confirm "This puts the stock system back and ERASES EVERYTHING on the phone. The SD card is not written to, but a card used as combined phone storage becomes unreadable. If a Google account or screen lock was on the phone, the setup may ask for it." ERASE
  to_bootloader; write vbmeta_b "$STOCK/vbmeta_b.img" "Run this command again"
  if [ "${ALL_BOOT:-}" = 1 ]; then for p in boot_b vendor_boot_b dtbo_b vbmeta_system_b vbmeta_vendor_b; do write $p "$STOCK/$p.img" "Run this command again"; done; fi
  to_fastbootd; drop product_b-cow "Run this command again"; logical system_b "$STOCK/system_b.img" "Run this command again"
  for p in system_ext_b vendor_b product_b; do
    w=$(stat -L -c %s "$STOCK/$p.img"); if [ "$(var is-logical:$p)" != yes ]; then fb create-logical-partition $p 0 >/dev/null || stop "could not create $p. Run this command again"; say "created $p"; elif [ "$p" != product_b ] && [ "${ALL_LOGICAL:-}" != 1 ]; then say "$p was never changed, skipped"; continue; fi
    logical $p "$STOCK/$p.img" "Run this command again"; done
  wipe; echo; echo "$END Stock Android starts in some minutes. If it does not: ALL_BOOT=1 ALL_LOGICAL=1 bash scripts/permanent.sh restore";;
esac
