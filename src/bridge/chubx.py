# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Sensor chip firmware helper (firmware/samsung/chub/os_chub.bin, Thumb, base 0): python3 -I chubx.py ref <hex addr>... | dis <hex start> [count]
import sys, struct, re
from capstone import Cs, CS_ARCH_ARM, CS_MODE_THUMB, CS_MODE_MCLASS

c = open(
    __file__.rsplit("/", 1)[0] + "/../../firmware/samsung/chub/os_chub.bin", "rb"
).read()
m = Cs(CS_ARCH_ARM, CS_MODE_THUMB | CS_MODE_MCLASS)
m.skipdata = True


def st(a):
    r = re.match(rb"[\x20-\x7e\n]{4,120}\0", c[a : a + 121]) if 0 < a < len(c) else None
    return repr(r[0][:-1].decode()) if r else ""


def refs(t):
    o = [
        ("word", i)
        for i in range(0, len(c) - 3, 4)
        if struct.unpack_from("<I", c, i)[0] == t
    ]
    for i in range(0, 0x99000, 2):  # movw/movt pairs
        h, l = struct.unpack_from("<HH", c, i)
        if h & 0xFBF0 == 0xF240 and not l & 0x8000:
            v = (h & 15) << 12 | (h >> 10 & 1) << 11 | (l >> 12 & 7) << 8 | l & 255
            r = l >> 8 & 15
            if v == t & 0xFFFF:
                for j in range(i + 4, i + 24, 2):
                    H, L = struct.unpack_from("<HH", c, j)
                    if (
                        H & 0xFBF0 == 0xF2C0
                        and L >> 8 & 15 == r
                        and (
                            (H & 15) << 12
                            | (H >> 10 & 1) << 11
                            | (L >> 12 & 7) << 8
                            | L & 255
                        )
                        == t >> 16
                    ):
                        o.append(("movw/t", i))
                        break
                else:
                    if t < 0x10000:
                        o.append(("movw", i))
    for i in range(0, 0x99000, 2):  # adr
        h, l = struct.unpack_from("<HH", c, i)
        if h >> 11 == 20 and (i + 4 & ~3) + (h & 255) * 4 == t:
            o.append(("adr", i))
        if h & 0xFBFF in (0xF20F, 0xF2AF) and not l & 0x8000:
            v = (h >> 10 & 1) << 11 | (l >> 12 & 7) << 8 | l & 255
            if (i + 4 & ~3) + (v if h & 0xFBFF == 0xF20F else -v) == t:
                o.append(("adr.w", i))
    return o


if sys.argv[1] == "ref":
    for a in sys.argv[2:]:
        t = int(a, 16)
        print(hex(t), st(t), [(k, hex(i)) for k, i in refs(t)])
else:
    s = int(sys.argv[2], 16) & ~1
    n = int(sys.argv[3]) if len(sys.argv) > 3 else 60
    k = 0
    for i in m.disasm(c[s : s + n * 4], s):
        x = ""
        g = re.search(r"\[pc, #(0x[0-9a-f]+|\d+)\]", i.op_str)
        if g and i.mnemonic.startswith("ldr"):
            p = (i.address + 4 & ~3) + int(g[1], 0)
            v = struct.unpack_from("<I", c, p)[0]
            x = f"; ={v:#x} {st(v)}"
        print(f"{i.address:7x} {i.mnemonic} {i.op_str} {x}")
        k += 1
        if k >= n:
            break
