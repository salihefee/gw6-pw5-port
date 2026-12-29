# Build system design

## Recommendation (2026-12-29): a framework with one supported target

**Framework or only for the Galaxy Watch 6?** Build the general part apart from the watch from the first day, but support only the SM-R930.
A framework designed for devices nobody has tried would guess wrong. A second watch (nearest: other Galaxy Watch 6 models) shows what is really general; move things then.

- **General:** checking inputs, editing images, properties, policy, labels, building `super`, comparing with the originals, the debug kit.
- **Not general:** nearly all fixes in `src/`. They know Samsung's sensor chip, drivers and byte positions. Another watch reuses the way, not the code.

**Why it is needed at all:** v16 is built from v15 images, those from v14, and so on. Nobody else can repeat that, and we could not either if those images were lost.
Building from the original firmware in one go is the condition for a useful open source project.

### Folders

    engine/                 general code, no device names in it: unpack.py, build.py, compare.py
    targets/r930/           partition sizes, package, checksums of the original firmware
    targets/r930/patches/NN-name/   one change each: patch.toml and the scripts, settings and rules it installs
    src/                    the programs, libraries and Java classes the patches install
    tools/  tests/  docs/
    firmware/  secrets/  build/     never in git: the originals, keys and passwords, results

`src/` keeps its name: renaming it to `components/` would only have broken every reference to it.

Patches belong to their watch: nearly all know Samsung's files and byte positions. If a second watch shares one, decide then where shared patches go.

### Order of work

1. Build v16 from the original firmware with the new engine and compare it file by file with the v16 made the old way. No change on the watch.
2. Drop the version scripts and sort the folders. Done.
3. Make the debug kit a switch, off for everybody who doesn't ask for it. Done.
4. Publish how to build it yourself: done in the README, with `engine/unpack.py`. Still missing: how to install it on a watch that runs Samsung's system.

### The debug switch

`option = "debug"` in a patch means: only with `--debug`. Two patches may change one file if the later one starts from `built:`, the file as the earlier
ones left it; the debug kit uses that for `build.prop` and the security policy. What the watch needs to start (`r930boot.sh`: firmware answers, hardware
name, charging screen) is in every build and has its own security domain. The rights of the debug kit are the same as before the split.

### Step 1: result (2026-12-29)

`python3 -I engine/build.py r930 <new dir>` makes all images from the original firmware in about 30 seconds. `engine/compare.py <old> <new>` compares two builds.

- **Compared with v16 made the old way** (`build/ref16`, from the v15 images and the current v16 files): 5,265 entries in system, system_ext, product and odm; no file missing or extra; owner, mode and label equal everywhere. `vendor`, `vbmeta` and `vbmeta_system` are identical.
- **Differences, all explained:**
  - Only comments and blank lines: `build.prop` (372 properties, same values and order), `fstab.s5e5515`, `hwservicemanager.rc`, `system_ext_sepolicy.cil`.
  - `wear-service.jar`: 2,368 classes with equal content; only the order inside the file differs (next point).
  - `libr930hash.so`: the same source, now built with the NDK compiler. Built with the laptop's compiler, its machine code equals the old file.
  - `vendor_boot`: all files in it are equal; 4 bytes differ in the case of hex digits in the archive headers, so the compressed part is 5 bytes shorter.
- **Repeatable:** two builds give the same checksum for every image. Needed: fixed times, and `smali -j 1` in `src/power/aod/build.py` (with several threads the order in the jar was random).
- **Stops on bad input:** nine cases tested (wrong original, two patches writing one file, missing folder, no label rule, nothing to remove, wrong or missing checksum, text not found, unknown key).
- **Origins now known for every file.** Two were in no script before: Pixel's `audio.bluetooth.default.so` and `libbluetooth_audio_session_aidl.so` with `patchelf --add-needed libr930hash.so`.
- **Still open:** the policy is not compiled by the engine (its rules equal the checked ones). The comparison shows equal files, not that this build was started on a watch.

### Found while preparing the repository

- Building `wear-service.jar` twice from the same source gave different checksums. Solved in step 1.
- Files that are Google's or Samsung's with a small change (`privapp-permissions-pdms.xml`, `system_ext_sepolicy.cil`, `fstab.s5e5515`, `vendor_mac_permissions.xml`, audio policy) must become "take the original and change this", because the files can't be published. Done in `targets/r930/patches/`.
- The two overlays are built during the build; the power profile is Samsung's with three entries renamed for Pixel's system (`screen.on` to `screen.on.display0` and so on).

The earlier design follows. Where it differs, the text above counts.


Goal: one command that turns the original images into a verified package, with every change as a separate patch.
Studied: UN1CA (github.com/salvogiangri/UN1CA, commit 0c2ea1d, GPL-3.0). Ideas only; none of its code is copied.

## Layout
    build.sh                     build.sh [debug|release] [--without <patch>]
    target/r930.conf             partition sizes, SELinux version, flash order, original image checksums
    lib/                         image edit, props, sepolicy, package, verify
    patches/NN-name/
        patch.conf               name, why, evidence, variant=all|debug, status=confirmed|precaution|unproven
        system/ system_ext/ product/    files, at their path on the watch
        overmount/vendor/        files mounted over read-only vendor files
        system.prop, product.prop       KEY=value to set, KEY= to delete
        sepolicy.cil             rules to append
        remove.txt               paths to delete
        perms.txt                path mode uid gid label, only where the default is wrong
        edit.sh                  only when the above can't express it (derived files)
    secrets/                     hotspot password, mode 600, never in git
    out/<build>/                 images, package, log, manifest

