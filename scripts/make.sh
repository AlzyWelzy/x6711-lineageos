#!/bin/bash
# make.sh test|final : everything from the source code to a packed image, in one go.  Result: images/rom-los24-<mode>/
#   final = for a phone you carry around: USB debugging off until you allow it, no root helper.
#   test  = for measuring only: USB debugging and a root helper are OPEN to anyone who holds the phone.
# X6711_GOOGLE=1     use Google Phone, Messages, Chrome ... (not possible from the public repository, see docs/BUILD.md); default: LineageOS apps
# X6711_FRONTCAM=1   camera app opens the front camera first (for phones with a broken rear camera)
set -euo pipefail; M="${1:-}"; case "$M" in test|final) ;; *) sed -n 2,6p "$0"; exit 1;; esac
export X6711_ROOT="${X6711_ROOT:-$(cd "$(dirname "$0")/.." && pwd)}" X6711_GOOGLE="${X6711_GOOGLE:-0}" X6711_FRONTCAM="${X6711_FRONTCAM:-0}"; cd "$X6711_ROOT"; X6711_EXTRAS="$X6711_ROOT/work-plan/extras"; export X6711_EXTRAS
PATH="$PATH:/usr/sbin:/sbin"; export PATH   # Debian keeps debugfs and others there
[ "$X6711_GOOGLE" = 0 ] || [ -f work-plan/w9-phone/rom/X6711GooglePhoneOverlay.apk ] || { echo "STOP: X6711_GOOGLE=1 does not work from the public repository yet (docs/BUILD.md)"; exit 1; }
miss=""; for t in python3 java javac debugfs dumpe2fs e2fsck resize2fs avbtool curl unzip openssl sha256sum adb; do command -v $t >/dev/null || miss="$miss $t"; done; command -v 7z >/dev/null || command -v bsdtar >/dev/null || miss="$miss 7z"
[ -z "$miss" ] || { echo "STOP: install these programs first:$miss  (package names: docs/BUILD.md)"; exit 1; }
python3 -c 'import sys; sys.exit(sys.version_info < (3, 11))' || { echo "STOP: Python 3.11 or newer is needed"; exit 1; }
O="images/rom-los24-$M"; [ ! -e "$O" ] || { echo "STOP: $O is already there; move it away or delete it first"; exit 1; }
[ "$(df -Pk . | awk 'NR==2{print int($4/1048576)}')" -ge 20 ] || { echo "STOP: 20 GB of free space are needed"; exit 1; }
bash scripts/get-parts.sh
if [ ! -f keys/x6711-avb.pem ]; then echo "make your own signing keys (keep the folder keys/ private and never lose it)"; mkdir -p keys; chmod 700 keys; umask 077
  openssl genrsa -out keys/x6711-avb.pem 2048 2>/dev/null; openssl req -x509 -newkey rsa:2048 -nodes -keyout keys/app.pem -out keys/x6711-app.x509.pem -days 10950 -subj "/CN=X6711 ROM apps" 2>/dev/null
  openssl pkcs8 -topk8 -inform PEM -outform DER -nocrypt -in keys/app.pem -out keys/x6711-app.pk8; rm keys/app.pem; umask 022; fi
echo "== the settings app"; python3 work-plan/w11-features/merge.py --build work-plan/extras
if [ "$X6711_FRONTCAM" != 0 ]; then echo "== the camera app"; mkdir -p work-plan/camfront/orig work-plan/camfront/tmp; debugfs -R "dump /system/product/app/Aperture/Aperture.apk work-plan/camfront/orig/Aperture.apk" images/los24-a17-bgN4/x/system.img 2>/dev/null; python3 work-plan/camfront/build.py; fi
echo "== the system image"; python3 scripts/build-los24.py "$M" | tail -n 1
echo "== pack"; python3 scripts/mkgz.py "$O/system.img" "$O/x6711-$M.img.gz"; (cd "$O"; sha256sum "x6711-$M.img.gz" >> SHA256SUMS; rm -rf work; cat SHA256SUMS)
echo "DONE. Try it as a temporary system first:  scripts/install-dsu.sh $O x6711-$M.img.gz   (docs/INSTALL.md)"
