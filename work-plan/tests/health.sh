#!/bin/bash
# health.sh [LABEL]: read-only check of the running ROM over adb as the shell user. Never uses adb root. Exit 0 = all PASS.
# Run it at least 2 minutes after boot: phh-on-boot.sh silently stops crash-looping services about 45 s after boot.
set -u; bad=0
sh_(){ timeout 20 adb shell "$1" 2>/dev/null | tr -d '\r'; }
t(){ if [ "$2" = "$3" ]; then echo "PASS $1 = $2"; else echo "FAIL $1: got '$2', want '$3'"; bad=1; fi; }
echo "== ${1:-health} $(date '+%F %T')"
t "adb is NOT root (uid)" "$(sh_ 'id -u')" 2000
t boot_completed "$(sh_ 'getprop sys.boot_completed')" 1
t android "$(sh_ 'getprop ro.build.version.release')" 17
t selinux "$(sh_ getenforce)" Enforcing
t encryption "$(sh_ 'echo $(getprop ro.crypto.state)/$(getprop ro.crypto.type)')" encrypted/file
t "services stuck restarting" "$(sh_ 'getprop | grep -c "^\[init.svc\..*restarting"')" 0
for s in fingerprint sensorservice media.camera wifi bluetooth_manager audio nfc vibrator_manager phone location usb; do
  t "service $s" "$(sh_ "service check $s" | grep -oE '(not )?found$')" found; done
t "vendor hardware services not running" "$(sh_ 'for s in camerahalserver nfc_hal_service; do [ "$(getprop init.svc.$s)" = running ] || echo $s; done')" ""
t "fatal app crashes since boot" "$(sh_ 'logcat -b crash -d | grep -c "FATAL EXCEPTION"')" 0
t "native crashes since boot" "$(sh_ 'logcat -b crash -d | grep -c "Fatal signal"')" 0
t "thermal status" "$(sh_ 'dumpsys thermalservice | grep -m1 "Thermal Status" | grep -oE "[0-9]+$"')" 0
echo "INFO sim: $(sh_ 'getprop gsm.sim.state')  network: $(sh_ 'getprop gsm.network.type')  boot reason: $(sh_ 'getprop sys.boot.reason')"
echo "INFO crashed: $(sh_ 'logcat -b crash -d | grep -oE "Process: [^,]+" | sort | uniq -c' | tr '\n' ';')"
echo "INFO battery: $(sh_ 'dumpsys battery | grep -E "level|temperature|status|health"' | tr '\n' ' ')"
echo "INFO memory: $(sh_ 'grep -E "MemAvailable|SwapTotal|SwapFree" /proc/meminfo' | tr '\n' ' ')"
[ $bad = 0 ] && echo "HEALTH: PASS" || echo "HEALTH: FAIL"; exit $bad
