# Pixel Watch 5 software on the Samsung Galaxy Watch 6

An experimental port of Google's Pixel Watch 5 system (Wear OS, Android 17) to the 40 mm Bluetooth Galaxy Watch 6 (SM-R930, `s5e5515`).
Pixel's `system`, `system_ext` and `product` run on Samsung's kernel and `vendor`. Small programs and libraries in this repository translate between the two.

> **State: works on one watch, in daily use. This repository alone is not enough to build an image.**
> The build system makes all images from the original firmware with one command, but you must supply the firmware:
> [Building](#building). Images made this way match the ones made the old way file by file, but have not been started on a watch yet.

Not affiliated with or endorsed by Google, Samsung or Fitbit. Their names are used only to say what this works with.

## Before you think about flashing

- It can leave the watch unable to start, and installing it erases the watch. Only the SM-R930 was ever tried.
- **Fall detection and car crash detection do not work.** Do not rely on this watch in an emergency.
- Health values are not medical values. ECG and body response do not work.
- **The debug parts open the watch:** adb over Wi-Fi and a root shell (loopback only, with a token). They are only in builds made with `--debug`. Do not use such a build as your everyday watch on networks you don't trust.
- Hey Google, Raise to talk and payments do not work.

## What works

Start and setup, touch, buttons, sound, vibration, notifications, always-on display, automatic brightness, Wi-Fi, Bluetooth, NFC as a card, GPS (tested standing still),
heart rate, steps, sleep and night blood oxygen. Not checked or incomplete: workouts, zone minutes, skin temperature.

## What is in here

| Path | Content |
|---|---|
| `src/bridge/shim` | Java added to Android's `wear-service.jar`: gives Pixel's health software what the Pixel's own chip would (zone minutes, energy, heart rate, heat limit, battery age) |
| `src/bridge/auto` | records the night from Samsung's sensor chip and reports falling asleep and waking |
| `src/bridge/sleep`, `spo2` | turn those recordings into sleep and blood oxygen records |
| `src/bridge/hub` | stand-in for Android's context hub, for automatic Bedtime |
| `src/power/aod` | lets the processor sleep during the always-on display; also builds `wear-service.jar` |
| `src/devstate`, `src/sensor_xlate`, `src/hr_keep` | touch chip state, tilt sensor translation, wrist detector |
| `src/bt_offload` | Bluetooth audio through Samsung's audio chip |
| `src/overlays`, `src/bright` | two resource overlays (the power figures are read from Samsung's firmware during the build) and the brightness curve |
| `src/clockfix`, `src/gps_fix`, `src/data_fix`, `tools/dexpatch` | small patches applied to files you supply yourself |
| `engine` | the build system: `unpack.py` prepares the firmware, `build.py` makes the images, `compare.py` compares two builds file by file |
| `targets/r930` | this watch: checksums of the original firmware, partitions, boot image |
| `targets/r930/patches` | the changes to the firmware for this watch, one folder per topic, with the start scripts and settings they install |
| `tools` | wireless flasher for Samsung's download mode, root shell client, SELinux policy compile check |
| `tests` | test programs for the watch, the start script tests (`boot`) and `run_public.sh` |

Notes such as "HANDOFF 34.16" in comments point to a private work log that is not published.

## Building

You need about 30 GB of free space, and:

- **Tools:** Python 3.11 or newer, Java, the Android SDK build tools 36, platform 37.0 and NDK 28 (in `~/Android/Sdk`), smali and baksmali, e2fsprogs,
  erofs-utils, patchelf, lz4, mkbootimg, and simg2img, lpunpack and lpmake from Android's tools.
- **The firmware, from its makers**, in exactly these versions:
  - Samsung's for the SM-R930, version `R930XXS2CZF5`: the `AP_...tar.md5` file, into `firmware/samsung`.
  - Google's images for the Pixel Watch 5 (`godric_btwifi`, bootloader `goteria-6.08-16627526`): the zip file as it is, into `firmware/pixel5`.

Then:

    python3 -I engine/unpack.py r930
    python3 -I engine/build.py r930 build/out --package

The first command takes the needed images out of the packages, compares them with the known checksums and unpacks them into folders. The second makes all
images in about 30 seconds and packs them for the flasher (`AP_R930_PW5.tar.md5`). It never flashes anything. The same input gives the same images. It
stops if an original has another checksum, if a text or byte to be changed is not where it should be, or if an image differs from the originals in anything
a patch does not declare.

The first build makes `secrets/overlay.jks`, the key that signs two small packages in the image. Keep it: another key gives another `product` image.

### Debug kit

Off unless you ask for it with `--debug`. It adds a start-up log on the cache partition, adb over Wi-Fi that stays on, a root shell and a rescue Wi-Fi for
a watch that does not finish starting. It needs three files of yours in `secrets`:

- `adb_keys`: the public adb keys that may connect (your `~/.android/adbkey.pub`)
- `shell_token`: a long random word, the password of the root shell (`tools/rsh.py` sends it)
- `wpa.conf`: a wpa_supplicant configuration for a hotspot named `r930dbg` on your computer

**Whoever has the token and an adb key has root on the watch.**

### Installing

Not described here yet. The package contains no `userdata`; a watch that comes from Samsung's system needs more steps than flashing it.

## Code format

One standard formatter per language, listed in `.githooks/format.py`: clang-format with Android's style (C, Java), ruff (Python), shfmt with Google's style
(shell), taplo (TOML). Turn the commit check on once per clone, it refuses unformatted code:

    git config core.hooksPath .githooks
    .githooks/format.py --fix

## Tests without a watch

    bash tests/run_public.sh <new work dir>

Needs a C compiler, Java 17 or newer and Python 3. The other tests need firmware files or recordings that are not published.

## What is not in here, and why

No firmware, no images, no Google or Samsung apps, libraries or chip programs, and nothing decompiled. They belong to their owners; you would supply your own copies.
No logs or recordings either, because they contain health data.

The wireless flasher comes from [Depth118/galaxy-watch-wearos](https://github.com/Depth118/galaxy-watch-wearos) (MIT). This and the files from Android are listed in [THIRD_PARTY.md](THIRD_PARTY.md).
Some calculations were written anew after studying how the original chip programs behave.

## License

Copyright (C) 2026 Salih Efe Ergür. GNU General Public License, version 3 only ([LICENSE](LICENSE)). Parts from other projects keep their own licenses, see [THIRD_PARTY.md](THIRD_PARTY.md).
There is no warranty of any kind.
