# Install guide

For the Infinix Note 30 5G, model **X6711**, only. Another model will not start with this image, even if the name is similar. Check first: *Settings > My phone*, or `adb shell getprop ro.product.model`.

Read the whole page once before you begin.

| Way | What it does | Erases your phone? | Tested? |
|---|---|---|---|
| [A. Temporary system](#a-temporary-system-try-it-first) | Runs next to the stock system. A restart can bring stock back | Unlocking does; the installation itself does not | Yes, on one phone |
| [B. Permanent system](#b-permanent-system) | Replaces the stock system | Yes | `check`, `install`, `update` and `verify`: yes, once each, with the author's own variant. `restore`: only against a simulated phone |

Start with A. Go to B only when calls, camera, Wi-Fi and everything else you need work in A.

## What you need

- A computer with Linux, and a USB cable that carries data.
- `adb` and `fastboot` (package `android-tools` or `android-sdk-platform-tools`).
- An image. This project publishes no finished image, because it would contain files of other companies. You build it with one command: [BUILD.md](BUILD.md).
- For B: the complete stock firmware for your exact build number, so that you can go back. Without it, do not do B. This guide has no tested way yet to get these files, and firmware from a download site may be another build. If you do not have files that match your build exactly, stay with A.

## Before you start

1. **Copy everything you want to keep** to another device: photos, chats, contacts. Unlocking erases the phone.
2. **Move your authenticator codes** to another device, and write down your Google password.
3. **Remove your Google account and your screen lock** from the phone. Otherwise the phone may ask for the old account after it is erased.
4. **Banking and payment apps** may refuse to run on an unlocked phone. That stays so even with the stock system.
5. Charge the battery to at least 60 %.
6. **Update the stock system to Android 14.** `adb shell getprop ro.build.version.release` must print `14`. Tested with the stock build `X6711-H333EHI-U-GL-250418V840`.

## Unlock the bootloader

1. *Settings > My phone*: tap *Build number* seven times.
2. *Settings > System > Developer options*: switch on **OEM unlocking** and **USB debugging**.
3. Connect the cable, accept the question on the phone, then:

   ```sh
   adb devices                  # must show your phone as "device"
   adb reboot bootloader
   fastboot flashing unlock     # confirm with the volume key the phone names; this erases the phone
   fastboot getvar unlocked     # must say: yes
   fastboot reboot
   ```

4. Go through the first setup, then switch on *Developer options* and *USB debugging* again.

After this the phone shows an "orange state" message at every start. That is normal.

> **Never lock the bootloader again while anything but the complete, original stock system is installed.** The phone would refuse to start, and that is very hard to repair.

## A. Temporary system (try it first)

Android can start a second system from a file ("DSU"). Your stock system and its data stay as they are.

You need about 21 GB of free space on the phone and at least 30 % battery. The phone must be running the stock system, unlocked and with the screen on.

```sh
scripts/install-dsu.sh images/rom-los24-final x6711-final.img.gz
```

The script copies the image, compares its checksum on the phone, installs it and restarts. If the phone asks whether to install, accept.

**After the first start**

1. Go through the setup. Use Wi-Fi: mobile data is off in a new system. Switch it on later in *Settings > Network & internet*.
2. Restart once more. The script already keeps the new system on. Calls only work after this extra restart.
3. Test what matters to you: calls in both directions, SMS, mobile data, Wi-Fi, Bluetooth, camera, fingerprint, GPS.

**Move between the two systems**

The commands need USB debugging switched on in the system that is running. In a `final` build it is off: switch it on in the new system as you did in stock (*Settings > About phone*, tap *Build number* seven times, then *System > Developer options*).

| You want | Do this |
|---|---|
| Keep the new system for the next starts | `adb shell gsi_tool enable` |
| Go back to stock | Without a computer: open the notification *Dynamic System Updates* and tap **Restart**. Or: `adb shell gsi_tool disable`, then restart |
| Start the new system again from stock | `adb shell gsi_tool enable`, then restart |
| Delete the new system and its data | In stock: `adb shell gsi_tool wipe` |

> **SD card joined with the phone storage?** The card is locked with a key that only the new system has. Before you delete, reinstall or update the temporary system, move the data off the card and format it as portable storage in the new system. Otherwise nobody can read the card again.

If the new system does not start: hold the power button for about 15 seconds. The phone tries the temporary system only a few times, then stock comes back.

## B. Permanent system

> **Tested on one phone only.** `install` and `update` worked there on 2 January 2027. `restore` was only tested against a simulated phone and a copy of this phone's partition table. Use it only if you have the complete stock firmware of your exact build.

Put these files of **your own** stock firmware into the folder `restore/`, with a `SHA256SUMS` file: `vbmeta_b`, `system_b`, `system_ext_b`, `product_b`, `vendor_b`, `boot_b`, `vendor_boot_b`, `dtbo_b`, `vbmeta_system_b`, `vbmeta_vendor_b` (each `.img`). The script supports slot b only and stops on slot a.

Before it erases anything, the script checks that these files are whole and, while Android runs, that they are the build of exactly this phone. So start it with Android running, not from fastboot. It needs `avbtool` for this.

1. Use the temporary system (A) for some days first. Calls in both directions must work.
2. Try the keys to fastboot once (next section), so that you know them before you need them.
3. Copy your files off the phone. Remove the Google account and the screen lock. An SD card that is joined with the phone storage must be formatted as portable storage first.
4. Look, without changing anything, then install:

   ```sh
   bash scripts/permanent.sh check
   bash scripts/permanent.sh install     # asks you to type ERASE; erases the phone
   ```

5. The first start can take 10 minutes. At the page *Hello*, **before** the setup, restart the phone once (hold Power and Volume Up). Calls need this restart, and it shows that the storage opens again.
6. After the setup, with USB debugging on: `bash scripts/permanent.sh verify`.

Do not replace the script with single `fastboot` commands. A raw, emptied `metadata` partition makes the new system lose the key of its storage at the next restart. The script writes a prepared one.

### Keys to fastboot

1. Hold Power for about 15 seconds, until the phone is off.
2. Hold Volume Up and Power until the logo appears.
3. If a robot with "No command" appears: hold Power and press Volume Up once.
4. Choose "Reboot to bootloader" or "Enter fastboot" with the volume keys, confirm with Power.
   A dark screen may already be fastboot: run `fastboot devices`.

If the system does not start, wait 10 minutes, go to fastboot with these keys, and run `bash scripts/permanent.sh restore`.

**Never do this:** lock the bootloader, use `--slot all`, use `set_active`, or write `preloader`, `lk`, `nvram`, `nvdata`, `nvcfg`, `persist`, `protect1`, `protect2`, `proinfo` or `seccfg`. Those partitions hold the start code, the IMEI and the calibration of your own phone.

## Update to a newer build

- **Temporary system:** run `scripts/install-dsu.sh` with the new image. This **erases the data of the temporary system**. The script stops when it finds your files, apps or accounts there. It does **not** look at messages, contacts and the call list: save those too. Then run it again with `FORCE=1` in front. Started from stock, it cannot look inside the temporary system, so it stops whenever there is one.
- **Permanent system:** `bash scripts/permanent.sh update`. Make the new build first: get the new source (`git pull`), keep the folder `keys/`, delete `images/rom-los24-final`, and run `scripts/make.sh final` again. The script names the build before it asks. If you kept an older build in a numbered folder (`images/rom-los24-final1`), it stops and asks you to choose one with `X6711_IMAGE=`. Your data stays. Do not do this when the new build has an older Android version or security date. This worked once on a real phone. Still copy important things from the phone first.

Nothing is installed without your tap. *Settings > System > System update* tells you that a newer version exists and what changed.

**Without a computer (from version 28, permanent system only).** When a release has an update file for the installed version, the same page shows **Download and install**. The phone writes only the changed parts into free space beside the running system, checks the whole result, and switches over at the next start. If the new version does not start three times, the phone goes back by itself. You can also go back yourself on that page until the next update.

- An update file fits only the exact image it was made from, and only when it is signed with the key in that image. **If you built your own image, the author's files do not fit it**: the phone says so and changes nothing. Make your own with `python3 scripts/make-ota.py OLD.img NEW.img 27 28 27-28.xup`, signed with your `keys/ota.pem`.
- `make-ota.py` refuses to pack parts of files that are not from this project, because Google and vendor files may not be published.
- The boot chain and the drivers are never touched.

## Back to stock

- **From A:** open the notification *Dynamic System Updates* and tap **Restart**, or run `adb shell gsi_tool disable` and restart. In stock, `adb shell gsi_tool wipe` gives the space back.
- **From B:** `bash scripts/permanent.sh restore`. This erases the phone. It also works when Android no longer starts: bring the phone to fastboot with the [keys](#keys-to-fastboot) first. Not tested on a real phone yet.

## Problems

| Problem | What to do |
|---|---|
| Calls end at once or have no sound right after the first setup, or after a factory reset | Restart once more. The phone also shows a notification with a *Restart* button |
| The setup shows "Something went wrong" at the Google sign-in | Go back one page and try again |
| The script says "phone holds things to save first" | Save the listed files, then use `FORCE=1` |
| "STOP: a temporary system with its own data is on the phone" | Start that system and save your files, or use `FORCE=1` to erase it |
| "STOP: stock Android 14 did not answer" | Check the cable and the USB debugging question on the phone. Older stock: update it to Android 14 first |
| The script says there is not enough room | Free space in the stock system |
| "This phone isn't certified" from Google Play | Register your phone at google.com/android/uncertified |
| "Open files on a computer" does not open in the browser | Many routers keep Wi-Fi devices apart ("AP isolation", "client isolation"). Switch that off in the router, or use the phone's hotspot |
| A banking app does not start | Expected on an unlocked phone; there is no fix here |
| The phone restarts into stock by itself | The temporary system failed to start, or it was not kept on: `adb shell gsi_tool enable` |
| B: the phone stays at the logo for more than 10 minutes | Go to fastboot with the [keys](#keys-to-fastboot) and run `bash scripts/permanent.sh restore` |

Please open an issue with: your build number, way A or B, the step, and the exact message. Remove phone numbers, IMEI and account names from logs before you post them.
