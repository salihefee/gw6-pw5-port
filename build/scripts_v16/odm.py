#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Rebuilds the odm partition: stock files with their stock owner, mode and label, plus src/bt_offload/odm, src/sensor_xlate/odm and src/bridge/hub/odm. Needs no root (labels go in through a tar).
usage: odm.py <new dir>   writes <new dir>/odm.img and checks it against stock"""

import sys, os, subprocess, tarfile, io, hashlib

R = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
H = R + "/build/scripts_v15"
ST = R + "/build/odm.img"
ADDS = [
    R + "/src/bt_offload/odm",
    R + "/src/sensor_xlate/odm",
    R + "/src/bridge/hub/odm",
]
STOCK = "5d7d1b1c59771f6c33c2cc1d657c4200dd96c9f674c49514552b50d705a09059"
o = os.path.abspath(sys.argv[1])
os.makedirs(o)  # must be new
assert hashlib.sha256(open(ST, "rb").read()).hexdigest() == STOCK, (
    "odm.img is not the stock one"
)


def ls(img):
    return [
        l.split("\t")
        for l in subprocess.run(
            ["python3", "-I", H + "/erofs_ls.py", img],
            check=True,
            capture_output=True,
            text=True,
        ).stdout.splitlines()
    ]


def label(p):  # rules of plat_file_contexts for the paths used here
    if p.startswith("/etc"):
        return "u:object_r:vendor_configs_file:s0"
    if p == "/lib/hw":
        return "u:object_r:vendor_hal_file:s0"
    assert p.startswith("/lib"), p
    return "u:object_r:vendor_file:s0"


subprocess.run(
    ["fsck.erofs", "--extract=" + o + "/stock", "--no-preserve", ST],
    check=True,
    capture_output=True,
)
stock = ls(ST)
want = {r[0]: r for r in stock}
src = {r[0]: o + "/stock" + r[0] for r in stock}
new = []
for ADD, d, ds, fs in [(A, *w) for A in ADDS for w in os.walk(A)]:
    for n in ds + fs:
        f = d + "/" + n
        p = f[len(ADD) :]
        if n in ds and p in want:
            assert want[p][1][0] == "d"
            continue
        assert p not in want, "would replace a stock file: " + p
        isd = n in ds
        b = b"" if isd else open(f, "rb").read()
        want[p] = [
            p,
            "d0755" if isd else "-0644",
            "0",
            "0",
            "" if isd else str(len(b)),
            label(p),
            "" if isd else hashlib.sha256(b).hexdigest(),
        ]
        src[p] = f
        new.append(p)
T = 1640995200
with tarfile.open(o + "/odm.tar", "w", format=tarfile.PAX_FORMAT) as t:
    for p in sorted(want):
        r = want[p]
        i = tarfile.TarInfo("." + p if p != "/" else "./")
        i.type = tarfile.DIRTYPE if r[1][0] == "d" else tarfile.REGTYPE
        i.mode = int(r[1][1:], 8)
        i.uid, i.gid = int(r[2]), int(r[3])
        i.mtime = T
        i.pax_headers = {"SCHILY.xattr.security.selinux": r[5]}
        if i.isdir():
            t.addfile(i)
        else:
            b = open(src[p], "rb").read() if os.access(src[p], os.R_OK) else None
            assert b is not None, p
            i.size = len(b)
            t.addfile(i, io.BytesIO(b))
subprocess.run(
    [
        "mkfs.erofs",
        "--quiet",
        "-b4096",
        "-T",
        str(T),
        "-U",
        "792a52c6-6ac0-52f7-ab81-26b7a0239e75",
        "--tar=f",
        o + "/odm.img",
        o + "/odm.tar",
    ],
    check=True,
)
subprocess.run(["fsck.erofs", o + "/odm.img"], check=True, capture_output=True)
got = {r[0]: r for r in ls(o + "/odm.img")}
L = "/lib/sensors.r930.so"
assert (
    open(R + "/src/sensor_xlate/odm" + L, "rb").read()
    == open(R + "/src/sensor_xlate/out/sensors.r930.so", "rb").read()
), "src/sensor_xlate/odm holds an old library"
assert (
    L in got
    and "/etc/r930/hals.conf" in got
    and open(R + "/src/sensor_xlate/odm/etc/r930/hals.conf").read() == "/odm" + L + "\n"
), "sensor translator incomplete: the watch would have no sensors"
H1 = "/etc/vintf/manifest/r930_contexthub.xml"
H2 = "/etc/permissions/android.hardware.context_hub.xml"
assert H1 in got and H2 in got, (
    "context hub incomplete: with the feature and without the manifest Android looks for older hubs only"
)
bad = [
    (want.get(k), got.get(k))
    for k in sorted(set(want) | set(got))
    if want.get(k) != got.get(k)
]
for b in bad:
    print("WRONG", *b, sep="\n  ")
print(
    f"{len(stock)} stock entries unchanged, {len(new)} added, {os.path.getsize(o + '/odm.img')} bytes"
    if not bad
    else "FAILED"
)
sys.exit(bool(bad))
