#!/bin/bash
# check_super.sh DUMP_DIR GETPROP_FILE [SLOT]: compare the dump with the phone's own verified-boot values.
set -uo pipefail
D=$(realpath "$1"); G=$(realpath "$2"); s=${3:-b}; W=$(dirname "$D")/avb; mkdir -p "$W/links" "$W/parts"; bad=0
prop(){ sed -n "s/^\[$1\]: \[\(.*\)\]\r\?$/\1/p" "$G"; }
for f in "$D"/*_"$s".bin; do n=$(basename "$f" "_$s.bin"); ln -sf "$f" "$W/links/$n.bin"; done
want=$(prop ro.boot.vbmeta.digest); got=$(cd "$W/links" && avbtool calculate_vbmeta_digest --image vbmeta.bin 2>&1 | tail -1)
[ -n "$want" ] && [ "${want,,}" = "${got,,}" ] && echo "ok   vbmeta digest matches the running phone" || { echo "FAIL vbmeta digest: phone=$want dump=$got"; bad=1; }
one(){ p=$1; lpunpack --slot="$2" --partition="${p}_$s" "$D/super.bin" "$W/parts" >/dev/null 2>&1; i=$W/parts/${p}_$s.img
  [ -s "$i" ] || { echo "FAIL $p: not in super"; return 1; }
  want=$(prop "partition.$p.verified.root_digest"); got=$(avbtool info_image --image "$i" 2>/dev/null | awk '/Root Digest:/{print $3; exit}')
  [ -n "$want" ] && [ "${want,,}" = "${got,,}" ] || { echo "FAIL $p: root digest phone=$want dump=$got"; return 1; }
  l=$W/verify_$p; mkdir -p "$l"; ln -sf "$i" "$l/$p.img"
  (cd "$l" && avbtool verify_image --image "$p.img" >"$W/$p.log" 2>&1) && echo "ok   $p: every block matches the phone's root digest" || { echo "FAIL $p: $(tail -1 "$W/$p.log")"; return 1; }; }
n=$([ "$s" = b ] && echo 1 || echo 0); pids=()
for p in system system_ext product vendor; do one "$p" "$n" & pids+=($!); done
for i in "${pids[@]}"; do wait "$i" || bad=1; done
[ $bad = 0 ] && echo "SUPER RESULT: PASS" || echo "SUPER RESULT: FAIL"; exit $bad
