#!/bin/bash
# dump-dsu.sh: read-only raw backup of every phone partition (except userdata),
# taken while the phone runs a temporary rooted DSU system. Stock partitions are not mounted, so they do not change.
# Each file is checked twice: byte size against the phone, and SHA-256 computed ON THE PHONE against the copy here.
set -uo pipefail
cd "$(dirname "$0")/.."
OUT=firmware/$(date +%Y%m%d-%H%M%S)-dsu; mkdir -p "$OUT"; chmod 700 "$OUT"
log(){ echo "$*" | tee -a "$OUT/dump.log"; }
[ "$(adb shell id -u | tr -d '\r')" = 0 ] || { log "FAIL: adb is not root"; exit 1; }
[ "$(adb shell getprop ro.gsid.image_running | tr -d '\r')" = 1 ] || { log "FAIL: not running from DSU"; exit 1; }
# real partitions only: skip aliases of whole disks and userdata
adb shell 'cd /dev/block/by-name; for p in *; do t=$(readlink -f $p); echo "$p $t $(blockdev --getsize64 $t)"; done' | tr -d '\r' |
  grep -vE '^(sda|sdb|sdc|userdata|preloader_(emmc|ufs|raw)_[ab]) ' | awk '$3>0' > "$OUT/partitions.txt"
log "partitions to copy: $(wc -l < "$OUT/partitions.txt"), bytes: $(awk '{s+=$3} END{print s}' "$OUT/partitions.txt")"
adb shell 'cd /sys/block/sdc; for d in sdc*; do echo "$d $(cat $d/partition) $(cat $d/start) $(cat $d/size)"; done' | tr -d '\r' > "$OUT/sdc-layout.txt"
# phone-side hashes run in the background while copying
( adb shell 'cd /dev/block/by-name; for p in '"$(awk '{printf "%s ",$1}' "$OUT/partitions.txt")"'; do echo "$(sha256sum < $p | cut -d" " -f1)  $p.bin"; done' | tr -d '\r' > "$OUT/phone.sha256"
  adb shell 'dd if=/dev/block/sdc bs=4096 count=8 2>/dev/null | sha256sum' | awk '{print $1"  pgpt.bin"}' >> "$OUT/phone.sha256"
  n=$(( $(adb shell blockdev --getsize64 /dev/block/sdc | tr -d '\r') / 4096 - 8 ))
  adb shell "dd if=/dev/block/sdc bs=4096 skip=$n count=8 2>/dev/null | sha256sum" | awk '{print $1"  sgpt.bin"}' >> "$OUT/phone.sha256" ) &
HP=$!
bad=0
while read -r p t size; do
  adb exec-out "dd if=/dev/block/by-name/$p bs=4194304 2>/dev/null" > "$OUT/$p.bin"
  got=$(stat -c %s "$OUT/$p.bin")
  [ "$got" = "$size" ] && log "copied $p ($size)" || { log "FAIL size $p: phone=$size copy=$got"; bad=1; }
done < "$OUT/partitions.txt"
adb exec-out 'dd if=/dev/block/sdc bs=4096 count=8 2>/dev/null' > "$OUT/pgpt.bin"
n=$(( $(adb shell blockdev --getsize64 /dev/block/sdc | tr -d '\r') / 4096 - 8 ))
adb exec-out "dd if=/dev/block/sdc bs=4096 skip=$n count=8 2>/dev/null" > "$OUT/sgpt.bin"
log "waiting for phone-side hashes"; wait $HP
(cd "$OUT" && sha256sum $(awk '{print $2}' phone.sha256) > SHA256SUMS)
if diff <(sort -k2 "$OUT/phone.sha256") <(sort -k2 "$OUT/SHA256SUMS") > "$OUT/hash.diff"; then
  log "ok   all $(wc -l < "$OUT/SHA256SUMS") files match the phone byte-for-byte (SHA-256)"
else log "FAIL hash mismatch:"; cat "$OUT/hash.diff" | tee -a "$OUT/dump.log"; bad=1; fi
[ "$(wc -l < "$OUT/phone.sha256")" -ge 60 ] || { log "FAIL too few phone hashes"; bad=1; }
echo "$OUT" > firmware/LATEST-DSU
[ $bad = 0 ] && log "COPY RESULT: PASS ($OUT)" || log "COPY RESULT: FAIL ($OUT)"
exit $bad
