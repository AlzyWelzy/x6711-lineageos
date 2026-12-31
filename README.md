# LineageOS 24 (Android 17) for the Infinix Note 30 5G (X6711)

Scripts and source code that turn a generic LineageOS 24 system image (GSI) into a build for one phone: the Infinix Note 30 5G, model X6711 (MediaTek MT6833, 8 GB RAM, Android 12 vendor partition).

> **Status: in testing.** It runs as a temporary system (DSU) next to the stock system. There is no finished image to download. The parts marked "not proven" below still need testing.

> **Warning.** This is for people who can already recover a MediaTek phone. Flashing can erase your data or stop the phone from starting. Banking and payment apps may refuse to run on an unlocked phone. Never lock the bootloader again while a custom system is installed. You use this at your own risk.

## What it changes

| Area | Change | State |
|---|---|---|
| Calls | Works with the phone's own modem library, so VoLTE calls connect | Tested on one network |
| Calls | Louder received voice, with 15 volume steps | Built; loudness not proven |
| Call recording | Optional recording of SIM and internet calls, saved on the phone | SIM: saving works, both voices not proven. Internet calls: not proven |
| Battery | Direct power (run from the charger and rest the battery) and a charge limit | Tested; limit during sleep not proven |
| Screen | Full backlight range; on the generic image, full brightness used only 6 % of it | Tested |
| Storage | Faster file access: reading went from 140 to 690 MB/s on the test phone | Tested |
| SD card | Automatic copy of new files to the card | Tested in simulation |
| Settings | Every switch sits on the normal Settings page it belongs to | Tested |
| Cleanup | Removes unused system modules, partner tracking and usage statistics | Built, not started on a phone yet |

The switches are drawn by Android's own Settings app. There is no separate "extras" menu.

## What is not here

These files belong to other companies or are private to a device, so you must supply them yourself:

- the LineageOS 24 GSI image (`images/los24-a17-bgN4/x/system.img`)
- the MediaTek IMS app, signed with the TrebleDroid key (`images/parts/ims-mtk-u-resigned.apk`), needed for VoLTE
- the vendor compatibility matrix for level 5 (`images/parts/compatibility_matrix.5.xml`)
- stock firmware, backups and signing keys

## Folders

| Path | Content |
|---|---|
| `scripts/build-los24.py` | Builds the image offline, without root |
| `scripts/compare_images.py` | Lists every difference between two images |
| `scripts/install-dsu.sh` | Installs a verified build as the temporary system |
| `scripts/dump-*.sh`, `scripts/verify_dump.py` | Back up the firmware and check the backup |
| `work-plan/extras` | System app with the Settings switches, plus its root helper scripts |
| `work-plan/builtinrec` | Adds automatic recording to the LineageOS Phone app |
| `work-plan/camfront` | Opens the front camera first (the test phone has a dead rear camera) |
| `work-plan/volume`, `w8-perf`, `w8-clean` | Call volume, app compilation and cleanup parts |

## Building

You need Linux with Python 3.11 or newer, `e2fsprogs`, `avbtool`, `adb`, a JDK, Android SDK 37 (platform and build tools) and smali/baksmali 3.0.10. The SDK and smali are expected under `work-plan/builtinrec/dl`; the exact paths are at the top of each `build.py`.

1. Tell the scripts where the project is:

   ```sh
   export X6711_ROOT="$PWD"
   ```

2. Create your own keys: `keys/x6711-avb.pem` (RSA 2048, signs the image) and `keys/x6711-app.pk8` with `keys/x6711-app.x509.pem` (signs the apps). Never publish them.

3. Extract `Dialer.apk` and `Aperture.apk` from the GSI into `work-plan/builtinrec/orig` and `work-plan/camfront/orig`.

4. Build the apps, then the image:

   ```sh
   python3 work-plan/extras/build.py
   python3 work-plan/builtinrec/build.py
   python3 work-plan/camfront/build.py
   python3 scripts/build-los24.py test
   ```

`test` builds leave USB debugging and a root helper **open to anyone with access to the phone**. They are for measuring only. Use `final` for a phone you carry around.

## Installing

Always try a build as a temporary system first. Back up your firmware, compress the image with `scripts/mkgz.py`, then run `scripts/install-dsu.sh`. The stock system stays untouched: `adb shell gsi_tool disable` and a restart bring it back. Each installation erases the data of the temporary system, not of the stock one. The first start needs one extra restart before calls work.

## Call recording

Recording gives the other person no signal. In many countries you must tell them, or get their consent, before you record. Check the law where you live; you are responsible for how you use it.

## Credits

Built on [LineageOS](https://lineageos.org), the [Android Open Source Project](https://source.android.com) and the [TrebleDroid](https://github.com/TrebleDroid) GSI work.

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for the parts that come from other projects.
