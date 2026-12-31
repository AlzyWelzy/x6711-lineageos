#!/bin/bash
# install-dsu.sh DIR NAME.img.gz : put a verified build into the phone's temporary system. Phone must be running the old temporary system or stock.
set -u; D=$1; N=$2; cd "$D" || exit 1; WANT=$(awk -v n="$N" '$2==n{print $1}' SHA256SUMS); S=$(stat -c %s system.img); [ -n "$WANT" ] || exit 1
q(){ timeout 20 adb shell "$1" 2>/dev/null | tr -d '\r'; }
if [ "$(q 'getprop ro.build.version.release')" = 17 ]; then
  # .pending-* = recordings or downloads that were not published yet. "SCANNED" proves that the phone really answered.
  f=$(q 'find /sdcard/ -type f \( ! -path "*/.*" -o -name ".pending-*" \) ! -path "/sdcard/Android/data/*" 2>/dev/null; echo SCANNED'); p=$(q 'pm list packages -3 && echo SCANNED')
  case "$f" in *SCANNED) ;; *) echo "STOP: could not look through the phone's files, nothing changed"; exit 5;; esac; case "$p" in *SCANNED) ;; *) echo "STOP: could not list the apps, nothing changed"; exit 5;; esac
  f=${f%SCANNED}; f=${f%$'\n'}; p=${p%SCANNED}; p=${p%$'\n'}
  [ -z "$f$p" ] || [ "${FORCE:-}" = 1 ] || { echo "STOP: the phone holds things to save first:"; echo "$f"; echo "$p"; exit 4; }
  q 'gsi_tool disable'; adb reboot; sleep 20
fi
for i in $(seq 60); do [ "$(q 'echo $(getprop sys.boot_completed)$(getprop ro.build.version.release)')" = 114 ] && break; sleep 2; done; [ "$i" -lt 60 ] || { echo "stock did not start"; exit 1; }
sleep 4; q 'svc data disable; gsi_tool wipe >/dev/null 2>&1; gsi_tool status'
for o in $(q 'ls /storage/emulated/0/Download' | grep -E '^los24t[0-9]+\.img\.gz$'); do q "rm /storage/emulated/0/Download/$o"; done
adb push "$N" /storage/emulated/0/Download/ 2>&1 | tail -1; H=$(adb shell sha256sum /storage/emulated/0/Download/$N | cut -d' ' -f1); [ "$H" = "$WANT" ] || { echo "BAD COPY"; exit 1; }; echo "copy verified"
adb shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; sleep 2; am start-activity -n com.android.dynsystem/com.android.dynsystem.VerificationActivity -a android.os.image.action.START_INSTALL -d file:///storage/emulated/0/Download/$N --el KEY_SYSTEM_SIZE $S --el KEY_USERDATA_SIZE 12884901888" >/dev/null
for i in $(seq 60); do case "$(q 'gsi_tool status' | tr '\n' ' ')" in *installed*) break;; esac; sleep 3; done; [ "$i" -lt 60 ] || { echo "install did not finish"; exit 1; }
q 'gsi_tool enable; gsi_tool status'; adb reboot; echo "INSTALLED, restarting"