## Taken from UN1CA
- One folder per change with a small info file; applied in sorted order; a `disable` file skips it.
- Files in a patch mirror their path on the device.
- `system.prop`-style files that set or delete properties instead of shipping a whole build.prop.
- Device settings kept apart from the patches.
- A checksum over all inputs, so an unchanged build is not redone.
- Later, if needed: apktool plus .patch files for changes inside APKs and JARs.

## Done differently
| UN1CA (from the scripts read) | Here | Why |
|---|---|---|
| Unpacks partitions to folders and rebuilds the file systems from saved owner and label lists | Edits a copy of the original image in place | Untouched files keep their exact metadata |
| Rebuilds vendor | Leaves vendor (EROFS) alone and mounts fixed files over it | Proven for the fstab since v5; generates the rc line, label and policy rule together |
| Mode and label default per partition | Label looked up in the images' file_contexts; stop if there is no match | A wrong label can break the boot |
| Downloads firmware | Uses local images and checks their checksums | Pixel images are fetched by the user |
| Flashable recovery zip / target-files | Odin .tar.md5 for wireless download mode | What this watch accepts |
| No boot-policy compile or read-back check seen | Verify stage is mandatory | Each bad flash costs an hour or more |

## Build steps
1. Check the original images against known checksums.
2. Copy them, unshare blocks (`e2fsck -E unshare_blocks`; the Pixel images share blocks), and grow them.
3. Apply patches in order. Fail on: a missing target, a property set twice to different values, two patches writing one file, no label match.
4. Compile the full SELinux policy.
5. Shrink, file system check, build super, build the package.
6. Verify: read back every file with mode, owner and label; diff the tree against the originals and fail on any change no patch declares; super round trip; member and trailer checksums.
7. Scan for the hotspot password: fail if it is anywhere but its one file, or anywhere at all in a release build.
8. Write a manifest (patches, checksums, tool versions) and comment-free audit inputs.

A package only gets its final name after step 7. The build never flashes.

## v10c as patches
| Patch | Contents | Variant |
|---|---|---|
| 05-vendor-boot | ramdisk fstab change, Samsung signer container, flags=2 vbmeta | all |
| 10-root-dirs | efs, lib, omr, optics, prism | all |
| 15-hwservicemanager | Samsung binary, rc, property | all |
| 20-vintf | compatibility matrix | all |
| 25-data-unencrypted | fstab overmount | all |
| 30-inputs | keylayout and idc files | all |
| 35-remove-telephony | 5 system_ext and 9 product apps | all |
| 40-media-profiles | property | all |
| 45-cpu-limits | dex2oat and apexd properties | all |
| 50-hung-task | property | all |
| 55-core-features | six permission files | all |
| 60-mac-permissions | edit.sh drops the com.att.iqi signer; overmount | all |
| 65-privapp-log | property in system and product | all |
| 70-device-profile | build_s5e5515.prop importing the 41 mm profile | all |
| 90-adb | adb_keys, tcp 5555 | debug |
| 91-logger | script, rc, policy, wpa.conf, rescue off | debug |

The overmount rule and rc lines currently live in the logger's files; they move to an always-on `00-base` patch, or release builds would lose them.

## Proof it works
Rebuild v10c from the originals: same files, contents, modes, owners and labels (image bytes may differ because of timestamps and layout). Then drop one patch and confirm only its files change.

## Not covered yet
Changes inside APKs/JARs, other watch models, and stock restore packages.

## Corrections after the independent evaluation (2026-12-26)
Verdict: fits, with corrections. These override the text above.
1. **Acceptance test:** exact match only for files no patch touches. Compare properties as parsed key/value pairs, policy as a rule set, rc files as parsed actions, plus a short list of expected differences. The logger/base split and comments make a byte match impossible.
2. **Properties:** patch 70 owns `/product/etc/build_s5e5515.prop`; other patches add keys to it. `product.prop` names its target file. Verify the final value across system, system_ext, vendor, odm and product, imports included (vendor's `enforce` beat ours in v9).
3. **Labels:** print the chosen label of every new file; "no match" alone catches little because broad rules match everything. `/omr`, `/optics`, `/prism` need explicit labels. An overmount takes the label of the file it covers, read from the image, and the mounton rule uses that label.
4. **Layout:** add places for vendor_boot, vbmeta and vbmeta_system, and list every package member in `target/r930.conf`. State the data wipe explicitly.
5. **Overmounts:** they run at early-fs. Refuse targets read earlier: vendor init rc, vendor build.prop, vendor policy, first-stage fstab.
6. **debugfs:** exits 0 even when a command fails, so unexpected error output is fatal.
7. **Fields and files:** `requires=` for dependencies, `dirs.txt` for empty folders, fixed timestamps on added files, a limit on kept builds.
8. **Logger does more than log:** Wi-Fi firmware not-found replies, hung_task_panic=0, marking hwservicemanager ready after 60 s, re-applying the mac_permissions mount. Decide each one before any release build.
9. **Dropped for now:** skipping unchanged builds, the `disable` file (use `--without`), release builds until the watch boots.
10. **Order:** debug build from originals to the three images with the full diff; then super, boot images, package and password scan; then use it for the next version. Python for the logic, a thin build.sh on top.
