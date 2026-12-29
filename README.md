# Pixel Watch 5 software on the Samsung Galaxy Watch 6

An experimental port of Google's Pixel Watch 5 system (Wear OS, Android 17) to the 40 mm Bluetooth Galaxy Watch 6 (SM-R930).
Pixel's system runs on Samsung's kernel and drivers. Small programs in this repository translate between the two.

> **State: in use on one watch. The newest version (v16) was flashed on 2026-12-30: it starts and runs, but it is new, and much of it has not been tried for long.**
> There is nothing ready to flash here: you build the images yourself from Google's and Samsung's firmware ([Building](#building)),
> and a full installation guide is still missing ([Installing](#installing)).

Not affiliated with or endorsed by Google, Samsung or Fitbit. Their names are used only to say what this works with.

**Contents:** [Never do this](#never-do-this) · [Before you flash](#before-you-flash) · [After you flash](#after-you-flash) ·
[What works](#what-works-and-what-doesnt) · [When something goes wrong](#when-something-goes-wrong) · [For developers](#for-developers)

## Never do this

- **Never rely on this watch in an emergency.** Fall detection, car crash detection, loss of pulse and breathing emergency detection do not work,
  even if a page says they are on. Emergency SOS was never tested.
- **Do not turn Car Crash Detection off on this watch if your phone uses it.** The app turns it off on all devices of your Google account.
- **Do not turn on "Hey Google".** Up to v15 it crashed the watch, again and again. v16 leaves out the voice models that caused the
  crash, but the switch may still be there, and with it on the watch opens the microphone almost every time the screen comes on, which costs battery.
  It may work while the screen is on, in software, as it probably did on Samsung's. Nobody has tested that; if you try it, please report how it goes.
- **Do not turn on "Raise to talk", on the watch or in the phone's watch app.** It restarts the watch every few minutes. The phone's setting overwrites
  the watch's at every start, so it must be off on both. No version blocks it.
- **Do not install a system update offered by the watch.** It would be made for a real Pixel Watch and other partitions. v16 blocks the page.
- **Do not treat health values as medical values.**

## Before you flash

- **Only the SM-R930 was ever tried** (40 mm, Bluetooth). Do not flash this on another size or on the LTE model.
- **It can leave the watch unable to start.** So far everything was done on one watch. You do this at your own risk.
- **It needs an unlocked bootloader.** Unlocking erases the watch and trips Samsung's Knox for good; going back to Samsung's software does not undo that.
- **Everything on the watch is erased** when you change from Samsung's system to this one, and again when you go back.
- **Have a way back ready first:** Samsung's original firmware for your watch, and a computer that can reach the watch in download mode.
- **Remove the watch in the Galaxy Wearable app first**, with the app's own remove option. An old entry on the phone can block pairing with the Pixel Watch app.
- **Charge the watch.** Download mode needs about 30 %, and the wireless transfer takes 20 to 60 minutes.
- **The data on the watch is not encrypted.** A PIN does not protect it from someone who has the watch, and a screen lock was never tested.
- **Use a build without the debug kit** unless you need it. With it, adb is always open over Wi-Fi and a root shell is on ([Root shell and debug kit](#root-shell-and-debug-kit)).

## After you flash

1. Check that Raise to talk is off in the phone's watch app, and "Hey Google" on the watch.
2. Pair with the Google Pixel Watch app on an Android phone.
3. Sign in to Fitbit **on the watch**. Without that, no sleep, blood oxygen or skin temperature reaches your account. Check it again after every reset.
4. Fill in height, weight, age and gender correctly; the health calculations use them.
5. If you use a build of an older state that still contains the Hey Google models, a reset brings them back.

Good to know:

- **Buttons:** the top one is the Pixel's crown, the bottom one its side button. Where a text says "crown", it means the top button. Hold the bottom button for the
  assistant instead of using your voice.
- **Water lock:** touch is off completely. You leave it by waking the screen and holding the top button for about 2 seconds. Then the water ejection sound plays, as on
  Samsung's system. Settings also has a button for it, on the touch lock page.
- **Touch bezel:** the app "Touch bezel" turns it on and off.
- **Wi-Fi turns itself off** away from the charger while the phone is connected. That is normal and saves battery.
- **The hardware name changes a while after each start**, up to about 3 minutes. Pairing works only after that.
- **Battery:** one measured night with sleep and oxygen recording took 19 % (v15). v16 and a whole day have not been measured properly.
- **Some switches do nothing here:** adaptive charging, reduce false touch, reduce false crown input.
- **Double press of the top button** opens the payment page, which is no use here.

## What works and what doesn't

**Working** means: seen on a real watch. **Untested** means: never tried, or not confirmed. "New" came with v16: it is built in and was tested on a
computer, but nobody has seen it at work on a watch yet.

| Area | Working | Not working | Untested |
|---|---|---|---|
| **Basics** | start, setup, pairing, notifications, Do Not Disturb in step with the phone, restart, charging screen while switched off | system updates (never install one) | screen lock, backup, moving to another phone, airplane mode |
| **Screen and controls** | touch (see below), buttons, vibration, automatic brightness, always-on display, screen off when you turn the wrist away | wrist gestures, raise to reply | touch bezel (new), grayscale and night light, magnification, touch repair after a hang (new) |
| **Sound and calls** | speaker, microphone, Bluetooth earbuds, calls over Bluetooth | Hey Google, Raise to talk | alarms, left/right balance, simple (SBC) earbuds, calls with the phone apps for mobile networks switched off (new) |
| **Connections** | Wi-Fi, Bluetooth, NFC as a card | mobile network, satellite SOS, ultra-wideband, emergency alerts on the watch (your phone shows them), the attested secure channel to the phone | Wallet payments (assume they don't work), unlocking the phone with the watch |
| **Location** | GPS while standing still | | GPS while moving, compass |
| **Health by day** | heart rate, steps | ECG, body response (stress) | calories (new), zone minutes, cardio load, heart rate alerts, heart rate broadcast |
| **Health by night** | sleep, blood oxygen; the sleep stages are partly an estimate | | skin temperature (sent, never seen on the phone) |
| **Sport** | | | workouts of any kind |
| **Battery and modes** | Bedtime by hand or schedule, water ejection sound, less extra brightness from 39 °C | adaptive charging | Battery Saver in full, Theater mode, Water lock in full, automatic Bedtime (new), slowing down at 43 °C (new), battery age count (new) |
| **Safety** | | **fall detection, car crash detection, loss of pulse and breathing emergency detection** | **Emergency SOS. Do not test it with a real call** |

## When something goes wrong

- **Touch does not react.** It happened twice on v15; the cause is not known. Hold both buttons until the watch restarts. v16 sets the
  touch chip up again at every wake, which may help.
- **The watch restarts every few minutes.** Turn Raise to talk off on the phone **and** the watch, and "Hey Google" on the watch.
- **Pairing stops part of the way.** Wait until the watch has been on for about 4 minutes. If it still stops, remove the watch in Galaxy Wearable and in the Pixel Watch app, and
  start again.
- **No sleep or oxygen in the morning.** Check that Fitbit is signed in on the watch.
- **The watch does not start any more.** Download mode works without Android: hold both buttons until it restarts, press the top button at "Rebooting…", and choose
  "Download (Wireless)". From there a working package can be flashed. Samsung's original software erases the watch.

# For developers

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
| `src/bezel_app` | the app that turns the touch bezel on and off |
| `src/overlays`, `src/bright` | five resource overlays (the power figures and the ejection sound are read from Samsung's firmware during the build) and the brightness curve |
| `src/clockfix`, `src/gps_fix`, `src/data_fix`, `tools/dexpatch` | small patches applied to files you supply yourself |
| `engine` | the build system: `unpack.py` prepares the firmware, `build.py` makes the images, `compare.py` compares two builds file by file |
| `targets/r930` | this watch: checksums of the original firmware, partitions, boot image |
| `targets/r930/patches` | the changes to the firmware for this watch, one folder per topic, with the start scripts and settings they install |
| `tools` | wireless flasher for Samsung's download mode, root shell client, SELinux policy compile check |
| `tests` | test programs for the watch, the start script tests (`boot`) and `run_public.sh` |

Notes such as "HANDOFF 34.16" in comments point to a private work log that is not published.

## Building

You need about 30 GB of free space, and:

- **Tools:** Python 3.11 or newer, Java, the Android SDK build tools 36, platform 37.0 and NDK 28 (in `~/Android/Sdk`), smali and baksmali, e2fsprogs, ffmpeg, Gradle 9 (for the touch bezel app),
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

The first build makes two keys, `secrets/overlay.jks` for the overlays and `secrets/bezel_app.jks` for the touch bezel app. Keep them: other keys give another
`product` image.

### Root shell and debug kit

Neither is built in unless you ask for it.

- `--root-shell` adds a root shell that is off after every start. `tools/w.sh root on` switches it on over adb (ordinary wireless debugging is enough),
  `tools/w.sh root off` or a restart switches it off. It needs `shell_token`.
- `--debug` adds a start-up log on the cache partition, adb over Wi-Fi that stays on, a rescue Wi-Fi for a watch that does not finish starting, and the
  root shell, always on. It needs all three files.

The files are yours, in `secrets`:

- `adb_keys`: the public adb keys that may connect (your `~/.android/adbkey.pub`)
- `shell_token`: a long random word, the password of the root shell (`tools/rsh.py` sends it)
- `wpa.conf`: a wpa_supplicant configuration for a hotspot named `r930dbg` on your computer

**Whoever has the token and an adb key has root on the watch.**

### Installing

Not described here yet. The package contains no `userdata`; a watch that comes from Samsung's system needs more steps than flashing it. The flasher in
`tools` takes only packages with raw images, as `--package` makes them, not Samsung's own with `lz4` files.

v16 was built with this build system and runs on a watch.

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
