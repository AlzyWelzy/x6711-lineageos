#!/bin/bash
# test-noauto.sh : x6711-noauto.sh against pretend phone commands. Needs mksh (MKSH=path).
H=$(cd "$(dirname "$0")" && pwd); M=${MKSH:-$H/../w8-sd/dl/mksh/bin/mksh}; [ -x "$M" ] || M=$(command -v mksh) || { echo "install mksh, or set MKSH=path"; exit 2; }; T=$(mktemp -d); mkdir $T/bin $T/st; export ST=$T/st; bad=0
cat > $T/bin/fake <<'F'
#!/bin/bash
n=$(basename "$0"); cd "$ST"
case "$n" in
settings) cat done;;
dumpsys) if [ "$1" = activity ]; then echo "  topResumedActivity=ActivityRecord{1 u0 $(cat top) t2}"; elif [ "$2" = com.android.vending ]; then echo "disabledComponents:"; cat off; echo "enabledComponents:"; else echo " installerPackageName=com.android.vending"; echo "      installReason=$(cat r.$2)"; fi;;
am) echo "hold" >> log;;
pm) case "$1" in list) if [ "$3" = -3 ]; then sed 's/^/package:/' apps; else grep autoinstalls apps | sed 's/^/package:/'; fi;; disable) c=${2##*.}; echo "${2#*/}" >> off; echo "-$c" >> log;; enable) c=${2#*/}; grep -v "^$c$" off > o2; mv o2 off; echo "+${c##*.}" >> log;; uninstall) grep -qx "$2" apps && echo "remove:$2" >> log; grep -vx "$2" apps > a2; mv a2 apps;; esac;;
log|sleep) command -p sleep 0.02;;
esac
F
chmod +x $T/bin/fake; for c in settings dumpsys pm am log sleep; do ln -s fake $T/bin/$c; done; cd $ST; echo 0 > done; : > off; : > log
printf 'org.own.app\ncom.x.music\nandroid.autoinstalls.config.t\n' > apps; echo 4 > r.org.own.app; echo 3 > r.com.x.music; echo 3 > r.android.autoinstalls.config.t
GS=com.google.android.gms/.setupservices.GoogleServicesActivity; NW=com.google.android.setupwizard/.network.CompatCheckinAndEarlyUpdate; echo com.google.android.setupwizard/.user.WelcomeActivity > top
PATH=$T/bin:$PATH timeout 30 $M $H/x6711-noauto.sh & p=$!
t() { sleep 0.8; g=$(tr '\n' ' ' < log); : > log; if [ "$g" = "$2" ]; then echo "ok   $1"; else echo "FAIL $1: '$g' not '$2'"; bad=1; fi; }
t "at Hello: only the time limit" "hold "; echo $NW > top; t "network pages: service stays on" ""; echo com.google.android.gms/.auth.uiflows.minutemaid.MinuteMaidActivity > top; t "sign-in: nothing" ""
echo $GS > top; t "Google services: service and pages off" "-VpaService -VpaSelectionActivity -VpaSelectionOptionalStepActivity "; echo $NW > top; t "back to the network: service on again" "hold +VpaService "
echo $GS > top; t "forward again: service off" "-VpaService "; echo 1 > done; t "after the setup: apps of the store removed" "remove:android.autoinstalls.config.t remove:com.x.music "; [ "$(cat apps)" = org.own.app ] && echo "ok   own app stays" || { echo "FAIL own app"; bad=1; }
wait $p || { echo "FAIL end"; bad=1; }; rm -rf "$T"; exit $bad
