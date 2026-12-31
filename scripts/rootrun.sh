#!/bin/bash
# rootrun.sh SCRIPT [SECONDS]: test builds only. Runs SCRIPT as root on the phone; the script writes /data/local/tmp/<name>.out ending with END.
n=$(basename "$1" .sh); adb shell "rm -f /data/local/tmp/$n.out; : > /data/local/tmp/$n.out; chmod 666 /data/local/tmp/$n.out"; adb push "$1" /data/local/tmp/x6711-root.sh >/dev/null && adb shell setprop debug.x6711.run 1
for i in $(seq "${2:-50}"); do sleep 1; timeout 8 adb shell "tail -n 1 /data/local/tmp/$n.out" 2>/dev/null | grep -q '^END' && break; done; adb shell "cat /data/local/tmp/$n.out"
