#!/system/bin/sh
# No apps the owner did not ask for: the Play Store installs the phone maker's list ("android.autoinstalls.config...") by itself.
# During the first setup nothing may be blocked (Google's setup waits for that service and would hang), so this waits until setup is over.
V=com.android.vending/com.google.android.finsky.setup.VpaService
clean() {
    for p in $(pm list packages android.autoinstalls.config | cut -d: -f2); do log -t x6711-noauto "$p: $(pm uninstall "$p" 2>&1 | tail -n 1)"; done
    dumpsys package com.android.vending | sed -n '/disabledComponents:/,/enabledComponents:/p' | grep -q 'setup\.VpaService' || log -t x6711-noauto "$(pm disable $V 2>&1 | tail -n 1)"
}
i=0; while [ "$(settings get secure user_setup_complete)" != 1 ]; do i=$((i + 1)); [ $i -gt 720 ] && exit 0; sleep 10; done   # at most 2 hours; the next start tries again
clean; sleep 240; clean      # the store brings the list about 90 seconds after the setup
