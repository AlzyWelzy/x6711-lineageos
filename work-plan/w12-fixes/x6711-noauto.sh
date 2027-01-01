#!/system/bin/sh
# No apps the owner did not ask for: at the end of the first setup the Play Store installs the phone maker's list ("android.autoinstalls.config...") and its own choice (YouTube Music, Google TV...) by itself.
# Google's setup first waits for the store's VpaService to fetch the list ("Getting your device ready") and would hang without it. The installation starts only after the page
# "Google services" ("vpaservice://installdefault"). So both the service and the store's page "Review additional apps" are switched off when "Google services" is on the screen,
# and on again when the owner goes back to the network pages. Without them the setup goes on, but its last page waits 4 minutes for an answer of the service: that limit is set to 2 seconds.
# A second user of the phone is not watched during the setup; the next start looks at every user whose setup is complete.
P=com.android.vending; F=com.google.android.finsky; U=0; new=
M=/metadata/phh/gsi_fingerprint; [ -s $M.new ] && mv -f $M.new $M   # nothing to do with apps: the first start after a system update is finished (see rw-system.sh), so the next one is a normal start
users() { l=$(pm list users </dev/null | sed -n 's/^[^{]*UserInfo{\([0-9]*\):.*/\1/p'); echo ${l:-0}; }
mine() { sed -n "/^ *User $U: ceDataInode/,/^ *User [0-9]/p"; }   # of "dumpsys package": the part about this user
off() { log -t x6711-noauto "user $U: $(pm disable --user $U $P/$F.$1 </dev/null 2>&1 | tail -n 1)"; }
isoff() { dumpsys package $P | mine | sed -n '/disabledComponents:/,/enabledComponents:/p' | grep -q "$1"; }
pages() { for a in setup.VpaService setupui.VpaSelectionActivity setupui.VpaSelectionOptionalStepActivity; do isoff "$a" || off $a; done; }
step() { # which page of the setup is shown?
    case "$(dumpsys activity activities | grep -m 1 topResumedActivity)" in
        *GoogleServicesActivity*|*org.lineageos.setupwizard/*) [ "$s" = off ] || { pages; s=off; };;
        *com.google.android.setupwizard/.network.*|*com.google.android.setupwizard/.user.Welcome*) [ "$s" = on ] || { am broadcast --user 0 -a com.google.gservices.intent.action.GSERVICES_OVERRIDE -p com.google.android.gms --es google_setup:final_hold_timeout 2000 </dev/null >/dev/null 2>&1; isoff setup.VpaService && log -t x6711-noauto "$(pm enable --user $U $P/$F.setup.VpaService </dev/null 2>&1 | tail -n 1)"; s=on; };;
    esac
}
clean() {
    l=$(pm list packages --user $U android.autoinstalls.config </dev/null | cut -d: -f2)
    # safety net right after the setup: what the store installed as part of the setup (reason 3). Apps chosen or restored by the owner have another reason.
    # Another user may have used the phone for weeks before this start: then only what was never opened.
    [ -n "$new" ] && for p in $(pm list packages --user $U -3 </dev/null | cut -d: -f2); do
        d=$(dumpsys package "$p"); case "$d" in *installerPackageName=$P*) ;; *) continue;; esac
        [ $U = 0 ] || echo "$d" | grep -q "^ *User $U: .*notLaunched=true" || continue
        echo "$d" | mine | grep -q 'installReason=3$' && l="$l $p"; done
    for p in $l; do log -t x6711-noauto "user $U: $p: $(pm uninstall --user $U "$p" </dev/null 2>&1 | tail -n 1)"; done
}
all() { # first = this is the start on which the first user did the setup
    for U in $(users); do
        [ "$(settings --user $U get secure user_setup_complete </dev/null)" = 1 ] || continue   # without the service a setup that still runs would hang
        if [ $U = 0 ]; then new=$first; else new=; isoff setup.VpaService || new=1; fi
        pages; clean; done; }
s=; first=
while [ "$(settings --user 0 get secure user_setup_complete </dev/null)" != 1 ]; do first=1; step; sleep 1; done   # no time limit: the phone may wait for its owner for days
all; sleep 240; all
