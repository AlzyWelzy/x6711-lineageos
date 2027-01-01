#!/bin/bash
# Read-only firmware dump of the X6711. Uses only printgpt / rl / r; never write, erase or unlock.
# userdata is skipped on purpose. mtkclient reports success even after short reads, so its messages
# are ignored and verify_dump.py alone decides whether the backup is good.
set -uo pipefail; export PYTHONUNBUFFERED=1
R=${X6711_ROOT:?}; PY=$R/tools/venv/bin/python; MTK=$R/tools/mtkclient/mtk.py
RUN=$R/firmware/$(date +%Y%m%d-%H%M%S); mkdir -p "$RUN/dump" "$RUN/recheck"; chmod 700 "$RUN"; cd "$RUN" || exit 1
[ "$(df --output=avail -BG "$R" | tail -1 | tr -dc 0-9)" -ge 30 ] || { echo "RESULT: FAIL need 30 GB free"; exit 1; }
[ -s "$R/info/getprop.txt" ] || { echo "STOP: first save what the running phone says: adb shell getprop > info/getprop.txt"; exit 1; }
P=nvram,nvdata,nvcfg,persist,protect1,protect2,proinfo,seccfg,para,boot_b,vendor_boot_b,init_boot_b,dtbo_b,vbmeta_b,vbmeta_system_b,vbmeta_vendor_b,lk_b
F=$(echo "$P" | tr , '\n' | sed 's|.*|recheck/&.bin|' | paste -sd,)
echo "WAITING FOR PHONE (off, both volume buttons held, then plug in)"
# One session for everything, so the phone does not have to reconnect between reads
"$PY" "$MTK" multi "printgpt;rl dump --skip userdata;r $P $F;r preloader dump/preloader_boot1.bin --parttype boot1;r preloader dump/preloader_boot2.bin --parttype boot2;r preloader recheck/preloader_boot1.bin --parttype boot1;r preloader recheck/preloader_boot2.bin --parttype boot2;reset" 2>&1 | tr '\r' '\n' | grep --line-buffered -vE '^(Progress|Read|\s*$)' | tee dump.log
[ -s dump/gpt.bin ] || { echo "RESULT: FAIL no partition table was read"; exit 2; }
python3 -I "$R/scripts/verify_dump.py" dump recheck | tee verify.txt; rc=${PIPESTATUS[0]}
bash "$R/scripts/check_super.sh" dump "$R/info/getprop.txt" b | tee -a verify.txt; [ "${PIPESTATUS[0]}" = 0 ] || rc=1
( cd dump && sha256sum -- *.bin > ../SHA256SUMS ); echo "saved in $RUN"
[ "$rc" = 0 ] && echo "FINAL: BACKUP GOOD" || echo "FINAL: BACKUP NOT GOOD, do not unlock"
echo "Phone: unplug it, then hold Power about 15 seconds. A black screen until then is normal."; exit "$rc"
