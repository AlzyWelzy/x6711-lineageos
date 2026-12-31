#!/bin/bash
# get-parts.sh : download the public files the build needs and check each one (about 1.5 GB). Files that are already there and correct are kept.
set -eu; R="${X6711_ROOT:-$(cd "$(dirname "$0")/.." && pwd)}"; D="$R/downloads"; mkdir -p "$D" "$R/images/parts" "$R/images/los24-a17-bgN4/x" "$R/work-plan/builtinrec/dl/smali" "$R/work-plan/builtinrec/dl/sdk/b" "$R/work-plan/builtinrec/dl/sdk/p"
get(){ # NAME SHA256 URL
  if [ -f "$D/$1" ] && echo "$2  $D/$1" | sha256sum -c --quiet 2>/dev/null; then echo "have  $1"; return; fi
  echo "load  $1"; curl -fL --retry 3 -C - -o "$D/$1.part" "$3" || { rm -f "$D/$1.part"; curl -fL --retry 3 -o "$D/$1.part" "$3"; }
  echo "$2  $D/$1.part" | sha256sum -c --quiet || { rm -f "$D/$1.part"; echo "STOP: $1 is not the file this build was tested with ($3)."; exit 1; }
  mv "$D/$1.part" "$D/$1"; }
G=https://dl.google.com/android/repository; S=https://github.com/baksmali/smali/releases/download/3.0.10
get system-bgN4-2026.12.21.7z 3e6c87d91f25bf13cbd9b9d2cee8371e3ae566888b2c56fe45f6e46308fb07ba https://github.com/3Rr0rExE404/LineageOS_gsi/releases/download/24.0-2026.12.21/system-bgN4-2026.12.21.7z
get ims-mtk-u-resigned.apk 2ea638def3891b3105f16ea0151a36b1295f24349ff61ac4ea5929fe3650b04e https://treble.phh.me/ims-mtk-u-resigned.apk
get platform-37.0_r02.zip 840b23e827f96e64aea4c89a1194aac3dc5f6bad37edb231c5c795d890330e8d $G/platform-37.0_r02.zip
get build-tools_r37_linux.zip 01af179347cbcd9c208b7f8171f7b21f6dd1d2f85bcd15e88caa51d5d7b86060 $G/build-tools_r37_linux.zip
get smali.jar 32fa0e88a6c397b3922201adf5f3e534fbaed5a663c71d0c558c3ddce0af844a $S/smali-3.0.10-fat-release.jar
get baksmali.jar 37ae4a41a8886e15c20b8362fa4250f96bbdb55e1a608199ad8b5dff068b588f $S/baksmali-3.0.10-fat-release.jar
I="$R/images/los24-a17-bgN4/x"; [ -f "$I/system.img" ] || { echo "unpack the base image"; mkdir -p "$I.part"; if command -v 7z >/dev/null; then 7z x -y -o"$I.part" "$D/system-bgN4-2026.12.21.7z" >/dev/null; else bsdtar -xf "$D/system-bgN4-2026.12.21.7z" -C "$I.part"; fi
  f=$(find "$I.part" -name '*.img' | head -n 1); [ -n "$f" ] || { echo "STOP: no image in the archive"; exit 1; }; mv "$f" "$I/system.img"; rm -rf "$I.part"; }
echo "315b81cdf16a78e3175ffbab02685dcc9774f79d3c9840adeae3a1fbc1cd17be  $I/system.img" | sha256sum -c --quiet || { echo "STOP: base image is damaged, delete $I/system.img and start again"; exit 1; }
cp -f "$D/ims-mtk-u-resigned.apk" "$R/images/parts/"; cp -f "$D/smali.jar" "$D/baksmali.jar" "$R/work-plan/builtinrec/dl/smali/"
K="$R/work-plan/builtinrec/dl/sdk"; [ -f "$K/p/android-37.0/android.jar" ] || unzip -q -o "$D/platform-37.0_r02.zip" -d "$K/p"; [ -x "$K/b/android-37.0/aapt2" ] || unzip -q -o "$D/build-tools_r37_linux.zip" -d "$K/b"
[ -s "$R/images/parts/compatibility_matrix.5.xml" ] || { echo "STOP: images/parts/compatibility_matrix.5.xml is missing, it belongs to this repository"; exit 1; }
echo "ALL PARTS READY"
