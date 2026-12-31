# Build guide

One command does everything: it downloads the public parts, checks each one, makes your own signing keys, builds the app and the image, and packs it for the phone.

```sh
git clone https://github.com/AlzyWelzy/x6711-lineageos
cd x6711-lineageos
scripts/make.sh final
```

You need Linux on a 64-bit PC, 20 GB of free space and about 1.5 GB of downloads. Root is not needed. When the downloads are there, the build takes about a minute on a fast PC.

## Programs

| System | Command |
|---|---|
| Arch | `sudo pacman -S python jdk-openjdk e2fsprogs android-tools 7zip unzip openssl curl` |
| Debian, Ubuntu | `sudo apt install python3 default-jdk e2fsprogs android-sdk-libsparse-utils avbtool adb fastboot 7zip unzip openssl curl` |
| Fedora | `sudo dnf install python3 java-latest-openjdk-devel e2fsprogs android-tools 7zip unzip openssl curl` |

Package names can differ between versions. `make.sh` stops and names every program that is missing. On Arch and Fedora, `avbtool` can come from a separate package. Python must be 3.11 or newer.

## `final` or `test`

| | `final` | `test` |
|---|---|---|
| Use | A phone you carry around | Measuring and developing, at home |
| USB debugging | Off until you switch it on | **Open to anyone who holds the phone** |
| Root helper (`scripts/rootrun.sh`) | No | **Yes, open** |

So far only `test` builds have run on a phone. `final` differs only in the settings above and in less logging.

## Options

| Option | Effect |
|---|---|
| `X6711_FRONTCAM=1` | The camera app opens the front camera first. For phones with a broken rear camera |
| `X6711_GOOGLE=1` | Google Phone, Messages, Contacts, Chrome, Gboard, Photos and others instead of the LineageOS apps |

Example: `X6711_FRONTCAM=1 scripts/make.sh final`

### Build with the Google apps

Google does not allow others to publish its apps, so they are not here. Without this option you get the LineageOS apps; the Play Store is in the base image either way, and you can install Google's apps from it.

With this option the apps are part of the system, and Google Phone is the call screen from the first start. You supply the files in these folders:

- `work-plan/w9-phone/rom/app/`: `GoogleDialer`, `PrebuiltBugle` (Messages), `GoogleContacts`
- `work-plan/w9-apps/rom/app/`: `CalculatorGooglePrebuilt`, `CalendarGooglePrebuilt`, `Chrome`, `FilesPrebuilt`, `GboardPrebuilt`, `Photos`, `PrebuiltDeskClockGoogle`, `WebViewGoogle`, `YouTubeMusicPrebuilt`

`SHA256SUMS` in both `rom` folders names each file and the version that was tested. Other versions stop the build on purpose: a wrong permission list can keep a phone from starting.

## Where the parts come from

| Part | Source |
|---|---|
| Base image: LineageOS 24 GSI, `bgN4`, 21 Dec 2026 | GitHub, 3Rr0rExE404/LineageOS_gsi |
| MediaTek calling app, needed for VoLTE | treble.phh.me (TrebleDroid) |
| Android SDK 37: platform and build tools | dl.google.com |
| smali and baksmali 3.0.10 | GitHub, baksmali/smali |

`scripts/get-parts.sh` holds the address and the SHA-256 value of each file. A file with another checksum stops the build.

## Your keys

The first build makes your own signing keys in `keys/`. Keep this folder private, and keep a copy: without the same keys, a later build cannot update your phone without erasing it.

## Check a build

```sh
avbtool verify_image --image images/rom-los24-final/system.img
python3 scripts/compare_images.py images/los24-a17-bgN4/x/system.img images/rom-los24-final/system.img /tmp/compare
```

The second command lists every file that differs from the base image. Its last argument is a folder for its notes. It ends with `COMPARE: FAIL` unless you also give it a list of expected changes; here only the list matters.

Next: [INSTALL.md](INSTALL.md).
