#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Android sparse image: zero blocks from KEEP on become "don't care", so the bootloader skips them as in Samsung's own image; zero runs below are cut to 1023 blocks (Samsung's biggest). usage: skip.py <in> <out>"""

import struct, sys

KEEP = 102400  # 400 MiB: all f2fs tables (main area starts at block 15872) and everything after the last used block (89092)
b = open(sys.argv[1], "rb").read()
h = struct.unpack_from("<I4H4I", b)
o = 28
pos = 0
out = []
for _ in range(h[7]):
    t, _, n, sz = struct.unpack_from("<2H2I", b, o)
    d = b[o + 12 : o + sz]
    if t == 0xCAC1:
        assert pos + n <= KEEP
        out.append((t, n, d))
    else:
        assert t == 0xCAC2 and d == b"\0" * 4
        a, e = pos, pos + n
        while a < min(e, KEEP):
            k = min(1023, min(e, KEEP) - a)
            out.append((t, k, d))
            a += k
        if a < e:
            if out and out[-1][0] == 0xCAC3:
                out[-1] = (0xCAC3, out[-1][1] + e - a, b"")
            else:
                out.append((0xCAC3, e - a, b""))
    pos += n
    o += sz
assert pos == h[6]
with open(sys.argv[2], "wb") as f:
    f.write(struct.pack("<I4H4I", *h[:7], len(out), 0))
    for t, n, d in out:
        f.write(struct.pack("<2H2I", t, 0, n, 12 + len(d)) + d)
