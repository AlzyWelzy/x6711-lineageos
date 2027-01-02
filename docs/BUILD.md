# Build guide

One command does everything: it downloads the public parts, checks each one, makes your own signing keys, builds the app and the image, and packs it for the phone.

```sh
git clone https://github.com/AlzyWelzy/x6711-lineageos
cd x6711-lineageos
scripts/make.sh final
```

You need Linux on a 64-bit PC, 20 GB of free space and about 1.5 GB of downloads. Root is not needed. When the downloads are there, the build takes 2 to 3 minutes on a fast PC.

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

Most phone tests were made with the author's own variant, which has Google's apps built in. The variant you build here, with the LineageOS apps, had a shorter test on the same phone on 2 January 2027 (a `test` build): all its apps, a recorded call, camera, browser, printing, screen reader, the Settings pages of this project and a restart. A `final` build of this variant has not run on a phone yet (the author's own `final` build has); it differs only in the settings above and in less logging.

One exception to "off": if a start takes longer than 3 minutes, USB debugging opens without a question until the phone has started. This is how a phone that hangs can be rescued.

## Options

| Option | Effect |
|---|---|
| `X6711_FRONTCAM=1` | Only for a phone with a broken rear camera: the front camera answers for both, in every app. Videos filmed sideways through "rear" come out upside down, and a few old apps may show upside-down photos. After a repair, build again without the option |

Example: `X6711_FRONTCAM=1 scripts/make.sh final`

### Google's apps

You get the LineageOS apps (phone, messages, browser and so on). The Play Store is in the base image, and you can install Google's apps from it. No assistant is included: install the Google app and choose it as the default assistant. "Hey Google" may not work then.

The scripts also have an option, `X6711_GOOGLE=1`, that builds Google's apps into the system. **It does not work from this repository yet:** it needs Google's own files, which we may not publish, and small overlay packages that have no build step here.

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
