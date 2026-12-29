#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Builds one of our overlays: a package without code that only sets Android resources.

usage: overlay.py <folder> <new apk> <keystore> <aapt2> <apksigner> <android.jar> [extra ...]
extra:
  power_profile <framework-res.apk>            the current of each part of the watch, made from Samsung's
  sound <name> <apk> <file in it> <ffmpeg>     raw/<name>.wav, made from a sound of that app
  crown <name> <apk> <degrees>                 raw/<name>.json, that app's crown hint moved to our button

The keystore is created if it is not there; keep it, so that later builds have the same
signature.
"""

import json
import math
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from xml.sax.saxutils import escape, quoteattr

# Samsung's file uses the older names for the screen, Pixel's system looks for one entry per display
NAMES = {n: n + ".display0" for n in ("ambient.on", "screen.on", "screen.full")}


def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode:
        sys.exit(f"{os.path.basename(cmd[0])} failed: {(r.stderr + r.stdout)[-800:]}")
    return r.stdout


def power_profile(aapt2, framework):
    """Samsung's power profile as XML text, with the screen entries renamed."""
    tree = run(
        aapt2, "dump", "xmltree", "--file", "res/xml/power_profile.xml", framework
    )
    lines = tree.splitlines()
    out = ['<?xml version="1.0" encoding="utf-8"?>\n']
    parents = []
    renamed = set()
    for i, line in enumerate(lines):
        depth = len(line) - len(line.lstrip())
        if m := re.match(r"\s*E: (\w+)", line):
            while parents and parents[-1][0] >= depth:
                out.append(f"</{parents.pop()[1]}>\n")
            attr = ""
            if name := re.match(r'\s*A: name="([^"]*)"', lines[i + 1]):
                renamed |= {name[1]} & set(NAMES)
                attr = " name=" + quoteattr(NAMES.get(name[1], name[1]))
            out.append(f"<{m[1]}{attr}>")
            parents.append((depth, m[1]))
        elif m := re.match(r"\s*T: '(.*)'$", line):
            out.append(escape(m[1]))
        elif not re.match(r"\s*A: name=", line):
            sys.exit(f"unknown line in the power profile: {line}")
    while parents:
        out.append(f"</{parents.pop()[1]}>\n")
    if renamed != set(NAMES):
        sys.exit(f"not in Samsung's power profile: {set(NAMES) - renamed}")
    return "".join(out)


def sound(folder, name, apk, file, ffmpeg):
    """A sound out of an app, as the plain WAV (16 bit, header of 44 bytes) that SystemUI reads.

    SystemUI drops what is still in the buffer when it has written the last byte (about 0.1 s), so
    silence follows the sound. Samsung's sound leaves 5.4 dB for its own loudness stage, which
    Pixel's system does not have: 5 dB are added here, without clipping."""
    with zipfile.ZipFile(apk) as z, open(folder + "/sound", "wb") as f:
        f.write(z.read(file))
    os.makedirs(folder + "/res/raw", exist_ok=True)
    plain = ["-map_metadata", "-1", "-flags", "+bitexact", "-fflags", "+bitexact"]
    out = f"{folder}/res/raw/{name}.wav"
    run(
        *[ffmpeg, "-v", "error", "-i", folder + "/sound"],
        *["-af", "volume=5dB,apad=pad_dur=0.4"],
        *["-c:a", "pcm_s16le", *plain, out],
    )
    with open(out, "rb") as f:
        if f.read(44)[36:40] != b"data":
            sys.exit(f"{name}: the WAV header is not 44 bytes long")


