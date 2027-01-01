# LineageOS 24 (Android 17) for the Infinix Note 30 5G (X6711)

A custom ROM for one phone, made from source code and a public LineageOS 24 system image. You build it yourself with one command and can try it next to your stock system.

> **Status: in testing.** It runs as a temporary system on one phone. The permanent installation has not been tried yet.

> **Warning.** Unlocking erases the phone. Banking and payment apps may refuse to run on an unlocked phone. Never lock the bootloader again while a custom system is installed. You use this at your own risk.

## Start here

1. [Build guide](docs/BUILD.md): `scripts/make.sh final`
2. [Install guide](docs/INSTALL.md): unlock, try as a temporary system, permanent installation, updates, and the way back to stock

There is no finished image to download, because it would contain files of other companies.

## What it adds

Every switch sits on the normal Settings page it belongs to, and Settings search finds it. There is no separate "extras" menu. Optional features are off until you switch them on, unless the table says otherwise.

| Area | Features | State |
|---|---|---|
| Calls | VoLTE through the phone's own modem library | Tested on one network |
| Calls | Louder received voice (on), smart ringing, spoken caller name | Built |
| Call recording | Phone calls and WhatsApp calls, saved on the phone (on) | Phone calls: the received voice is recorded; your own voice is not proven. WhatsApp: tested with a simulated call, also from a second copy of the app |
| Screen | Full backlight range; the generic image uses only 6 % of it | Tested |
| Battery | Run from the charger and rest the battery, charge limit, battery health, charging alerts | Direct power and limit tested |
| Gaming | A profile per game: screen speed, heat plan, direct power, gesture lock, palm guard, quiet background, sound sliders, network check, floating panel, earbuds stay in music quality, message list, stay on one network, cool down before charging, wipe pause | Speed-up, 120 Hz, direct power, holding back other apps and message line: switch on and off correctly on the phone. Gain in real games not measured |
| SD card | Automatic copy, encrypted app backup with undo, locked folder, files over Wi-Fi, card test, apps on the card | Backup, restore, undo, files over Wi-Fi and card test: tested. Joining the card with the phone's storage: only on a virtual card |
| Everyday | App timers, daily mobile data limit, favourites always ring, quiet calls from unknown numbers, missed call reminder, full before the alarm, sleep timer | Built |
| Privacy | App lock, theft and SIM alarm, no power menu while locked, two WhatsApp accounts | Built |
| Privacy | Ad blocking in all apps, automatic restart, nothing runs while the switches are off | Tested |
| Speed | Faster file access (140 to 690 MB/s on the test phone), apps compiled once after the setup | Tested |
| Cleanup | Unused system modules, partner tracking and usage statistics removed; neither the phone maker's app list nor the Play Store's own choice is installed during the setup | Tested with a complete online setup without an account |

"Built" means: it compiles, its laptop tests pass and its page opens on the phone, but nobody has proven the effect in daily use.

## Folders

| Path | Content |
|---|---|
| `scripts/make.sh` | Everything from the source code to the packed image |
| `scripts/build-los24.py` | Changes the base image, offline and without root |
| `scripts/install-dsu.sh` | Installs a build as the temporary system |
| `scripts/compare_images.py` | Lists every difference between two images |
| `scripts/dump-*.sh`, `scripts/verify_dump.py` | The author's own backup scripts. They need extra tools (mtkclient) that this repository does not set up |
| `work-plan/extras` | The system app behind the Settings switches, and its root helper scripts |
| `work-plan/w11-features` | Overlays for two copies of an app and the real battery size |
| `work-plan/w9-phone`, `w9-apps` | Permissions and overlays for Google's apps as system apps; not usable from this repository yet |
| `work-plan/volume`, `w8-perf`, `w8-clean`, `w12-fixes`, `camfront` | Call volume, app compilation, cleanup, partner apps, front camera first |

## Call recording

The other person gets no signal that a call is recorded. In many countries you must tell them, or get their consent, before you record. Check the law where you live. You are responsible for how you use it, and you can switch it off in *Settings*.

## Help

Open an issue with your build number, what you did and the exact message. Remove phone numbers, IMEI and account names from logs first.

## Credits

Built on [LineageOS](https://lineageos.org), the [Android Open Source Project](https://source.android.com), the [TrebleDroid](https://github.com/TrebleDroid) GSI work and the [LineageOS 24 GSI builds](https://github.com/3Rr0rExE404/LineageOS_gsi) by 3Rr0rExE404.

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for the parts that come from other projects.
