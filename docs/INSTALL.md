# Install guide

For the Infinix Note 30 5G, model **X6711**, only. Another model will not start with this image, even if the name is similar. Check first: *Settings > My phone*, or `adb shell getprop ro.product.model`.

Read the whole page once before you begin.

| Way | What it does | Erases your phone? | Tested? |
|---|---|---|---|
| [A. Temporary system](#a-temporary-system-try-it-first) | Runs next to the stock system. A restart can bring stock back | Unlocking does; the installation itself does not | Yes, on one phone |
| [B. Permanent system](#b-permanent-system) | Replaces the stock system | Yes | **No.** The steps follow from the partition layout; nobody has run them yet |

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

You need about 21 GB of free space on the phone. The phone must be running the stock system, unlocked and with the screen on.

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

If the new system does not start: hold the power button for about 15 seconds. The phone tries the temporary system only a few times, then stock comes back.

## B. Permanent system

> **Not tested yet.** The commands below follow from this phone's partition table. Do this only if you can restore the stock firmware yourself. If the temporary system is still installed, run `adb shell gsi_tool disable` first; step 4 removes the rest of it.

You need these files from **your own** stock firmware: `vbmeta_b.img`, `system_b.img` and `product_b.img` (and better all others). Use the build that is on your phone.

1. Start the bootloader and check the phone:

   ```sh
   adb reboot bootloader
   fastboot getvar unlocked         # yes
   fastboot getvar current-slot     # b in this example; if it says a, use _a everywhere below
   ```

2. Switch off the check of the stock system. This writes your own `vbmeta` back with the check turned off:

   ```sh
   fastboot --disable-verity --disable-verification flash vbmeta_b vbmeta_b.img
   ```

3. Make room and write the system. The image is about 3.5 GB; the stock system partition has 1 GB, so the stock `product` partition has to go:

   ```sh
   fastboot reboot fastboot                         # wait for the "fastbootd" screen
   fastboot getvar is-userspace                     # yes
   fastboot delete-logical-partition product_b-cow  # left over from an update; an error is fine if it is not there
   fastboot delete-logical-partition product_b
   fastboot flash system_b images/rom-los24-final/system.img
   ```

4. Erase the user data: `fastboot reboot recovery`, then choose *Wipe data / factory reset*, then restart.
5. The first start takes some minutes. After the setup, restart once more so that calls work.

**Never do this:** lock the bootloader, use `--slot all`, use `set_active`, or write `preloader`, `lk`, `nvram`, `nvdata`, `nvcfg`, `persist`, `protect1`, `protect2`, `proinfo` or `seccfg`. Those partitions hold the start code, the IMEI and the calibration of your own phone.

## Update to a newer build

- **Temporary system:** run `scripts/install-dsu.sh` with the new image. This **erases the data of the temporary system**. The script stops when it finds your files or apps there; save them, then run it again with `FORCE=1` in front. Started from stock, it cannot look inside the temporary system, so it stops whenever there is one.
- **Permanent system:** repeat step 3 without the two `delete` commands. Your data stays. Do not do this when the new build has an older Android version or security date. As with the rest of B, this is not tested yet.

There are no automatic updates. Do not use the update page in *Treble settings*: it would install a different image, without the changes for this phone.

## Back to stock

- **From A:** open the notification *Dynamic System Updates* and tap **Restart**, or run `adb shell gsi_tool disable` and restart. In stock, `adb shell gsi_tool wipe` gives the space back.
- **From B:** this erases the phone.

  ```sh
  adb reboot bootloader
  fastboot flash vbmeta_b vbmeta_b.img
  fastboot reboot fastboot
  fastboot flash system_b system_b.img
  fastboot create-logical-partition product_b 0
  fastboot flash product_b product_b.img
  fastboot reboot recovery          # Wipe data / factory reset, then restart
  ```

## Problems

| Problem | What to do |
|---|---|
| Calls end at once or have no sound right after the first setup | Restart once more |
| The script says "phone holds things to save first" | Save the listed files, then use `FORCE=1` |
| "STOP: a temporary system with its own data is on the phone" | Start that system and save your files, or use `FORCE=1` to erase it |
| "STOP: stock Android 14 did not answer" | Check the cable and the USB debugging question on the phone. Older stock: update it to Android 14 first |
| The script says there is not enough room | Free space in the stock system |
| "This phone isn't certified" from Google Play | Register your phone at google.com/android/uncertified |
| "Open files on a computer" does not open in the browser | Many routers keep Wi-Fi devices apart ("AP isolation", "client isolation"). Switch that off in the router, or use the phone's hotspot |
| A banking app does not start | Expected on an unlocked phone; there is no fix here |
| The phone restarts into stock by itself | The temporary system failed to start, or it was not kept on: `adb shell gsi_tool enable` |
| B: the phone stays at the logo for more than 10 minutes | Hold power and volume up, choose recovery, erase user data again. If that does not help, go back to stock |

Please open an issue with: your build number, way A or B, the step, and the exact message. Remove phone numbers, IMEI and account names from logs before you post them.
