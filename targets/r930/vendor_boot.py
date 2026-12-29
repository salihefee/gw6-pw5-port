#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Samsung's vendor_boot with two more lines in the first-stage fstab: system_ext and product are mounted at boot.
The new image is written over the start of Samsung's, whose signer trailer behind it must stay (download mode checks it).
usage: vendor_boot.py <Samsung's vendor_boot.img> <new image>"""

import sys, subprocess, tempfile, shlex

src, out = sys.argv[1:]
whole = open(src, "rb").read()
END = whole.index(b"SignerVer")
run = lambda *a, **k: subprocess.run(a, check=True, capture_output=True, **k).stdout
with tempfile.TemporaryDirectory() as t:
    args = shlex.split(
        run(
            "unpack_bootimg",
            "--boot_img",
            src,
            "--out",
            t + "/u",
            "--format",
            "mkbootimg",
        ).decode()
    )
    f = t + "/u/vendor_ramdisk00"
    c = run("lz4", "-dc", f)
    name = b"first_stage_ramdisk/fstab.s5e5515\0"
    # the fstab inside the cpio (newc): header 110 bytes, name and data each filled up to 4 bytes
    assert c.count(name) == 1
    h = c.index(name) - 110
    assert c[h : h + 6] == b"070701"
    size = int(c[h + 54 : h + 62], 16)
    d = h + (110 + len(name) + 3 & ~3)
    old = c[d : d + size]
    r = []
    for l in old.decode().split("\n"):
        r.append(l)
        w = l.split()
        for before, part in (
            ("vendor", "system_ext"),
            ("product", "product"),
        ):  # behind Samsung's own line for vendor and product
            if w[:1] == [before] and w[2] == "erofs":
                r.append(f"{part}\t/{part}\text4\tro\twait,logical,first_stage_mount")
    assert len(r) == old.count(b"\n") + 3, "fstab is not as expected"
    new = "\n".join(r).encode()
    pad = lambda n: b"\0" * (-n % 4)
    c = (
        c[: h + 54]
        + b"%08x" % len(new)
        + c[h + 62 : d]
        + new
        + pad(len(new))
        + c[d + size + len(pad(size)) :]
    )
    open(t + "/c", "wb").write(c)
    open(f, "wb").write(run("lz4", "-l", "-12", "-c", t + "/c"))
    run("mkbootimg", *args, "--vendor_boot", t + "/new")
    b = open(t + "/new", "rb").read()
assert len(b) == END, (len(b), END)
open(out, "wb").write(b + whole[END:])
