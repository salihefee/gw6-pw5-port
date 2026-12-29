#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Lists every entry of an ext4 image without root: path, mode, uid, gid, size, attributes incl. SELinux label, sha256 or link target. usage: ext4_ls.py <image>"""

import sys, struct, hashlib, mmap

f = open(sys.argv[1], "rb")
d = mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ)
s = d[1024:2048]
U = struct.unpack_from
B = 1024 << U("<I", s, 24)[0]
ipg = U("<I", s, 40)[0]
isz = U("<H", s, 88)[0]
inc = U("<I", s, 96)[0]
ds = U("<H", s, 254)[0] if inc & 0x80 else 32
first = U("<I", s, 20)[0]
assert U("<H", s, 56)[0] == 0xEF53, "not ext4"


def itab(g):
    o = (first + 1) * B + g * ds
    lo = U("<I", d, o + 8)[0]
    return lo | (U("<I", d, o + 40)[0] << 32 if ds >= 64 else 0)


def raw(n):
    g, i = divmod(n - 1, ipg)
    o = itab(g) * B + i * isz
    return o


def ext(b, o):
    m, n, _, dep = U("<HHHH", b, o)
    assert m == 0xF30A
    for i in range(n):
        q = o + 12 + 12 * i
        if dep:
            lo, hi = U("<IH", b, q + 4)
            yield from ext(d, (lo | hi << 32) * B)
        else:
            l, c, hi, lo = U("<IHHI", b, q)
            yield l, c if c <= 32768 else 0, (lo | hi << 32)


def data(o, size, fl):
    if fl & 0x10000000:
        raise SystemExit("inline data")
    if not fl & 0x80000:
        assert not size, "no extents"
        return
    pos = 0
    for l, c, p in sorted(ext(d, o + 40)):
        if l * B > pos:
            yield b"\0" * (min(l * B, size) - pos)
            pos = l * B
        n = min(c * B, size - pos)
        for k in range(0, n, 1 << 22):
            yield d[p * B + k : p * B + min(n, k + (1 << 22))]
        pos += n
    if pos < size:
        yield b"\0" * (size - pos)


def attrs(o):
    r = []

    def ent(p, base):
        while U("<I", d, p)[0]:
            nl, ix, vo, _, vs = U("<BBHII", d, p)
            r.append(
                (
                    ix,
                    d[p + 16 : p + 16 + nl].decode(),
                    d[base + vo : base + vo + vs].rstrip(b"\0"),
                )
            )
            p += (16 + nl + 3) & ~3

    x = o + 128 + U("<H", d, o + 128)[0]
    if x + 4 < o + isz and U("<I", d, x)[0] == 0xEA020000:
        ent(x + 4, x + 4)
    a = U("<I", d, o + 104)[0] | U("<H", d, o + 118)[0] << 32
    if a:
        ent(a * B + 32, a * B)
    return " ".join(
        f"{i}.{n}={v.decode() if v.isascii() and n == 'selinux' else v.hex()}"
        for i, n, v in sorted(r)
    )


out = []


def walk(n, path):
    o = raw(n)
    mode, uid = U("<HH", d, o)
    size = U("<I", d, o + 4)[0] | U("<I", d, o + 108)[0] << 32
    gid = U("<H", d, o + 24)[0]
    fl = U("<I", d, o + 32)[0]
    t = mode >> 12
    x = ""
    if t == 8:
        h = hashlib.sha256()
        [h.update(c) for c in data(o, size, fl)]
        x = h.hexdigest()
    elif t == 10:
        x = (
            "-> "
            + (
                d[o + 40 : o + 40 + size]
                if size < 60 and not fl & 0x80000
                else b"".join(data(o, size, fl))
            ).decode()
        )
    out.append((path or "/", oct(mode), uid, gid, size if t != 4 else "", attrs(o), x))
    if t == 4:
        b = b"".join(data(o, size, fl))
        p = 0
        while p < len(b):
            i, rl, nl, _ = U("<IHBB", b, p)
            nm = b[p + 8 : p + 8 + nl].decode()
            if i and nm not in (".", ".."):
                walk(i, path + "/" + nm)
            p += rl


sys.setrecursionlimit(9999)
walk(2, "")
for l in sorted(out):
    print(*l, sep="\t")
