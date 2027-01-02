# LineageOS 24 (Android 17) for the Infinix Note 30 5G (X6711)

A custom ROM for one phone, made from source code and a public LineageOS 24 system image. You build it yourself with one command and can try it next to your stock system.

> **Status: in testing.** It is permanently installed on one phone (the author's own variant, since 2 January 2027), and was updated there once from version 26 to 27 with apps, account and data kept. Going back to stock has not been tried on a real phone yet.
>
> Most phone tests were made with the author's own variant, which has Google's apps built in. The variant you build here, with the LineageOS apps, had a shorter test on the same phone on 2 January 2027 (a `test` build): all its apps, a recorded call, camera, browser, printing, screen reader, the Settings pages of this project and a restart.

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
| Gaming | A profile per game: power level, sharpness, screen speed, heat plan, direct power, gesture lock, palm guard, quiet background, sound sliders, clearer footsteps and voices, network check, floating panel, message list, past games with frame rates | Measured with SuperTuxKart 1.5: 27 frames per second at full sharpness, 39 at 80 %, 47 at 70 %, 57 at 60 %. The power level made no difference there, because the graphics chip is the limit. Game mode is on from the first start, with level Maximum and 70 % sharpness; six very heavy open worlds (Genshin Impact, Honkai Star Rail, Zenless Zone Zero, Wuthering Waves, NTE, Ananta) start at 60 %, which was not tried with these games. Everything can be changed per game or switched off. An app that does not call itself a game keeps full sharpness |
| Gaming | Hold a volume key for microphone off, last 30 seconds, picture, music or a touch pause; find the best setting for a game by measuring it | Tested with a real game, also with a phone call in the middle |
| Gaming | Any app in a small window over the game; "I am playing" text to callers | Windows tested; the text is built, not tried with a real call |
| SD card | Automatic copy, encrypted app backup with undo, locked folder, files over Wi-Fi, card test, apps on the card | Backup, restore, undo, files over Wi-Fi and card test: tested. Joining the card with the phone's storage: tested with one real card; not advised with a slow card |
| Everyday | Routines (time, Wi-Fi, Bluetooth, charger, battery, app) that change settings and give them back. A call, a game or a ringing alarm goes first | Tested with app, charger, low battery, time and Wi-Fi; Bluetooth built |
| Everyday | Keep messages that were deleted by the sender, behind the fingerprint or PIN; important messages ring on a silent phone; old screenshots to the bin; animation speed; music goes on beside another app; hotspot data limit; battery diary | Tested |
| Everyday | Remove apps you do not use, with or without their data | Tested |
| Everyday | Phone as touchpad and keyboard over Bluetooth | Built |
| Everyday | App timers, daily mobile data limit, favourites always ring, quiet calls from unknown numbers, missed call reminder, full before the alarm, sleep timer | Built |
| Updates | *Settings > System > System update*: shows a newer version and what changed, once a day on Wi-Fi with a notification (on; can be switched off). Downloads and installs it without a computer when a release has a file for your exact image; the version before stays on the phone. It reads the public file [updates.json](updates.json) and the release files, and sends nothing about you or the phone | Page and check tested on the phone; installing without a computer tested on one phone (28 to 29, from this site); going back and the automatic way back tested with test builds |
| Backup | *Settings > System > Backup to a file*: contacts, messages, the call list and feature settings in one file, locked with your password. Restoring adds only what is missing | Save, wrong password and restoring a call tested on one phone; messages only on the computer so far |
| Phone check | *Settings > System > Phone check*: shows problems in plain words, for example full storage, a weak charger or apps that crashed. Runs only while the page is open | Tested on one phone |
| Privacy | App lock, theft and SIM alarm, no power menu while locked, two WhatsApp accounts | Built |
| Privacy | Ad blocking in all apps, automatic restart, nothing runs while the switches are off | Tested |
| Speed | Faster file access (140 to 690 MB/s on the test phone), system apps compiled once after the setup, a small clock floor for the app on screen: late pictures while scrolling Settings fell from 5-14 % to 0-2 % | Tested |
| Cleanup | Unused system modules, partner tracking and usage statistics removed; neither the phone maker's app list nor the Play Store's own choice is installed during the setup | Tested with a complete online setup without an account |

"Built" means: it compiles, its laptop tests pass and its page opens on the phone, but nobody has proven the effect in daily use.

## What is removed

Taken out of the LineageOS base image: Android Auto, Family Link, Digital Wellbeing, the Google app (so there is no assistant until you install one), Seedvault and the other backup parts, the phone as a webcam, Exchange sync, feedback and diagnostics apps, the Treble settings app, screen savers and the Easter egg. Most of the Google ones can be installed from the Play Store. The screen reader (TalkBack) and printing stay.

## Folders

| Path | Content |
|---|---|
| `scripts/make.sh` | Everything from the source code to the packed image |
| `scripts/build-los24.py` | Changes the base image, offline and without root |
| `scripts/install-dsu.sh` | Installs a build as the temporary system |
| `scripts/compare_images.py` | Lists every difference between two images |
| `scripts/dump-*.sh`, `scripts/verify_dump.py` | The author's own backup scripts, for reading. They need things this repository does not set up: `X6711_ROOT`, mtkclient and `info/getprop.txt` (`dump-firmware.sh`), or a temporary system with root over adb (`dump-dsu.sh`) |
| `work-plan/extras` | The system app behind the Settings switches, and its root helper scripts |
| `work-plan/w11-features` | Overlays for two copies of an app and the real battery size |
| `work-plan/w9-phone`, `w9-apps` | Permissions and overlays for Google's apps as system apps; not usable from this repository yet |
| `work-plan/volume`, `w8-perf`, `w8-clean`, `w12-fixes`, `camera` | Call volume, app compilation, cleanup, partner apps, front camera in place of a broken rear one |

## Call recording

The other person gets no signal that a call is recorded. In many countries you must tell them, or get their consent, before you record. Check the law where you live. You are responsible for how you use it, and you can switch it off in *Settings*.

## Help

Open an issue with your build number, what you did and the exact message. Remove phone numbers, IMEI and account names from logs first.

## Credits

Built on [LineageOS](https://lineageos.org), the [Android Open Source Project](https://source.android.com), the [TrebleDroid](https://github.com/TrebleDroid) GSI work and the [LineageOS 24 GSI builds](https://github.com/3Rr0rExE404/LineageOS_gsi) by 3Rr0rExE404.

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for the parts that come from other projects.
