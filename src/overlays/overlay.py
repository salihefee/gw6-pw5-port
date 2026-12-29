#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Builds one of our overlays: a package without code that only sets Android resources.

usage: overlay.py <folder> <new apk> <keystore> <aapt2> <apksigner> <android.jar> [framework-res.apk]

With Samsung's framework-res.apk the power profile (current of each part of the watch) is made from
Samsung's. The keystore is created if it is not there; keep it, so that later builds have the same
signature.
"""

import os
import re
import shutil
import subprocess
import sys
import tempfile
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


def main():
    if len(sys.argv) not in (7, 8):
        sys.exit(__doc__)
    folder, apk, keys, aapt2, apksigner, android = sys.argv[1:7]
    with tempfile.TemporaryDirectory() as t:
        shutil.copytree(folder + "/res", t + "/res")
        if len(sys.argv) == 8:
            os.makedirs(t + "/res/xml", exist_ok=True)
            with open(t + "/res/xml/power_profile.xml", "w") as f:
                f.write(power_profile(aapt2, sys.argv[7]))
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
