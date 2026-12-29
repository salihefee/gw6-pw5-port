#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Lists an uncompressed EROFS image without root: path, type+mode, uid, gid, size, SELinux label, sha256 (files). usage: erofs_ls.py <image>"""

import sys, struct, hashlib

d = open(sys.argv[1], "rb").read()
sb = d[1024 : 1024 + 128]
magic, _, compat, bits, ext, rootnid = struct.unpack_from("<IIIBBH", sb, 0)
assert magic == 0xE0F5E1E2
meta, xmeta = struct.unpack_from("<II", sb, 40)
incompat = struct.unpack_from("<I", sb, 80)[0]
B = 1 << bits
assert incompat == 0, f"incompatible features {incompat:#x}"
PRE = {
    1: b"user.",
    2: b"system.posix_acl_access",
    3: b"system.posix_acl_default",
    4: b"trusted.",
    6: b"security.",
}


def inode(nid):
    o = meta * B + nid * 32
    fmt, xc, mode = struct.unpack_from("<HHH", d, o)
    lay = (fmt >> 1) & 7
    if fmt & 1:
        size, u = struct.unpack_from("<QI", d, o + 8)
        uid, gid = struct.unpack_from("<II", d, o + 24)
        h = 64
    else:
        size = struct.unpack_from("<I", d, o + 8)[0]
        u = struct.unpack_from("<I", d, o + 16)[0]
        uid, gid = struct.unpack_from("<HH", d, o + 24)
        h = 32
    xs = 12 + 4 * (xc - 1) if xc else 0
    x = {}
    if xc:
        b = o + h
        n = d[b + 4]
        ent = [
            xmeta * B + 4 * struct.unpack_from("<I", d, b + 12 + 4 * i)[0]
            for i in range(n)
        ]
        p = b + 12 + 4 * n
        while p < b + xs:
            nl, ix, vs = struct.unpack_from("<BBH", d, p)
            if not (nl or ix or vs):
                break
            ent.append(p)
            p += (4 + nl + vs + 3) & ~3
        for p in ent:
            nl, ix, vs = struct.unpack_from("<BBH", d, p)
            x[PRE.get(ix, b"?") + d[p + 4 : p + 4 + nl]] = d[
                p + 4 + nl : p + 4 + nl + vs
            ]
    if lay == 0:
        data = d[u * B : u * B + size] if size else b""
    elif lay == 2:
        k = size // B * B
        data = d[u * B : u * B + k] + d[o + h + xs : o + h + xs + size - k]
    else:
        raise SystemExit(f"layout {lay}")
    return mode, uid, gid, size, x, data


def walk(nid, path, out):
    mode, uid, gid, size, x, data = inode(nid)
    t = "d" if mode >> 12 == 4 else "-" if mode >> 12 == 8 else "?"
    out.append(
        (
            path or "/",
            t + oct(mode & 0o7777)[2:].zfill(4),
            uid,
            gid,
            size if t == "-" else "",
            x.get(b"security.selinux", b"NONE").decode(),
            hashlib.sha256(data).hexdigest() if t == "-" else "",
        )
    )
    if t != "d":
        return
    for q in range(0, len(data), B):
        blk = data[q : q + B]
        n = struct.unpack_from("<H", blk, 8)[0] // 12
        e = [struct.unpack_from("<QHBB", blk, 12 * i) for i in range(n)]
        for i, (c, no, _, _) in enumerate(e):
            nm = (
                blk[no : e[i + 1][1] if i + 1 < n else len(blk)]
                .split(b"\0")[0]
                .decode()
            )
            if nm not in (".", ".."):
                walk(c, path + "/" + nm, out)


r = []
walk(rootnid, "", r)
for l in sorted(r):
    print(*l, sep="\t")
