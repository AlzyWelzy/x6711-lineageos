#!/bin/bash
# test-noauto.sh [SCRIPT] : x6711-noauto.sh (or another version of it) against pretend phone commands. Needs mksh (MKSH=path).
H=$(cd "$(dirname "$0")" && pwd); N=${1:-$H/x6711-noauto.sh}; M=${MKSH:-$H/../w8-sd/dl/mksh/bin/mksh}; [ -x "$M" ] || M=$(command -v mksh) || { echo "install mksh, or set MKSH=path"; exit 2; }; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; mkdir $T/bin; bad=0
# state: users, and for each user U: done.U (setup complete), off.U (parts switched off), apps.U, and for each app A: r.A.U (install reason), new.A.U (never opened)
cat > $T/bin/fake <<'F'
#!/bin/bash
n=$(basename "$0"); cd "$ST"; U=; a=(); while [ $# -gt 0 ]; do if [ "$1" = --user ]; then U=$2; shift; else a+=("$1"); fi; shift; done; set -- "${a[@]}"; u=${U:-0}; t=; [ "$u" = 0 ] || t="@$u"
each() { for x in $(cat users); do echo "    User $x: ceDataInode=1$x deDataInode=2 installed=true stopped=false notLaunched=$([ -e "new.$1.$x" ] && echo true || echo false) enabled=0"; echo "      installReason=$(cat "r.$1.$x" 2>/dev/null || echo 0)"; echo "      uninstallReason=0"; [ "$1" != com.android.vending ] || { echo "      disabledComponents:"; sed 's/^/        /' off.$x; echo "      enabledComponents:"; }; done; }
case "$n" in
settings) cat done.$u;;
dumpsys) if [ "$1" = activity ]; then echo "  topResumedActivity=ActivityRecord{1 u0 $(cat top) t2}"; else [ "$2" = com.android.vending ] || echo "    installerPackageName=com.android.vending"; echo "    User 10:"; echo "      Verification link handling allowed: true"; each "$2"; fi;;
am) echo "hold" >> log;;
pm) case "$1" in
    list) if [ "$2" = users ]; then [ -e nousers ] || { echo "Users:"; for x in $(cat users); do printf '\tUserInfo{%s:Own {x}:c13} running\n' $x; done; }; elif [ "$3" = -3 ]; then sed 's/^/package:/' apps.$u; else grep autoinstalls apps.$u | sed 's/^/package:/'; fi;;
    disable) c=${2##*.}; echo "${2#*/}" >> off.$u; echo "-$c$t" >> log;; enable) c=${2#*/}; grep -v "^$c$" off.$u > o2; mv o2 off.$u; echo "+${c##*.}$t" >> log;;
    uninstall) for x in ${U:-$(cat users)}; do grep -qx "$2" apps.$x && echo "remove:$2$([ $x = 0 ] || echo @$x)" >> log; grep -vx "$2" apps.$x > a2; mv a2 apps.$x; done;; esac;;
log) ;; sleep) [ "$1" = 240 ] && echo wait >> log; command -p sleep 0.02;;
esac
F
chmod +x $T/bin/fake; for c in settings dumpsys pm am log sleep; do ln -s fake $T/bin/$c; done
fresh() { export ST=$T/$1; mkdir $ST $ST/phh; cd $ST; echo 0 > users; echo 0 > done.0; : > off.0; : > log; : > apps.0; sed "s#/metadata/phh#$ST/phh#g" "$N" > $ST/script; }
eq() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: '$2' not '$3'"; bad=1; fi; }
t() { sleep 0.9; g=$(tr '\n' ' ' < log); : > log; eq "$1" "$g" "$2"; }
go() { PATH=$T/bin:$PATH timeout 30 $M $ST/script; }
ALL="-VpaService -VpaSelectionActivity -VpaSelectionOptionalStepActivity"; ALL10="-VpaService@10 -VpaSelectionActivity@10 -VpaSelectionOptionalStepActivity@10"
GS=com.google.android.gms/.setupservices.GoogleServicesActivity; NW=com.google.android.setupwizard/.network.CompatCheckinAndEarlyUpdate

fresh setup; printf 'org.own.app\ncom.x.music\nandroid.autoinstalls.config.t\n' > apps.0; echo 4 > r.org.own.app.0; echo 3 > r.com.x.music.0; echo 3 > r.android.autoinstalls.config.t.0; echo com.google.android.setupwizard/.user.WelcomeActivity > top
go & p=$!
t "at Hello: only the time limit" "hold "; echo $NW > top; t "network pages: service stays on" ""; echo com.google.android.gms/.auth.uiflows.minutemaid.MinuteMaidActivity > top; t "sign-in: nothing" ""
echo $GS > top; t "Google services: service and pages off" "$ALL "; echo $NW > top; t "back to the network: service on again" "hold +VpaService "
echo $GS > top; t "forward again: service off" "-VpaService "; echo 1 > done.0; t "after the setup: apps of the store removed" "remove:android.autoinstalls.config.t remove:com.x.music wait "; eq "own app stays" "$(cat apps.0)" org.own.app; wait $p || { echo "FAIL end"; bad=1; }

fresh second; echo "0 10 11" | tr ' ' '\n' > users; echo 1 > done.0; echo 1 > done.10; echo 0 > done.11; : > off.10; : > off.11
printf 'com.x.music\n' > apps.0; echo 3 > r.com.x.music.0; printf 'org.own.app\ncom.x.music\ncom.x.tv\nandroid.autoinstalls.config.t\n' > apps.10; echo 4 > r.org.own.app.10; : > new.org.own.app.10; echo 3 > r.com.x.music.10; : > new.com.x.music.10; echo 3 > r.com.x.tv.10; echo 3 > r.android.autoinstalls.config.t.10; printf 'com.x.music\n' > apps.11; echo 3 > r.com.x.music.11; : > new.com.x.music.11
go; eq "a later start: also the second user, not one whose setup still runs" "$(tr '\n' ' ' < log)" "$ALL $ALL10 remove:android.autoinstalls.config.t@10 remove:com.x.music@10 wait "; eq "first user: nothing removed at a later start" "$(cat apps.0)" com.x.music; eq "second user: own and opened apps stay" "$(tr '\n' ' ' < apps.10)" "org.own.app com.x.tv "; eq "third user: setup still runs, untouched" "$(cat apps.11 off.11)" com.x.music
: > log; printf 'com.x.music\n' >> apps.10; go; eq "next start: nothing more to do" "$(tr '\n' ' ' < log)" "wait "

fresh nousers; echo 1 > done.0; : > nousers; go; eq "no answer about the users: the first one" "$(tr '\n' ' ' < log)" "$ALL wait "

fresh mark; echo 1 > done.0; echo old > phh/gsi_fingerprint; echo new > phh/gsi_fingerprint.new; go; eq "start after an update finished: mark stored" "$(cat phh/gsi_fingerprint; ls phh)" "new
gsi_fingerprint"
: > phh/gsi_fingerprint.new; go; eq "an empty mark (disk full) is not taken" "$(cat phh/gsi_fingerprint)" new; rm phh/*; go; eq "no mark: nothing" "$(ls phh)" ""
exit $bad
