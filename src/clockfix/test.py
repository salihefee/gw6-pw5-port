#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Runs the machine code of hasOverdueTimers (0x1aeae4-0x1aeb68) from a library file. Only the calls out of it are replaced."""

import sys, re, capstone

M = 0xFFFFFFFF


def load(f):
    return open(f, "rb").read()


def sgn(v):
    return v - (1 << 64) if v >> 63 else v


def overdue(lib, now, wall, deadline):
    md = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_THUMB)
    md.detail = False
    code = {i.address: i for i in md.disasm(lib[0x1ADAE4:0x1ADB6C], 0x1AEAE4)}
    r = {f"r{i}": 0 for i in range(9)}
    r.update({"sb": 0, "sl": 0, "fp": 0})
    r["r7"] = 0x5000
    mem = {}
    C = N = V = Z = 0
    sp = 0x9000
    pc = 0x1AEAE4

    def ret(v):
        r["r0"] = v & M
        r["r1"] = (v >> 32) & M

    def val(o):
        return int(o[1:], 0) & M if o[0] == "#" else r[o]

    def addsub(d, a, b, c, setf):
        nonlocal C, N, V, Z
        t = a + b + c
        x = t & M
        if setf:
            C = int(t > M)
            N = x >> 31
            Z = int(x == 0)
            V = int(((a ^ x) & (b ^ x)) >> 31)
        r[d] = x

    for _ in range(200):
        i = code[pc]
        m = i.mnemonic.replace(".w", "")
        o = [x.strip() for x in re.sub(r"[\[\]]", "", i.op_str).split(",")]
        nx = pc + i.size
        if pc == 0x1AEB68:
            return r["r7"]
        if m in ("bl", "blx"):
            t = int(o[0][1:], 0)
            if t == 0x626280:
                ret(0)  # glueGetDebugTime: not set
            elif t == 0x628D60:
                ret(now)
            elif t == 0x626380:
                ret(deadline)
            elif t == 0x629850:
                ret(wall)
            elif t == 0x31575C:  # signed 64-bit division, rounds to zero
                a = sgn(r["r1"] << 32 | r["r0"])
                b = sgn(r["r3"] << 32 | r["r2"])
                q = abs(a) // abs(b) * (1 if (a < 0) == (b < 0) else -1)
                ret(q & (1 << 64) - 1)
            else:
                raise SystemExit(hex(t))
        elif m in ("ldr", "str") and o[1] != "sp":
            r[o[0]] = 0x7000  # context pointers, unused by the stubs
        elif m == "str":
            mem[val(o[2])] = r[o[0]]
        elif m == "ldr":
            r[o[0]] = mem[val(o[2])]
        elif m == "strd":
            mem[val(o[3])] = r[o[0]]
            mem[val(o[3]) + 4] = r[o[1]]
        elif m in ("mov", "movs"):
            r[o[0]] = val(o[1])
        elif m in ("orr", "orrs"):
            if len(o) == 2:
                o = [o[0]] + o
            x = val(o[1]) | val(o[2])
            r[o[0]] = x
            if m == "orrs":
                Z = int(x == 0)
                N = x >> 31
        elif m in ("adds", "adc", "subs", "sbc", "sbcs"):
            if len(o) == 2:
                o = [o[0]] + o
            a, b = val(o[1]), val(o[2])
            if m == "adds":
                addsub(o[0], a, b, 0, 1)
            elif m == "adc":
                addsub(o[0], a, b, C, 0)
            elif m == "subs":
                addsub(o[0], a, b ^ M, 1, 1)
            else:
                addsub(o[0], a, b ^ M, C, m == "sbcs")
        elif m == "beq":
            nx = int(o[0][1:], 0) if Z else nx
        elif m == "bge":
            nx = int(o[0][1:], 0) if N == V else nx
        elif m == "cbz":
            nx = int(o[1][1:], 0) if r[o[0]] == 0 else nx
        elif m == "b":
            nx = int(o[0][1:], 0)
        else:
            raise SystemExit(f"{pc:x} {i.mnemonic} {i.op_str}")
        pc = nx
    raise SystemExit("no end")


old, new = load(sys.argv[1]), load(sys.argv[2])
import random

R = random.Random(7)
bad = n = 0
MIN = 1798394100000  # a full minute, wall clock
up = 7_000_123
print("picture after the minute   old  new   (timer due at +5 ms)")
for ms in (0, 4, 5, 6, 30, 45, 83, 146, 168, 300, 999, 1000, 1045, 60045):
    print(
        f"{ms:8} ms {overdue(old, up + ms, MIN + ms, up + 5):14}{overdue(new, up + ms, MIN + ms, up + 5):5}"
    )
for _ in range(20000):
    now = R.randrange(1000, 1 << R.randrange(11, 40))
    wall = MIN + R.randrange(-(10**9), 10**9)
    dl = max(
        1,
        now
        + R.choice(
            (R.randrange(-5, 6), R.randrange(-2000, 2000), R.randrange(-(10**7), 10**7))
        ),
    )
    o, w = overdue(old, now, wall, dl), overdue(new, now, wall, dl)
    n += 1
    if (
        w != int(dl < now)
        or o != int((dl - now + wall) // 1000 < wall // 1000)
        or (o and not w)
    ):
        bad += 1
for now in (5, 10**6, 1 << 33):
    if overdue(new, now, MIN, 0) or overdue(old, now, MIN, 0):
        bad += 1  # no timer at all
print(
    n,
    'random cases, new == "due before now", old == "due in an earlier second": wrong',
    bad,
)
sys.exit(bool(bad))