def crown(folder, name, apk, degrees):
    """The crown hint of Water lock, turned around the middle of the screen to our button.

    SystemUI shows a row in the middle of the screen: margin, text, distance, drawing (60x44 dp),
    margin. So the drawing always points to 3 o'clock, and the first line of the text almost
    touches the ring at the edge. Here the drawing is turned inside a larger canvas. The space
    this leaves goes to the margins; the text keeps its width, so its lines break as before. For
    that the drawing is 4 % smaller. SystemUI turns the canvas by 180 degrees on a watch worn the
    other way round, which fits too."""
    screen = 432 / 340 * 160  # dp: pixels, density
    # Pixel's margins (touch_lock_padding_percentage), drawing and distance to the text
    # (touch_lock_text_padding_with_lottie_percentage)
    text = screen - 2 * 0.074 * int(screen) - 60 - 0.0416 * int(screen)
    width, height, scale = 62, 120, 0.96
    margin = (
        screen - text - width
    ) / 2 - 0.02  # less than a pixel to spare for the text
    radius = (
        83.1  # from the middle of the screen to the outer edge of the pressed crown
    )
    with zipfile.ZipFile(apk) as z:
        j = json.loads(z.read(f"res/raw/{name}.json"))
    place = j["layers"][0]["ks"]
    if (j["w"], j["h"], len(j["layers"])) != (60, 44, 1) or [
        place[k]["k"] for k in "pars"
    ] != [[30, 22, 0], [30, 22, 0], 0, [100, 100, 100]]:
        sys.exit(f"{name}: not the drawing this was made for")
    angle = math.radians(float(degrees))
    middle = width - (screen / 2 - margin)  # of the screen, from the left of the canvas
    place["a"]["k"] = [59, 22, 0]
    place["p"]["k"] = [
        round(middle + radius * math.cos(angle), 3),
        round(height / 2 + radius * math.sin(angle), 3),
        0,
    ]
    place["r"]["k"] = float(degrees)
    place["s"]["k"] = [100 * scale, 100 * scale, 100]
    j["w"], j["h"] = width, height
    os.makedirs(folder + "/res/raw", exist_ok=True)
    os.makedirs(folder + "/res/values", exist_ok=True)
    with open(f"{folder}/res/raw/{name}.json", "w") as f:
        json.dump(j, f, separators=(",", ":"))
    number = '<item name="touch_lock_{}" type="dimen" format="float">{:.5f}</item>'
    with open(folder + "/res/values/crown.xml", "w") as f:
        f.write(
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>'
            f'<dimen name="touch_lock_lottie_animation_width">{width}dp</dimen>'
            f'<dimen name="touch_lock_lottie_animation_height">{height}dp</dimen>'
            + number.format("padding_percentage", margin / int(screen))
            + number.format("text_padding_with_lottie_percentage", 0)
            + "</resources>"
        )


EXTRA = {"power_profile": 1, "sound": 4, "crown": 3}


def main():
    rest = sys.argv[7:]
    extra = []
    while rest and len(rest) > EXTRA.get(rest[0], len(rest)):
        n = EXTRA[rest[0]] + 1
        extra.append(rest[:n])
        rest = rest[n:]
    if len(sys.argv) < 7 or rest:
        sys.exit(__doc__)
    folder, apk, keys, aapt2, apksigner, android = sys.argv[1:7]
    with tempfile.TemporaryDirectory() as t:
        if os.path.exists(folder + "/res"):
            shutil.copytree(folder + "/res", t + "/res")
        for kind, *args in extra:
            if kind == "sound":
                sound(t, *args)
            if kind == "crown":
                crown(t, *args)
            if kind == "power_profile":
                os.makedirs(t + "/res/xml", exist_ok=True)
                with open(t + "/res/xml/power_profile.xml", "w") as f:
                    f.write(power_profile(aapt2, *args))
        run(aapt2, "compile", "--dir", t + "/res", "-o", t + "/res.zip")
        manifest = folder + "/AndroidManifest.xml"
        run(
            aapt2,
            "link",
            "-o",
            t + "/a.apk",
            "--manifest",
            manifest,
            "-I",
            android,
            t + "/res.zip",
        )
        if not os.path.exists(keys):
            password = ["-storepass", "android", "-keypass", "android"]
            key = [
                "-alias",
                "t",
                "-dname",
                "CN=overlay",
                "-keyalg",
                "RSA",
                "-validity",
                "10000",
            ]
            run("keytool", "-genkeypair", "-keystore", keys, *password, *key)
        run(
            apksigner,
            "sign",
            "--ks",
            keys,
            "--ks-pass",
            "pass:android",
            "--out",
            apk,
            t + "/a.apk",
        )


if __name__ == "__main__":
    main()
