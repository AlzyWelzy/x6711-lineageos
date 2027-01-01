#!/bin/bash
# install-dsu.sh DIR NAME.img.gz : put a verified build into the phone's temporary system. Phone must be running the old temporary system or stock.
set -u; D=$1; N=$2; cd "$D" || exit 1; WANT=$(awk -v n="$N" '$2==n{print $1}' SHA256SUMS); S=$(stat -c %s system.img); [ -n "$WANT" ] || exit 1
q(){ timeout 20 adb shell "$1" 2>/dev/null | tr -d '\r'; }
ask(){ local r= t; for t in $(seq 15); do r=$(q "$1"); [ -n "$r" ] && break; sleep 2; done; echo "$r"; }   # the connection may drop for a moment after a start
fit(){ local v; v=$(ask 'getprop ro.product.vendor.device'); case "$v" in *X6711*) ;; '') echo "STOP: the phone did not answer, nothing changed"; exit 1;; *) echo "STOP: this phone is not an X6711, nothing changed"; exit 1;; esac
  v=$(ask 'dumpsys battery | grep level:' | awk '{print $2; exit}'); [ "${v:-0}" -ge 30 ] || { echo "STOP: battery at ${v:-unknown} %, at least 30 % needed, nothing changed"; exit 1; }; }
if [ "$(q 'getprop ro.build.version.release')" = 17 ]; then
  # .pending-* = recordings or downloads that were not published yet. "SCANNED" proves that the phone really answered.
  f=$(q 'find /sdcard/ -type f \( ! -path "*/.*" -o -name ".pending-*" \) ! -path "/sdcard/Android/data/*" 2>/dev/null; echo SCANNED'); p=$(q 'pm list packages -3 && echo SCANNED')
  case "$f" in *SCANNED) ;; *) echo "STOP: could not look through the phone's files, nothing changed"; exit 5;; esac; case "$p" in *SCANNED) ;; *) echo "STOP: could not list the apps, nothing changed"; exit 5;; esac
  f=${f%SCANNED}; f=${f%$'\n'}; p=${p%SCANNED}; p=${p%$'\n'}
  [ -z "$f$p" ] || [ "${FORCE:-}" = 1 ] || { echo "STOP: the phone holds things to save first:"; echo "$f"; echo "$p"; exit 4; }
  # a card joined with the phone storage is locked with a key of this system: with the system gone nobody can read it (also with FORCE=1)
  c=$(q 'sm list-volumes private && echo SCANNED'); case "$c" in *SCANNED) ;; *) echo "STOP: could not ask about the SD card, nothing changed"; exit 5;; esac
  ! grep -q '^private:' <<<"$c" || { echo "STOP: the SD card is joined with the phone storage and would become unreadable. Move the data off it and format it as portable storage first"; exit 4; }
  c=$(q 'dumpsys account'); grep -q 'Accounts: [0-9]' <<<"$c" || { echo "STOP: could not ask about the accounts, nothing changed"; exit 5; }; c=$(grep -c 'Account {' <<<"$c"); [ "$c" = 0 ] || [ "${FORCE:-}" = 1 ] || { echo "STOP: $c accounts are set up in this system. Messages, contacts and the call list are not checked either: save what you need, then use FORCE=1"; exit 4; }
  fit; CHECKED=1; q 'gsi_tool disable'; adb reboot; sleep 20
fi
for i in $(seq 60); do [ "$(q 'echo $(getprop sys.boot_completed)$(getprop ro.build.version.release)')" = 114 ] && break; sleep 2; done; [ "$i" -lt 60 ] || { echo "STOP: stock Android 14 did not answer (the phone reports version '$(q 'getprop ro.build.version.release')'). Check the cable, the USB debugging question on the phone, and that stock is Android 14. Nothing was copied"; exit 1; }
BACK=; [ "${CHECKED:-}" = 1 ] && BACK=" The temporary system is switched off but still there: adb shell gsi_tool enable, then restart" || fit
case "$(ask 'getprop ro.boot.flash.locked')" in 0) ;; '') echo "STOP: the phone did not answer. Nothing copied.$BACK"; exit 1;; *) echo "STOP: the bootloader is locked; the phone would not start this system. Nothing copied.$BACK"; exit 1;; esac
# started from stock: the files inside an installed temporary system cannot be seen from here, so it is never erased without a word
[ "${CHECKED:-}" = 1 ] || [ "${FORCE:-}" = 1 ] || case "$(q 'gsi_tool status')" in normal*) ;; *) echo "STOP: a temporary system with its own data is (or may be) on the phone, nothing changed. Start it and save your files, or use FORCE=1 to erase it"; exit 4;; esac
sleep 4; [ "${DATA_OFF:-0}" = 0 ] || q 'svc data disable'   # DATA_OFF=1: no mobile data during the installation
q 'gsi_tool wipe >/dev/null 2>&1; gsi_tool status'
for o in $(q 'ls /storage/emulated/0/Download' | grep -E '^(los24t[0-9]+|x6711-(test|final))\.img\.gz$'); do q "rm /storage/emulated/0/Download/$o"; done
# room for the packed copy, the unpacked system, 12 GB test data and 3 GB for stock itself
U=12884901888; NEED=$(( ($(stat -L -c %s "$N") + S + U) / 1048576 + 3072 )); HAVE=$(q 'df -k /data | tail -1' | awk '{print int($4/1024)}')
[ -n "$HAVE" ] && [ "$HAVE" -ge "$NEED" ] || { echo "STOP: ${HAVE:-unknown} MB free on the phone, $NEED MB needed; nothing copied"; exit 6; }; echo "room on the phone: $HAVE MB, needed $NEED MB"
H=; for t in 1 2 3; do   # a phone that has just started opens its USB connection again after a minute: try the copy again
 timeout 120 adb wait-for-device; adb push "$N" /storage/emulated/0/Download/ 2>&1 | tail -1; H=$(adb shell sha256sum /storage/emulated/0/Download/$N 2>/dev/null </dev/null | cut -d' ' -f1); [ "$H" = "$WANT" ] && break; echo "copy $t broke off"; sleep 10
done; [ "$H" = "$WANT" ] || { echo "BAD COPY"; exit 1; }; echo "copy verified"
adb shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; sleep 2; am start-activity -n com.android.dynsystem/com.android.dynsystem.VerificationActivity -a android.os.image.action.START_INSTALL -d file:///storage/emulated/0/Download/$N --el KEY_SYSTEM_SIZE $S --el KEY_USERDATA_SIZE 12884901888" >/dev/null
for i in $(seq 60); do case "$(q 'gsi_tool status' | tr '\n' ' ')" in *installed*) break;; esac; sleep 3; done; [ "$i" -lt 60 ] || { echo "install did not finish"; exit 1; }
q 'gsi_tool enable; gsi_tool status'; adb reboot; echo "INSTALLED, restarting"
