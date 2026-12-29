#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Runs the Pixel chip's own machine code (zone minutes, cardio load, skin temperature) on random days and compares it with our Java code.
usage: python3 -I pixel.py <firmware disassembly (llvm-objdump -d)> <firmware elf> <java class path> <work dir> [seed]"""

import sys, re, struct, math, random, subprocess, os

DIS, ELF, CP, WD = sys.argv[1:5]
seed = int(sys.argv[5]) if len(sys.argv) > 5 else 1
R = random.Random(seed)
M32 = 0xFFFFFFFF
T = open(DIS).read()
E = open(ELF, "rb").read()
ph, n = struct.unpack_from("<I", E, 28)[0], struct.unpack_from("<H", E, 44)[0]
SEG = [struct.unpack_from("<8I", E, ph + 32 * i) for i in range(n)]
u2f = lambda v: struct.unpack("<f", struct.pack("<I", v & M32))[0]
f32 = lambda x: struct.unpack("<f", struct.pack("<f", x))[0]
f2u = lambda x: struct.unpack("<I", struct.pack("<f", x))[0]
h16 = lambda v: (v & 65535) - ((v & 32768) << 1)
sg = lambda v: v - (1 << 32) if v >> 31 else v
RAM = 0x90000000
ram = bytearray(1 << 16)


def rd(a, k):
    if RAM <= a < RAM + len(ram):
        return int.from_bytes(ram[a - RAM : a - RAM + k], "little")
    for t, o, va, _, fs, *_ in SEG:
        if t == 1 and va <= a < va + fs:
            return int.from_bytes(E[o + a - va : o + a - va + k], "little")
    raise Exception("read %x" % a)


def wr(a, v, k):
    assert RAM <= a < RAM + len(ram), "write %x" % a
    ram[a - RAM : a - RAM + k] = (v & (1 << 8 * k) - 1).to_bytes(k, "little")


CC = "eq ne hs lo mi pl vs vc hi ls ge lt gt le".split()
BASE = "push pop mov movs movw movt mvn add adds addw adr sub subs subw rsb rsbs sbc sbcs adc adcs and ands orr orrs bic cmp teq tst ldr ldrb ldrh ldrd ldrsb str strb strh strd ldm stm b bl bx cbz cbnz csel cset csinc cinc uxtb uxth sxtb ubfx udiv sdiv mul muls lsl lsls lsr lsrs asr lsrl nop vldr vstr vmov vcmp vmrs vselgt vseleq vsub vadd vmul vdiv vrinta vcvt vpush vpop vldrw vstrh vstrw ldrsh pkhbt sxth sxtah mla mls smulbb smlabb smlalbb umull asrs asrl lsll csneg cneg usat blx eor vsqrt it ite itt itte itee ittt ittet itttt".split()
C = {}


def split(m):
    m = m.split(".")[0] if not m.startswith("v") else m
    b, *ty = m.split(".")
    if b in BASE:
        return b, None, ty
    for c in CC:
        if b.endswith(c) and b[:-2] in BASE:
            return b[:-2], c, ty
    raise Exception("unknown " + m)


NAMES = {}


def func(name):
    if name not in NAMES:
        NAMES[name] = find(name)
    return NAMES[name]


def find(name):
    m = (
        re.search(
            r"(?m)^([0-9a-f]{8}) <"
            + (r"\S*" + name + r"\S*" if isinstance(name, str) else "")
            + ">:$",
            T,
        )
        if isinstance(name, str)
        else re.search(r"(?m)^%08x <\S+>:$" % name, T)
    )
    a = int(m[0][:8], 16)
    if a in C:
        return a
    e = T.index("\n\n", m.end() + 2)
    L = []
    for l in T[m.end() : e].split("\n"):
        q = re.match(r"\s+([0-9a-f]+):\s+(\S.*)", l)
        if not q or re.match(r"([0-9a-f]{2} )+", q[2]):
            continue
        s = re.sub(r"\s*[@<].*", "", q[2]).split(None, 1)
        lit = re.search(r"@ 0x([0-9a-f]+)", l)
        ops = (
            [x.strip() for x in re.split(r",\s*(?![^\[{]*[\]}])", s[1])]
            if len(s) > 1
            else []
        )
        L.append((int(q[1], 16), split(s[0]), ops, int(lit[1], 16) if lit else None))
    for i, x in enumerate(L):
        C[x[0]] = (x[1], x[2], x[3], L[i + 1][0] if i + 1 < len(L) else None)
    return a


HOOKS = {}
HOOK = {"expf": lambda: S.__setitem__(0, f2u(f32(math.exp(u2f(S[0])))))}
EXPF = int(re.search(r"(?m)^([0-9a-f]{8}) <expf>:$", T)[1], 16)
LOG = int(
    re.search(r"(?m)^([0-9a-f]{8}) <_pw_log_tokenized_EncodeTokenizedLog>:$", T)[1], 16
)
r = {f"r{i}": 0 for i in range(13)}
r.update(sp=0, lr=0)
S = [0] * 32
F = dict(n=0, z=0, c=0, v=0)


def cond(c):
    n, z, cf, v = F["n"], F["z"], F["c"], F["v"]
    return dict(
        eq=z,
        ne=not z,
        hs=cf,
        lo=not cf,
        mi=n,
        pl=not n,
        vs=v,
        vc=not v,
        hi=cf and not z,
        ls=not cf or z,
        ge=n == v,
        lt=n != v,
        gt=not z and n == v,
        le=z or n != v,
    )[c]


def val(o):
    return int(o[1:], 0) & M32 if o[0] == "#" else r[o]


def shifted(x, s):
    k, a = s.split()
    a = val(a)
    return {"lsl": x << a, "lsr": x >> a, "asr": sg(x) >> a}[k] & M32


def nz(v):
    F["n"] = v >> 31
    F["z"] = v == 0


def addc(a, b, c, fl):
    v = a + b + c
    x = v & M32
    if fl:
        nz(x)
        F["c"] = v >> 32
        F["v"] = int((~(a ^ b) & (a ^ x)) >> 31 & 1)
    return x


def mem(o, i, pc_lit):  # address, handles write back
    b = o[i]
    q = [x.strip() for x in b.strip("[]!").split(",")]
    if q[0] == "pc":
        return pc_lit
    a = r[q[0]]
    if len(q) > 1:
        a += val(q[1]) if len(q) == 2 else shifted(r[q[1]], q[2])
    a &= M32
    if b.endswith("!"):
        r[q[0]] = a
    if len(o) > i + 1:
        r[q[0]] = r[q[0]] + val(o[i + 1]) & M32
    return a


regs = lambda s: [x.strip() for x in s.strip("{}").split(",")]


def call(name, *a, s=()):
    """r0.. from a, s0.. from s; returns r0"""
    for i, x in enumerate(a[:4]):
        r[f"r{i}"] = x & M32
    for i, x in enumerate(s):
        S[i] = f2u(x)
    r["sp"] = RAM + 0xF000 - 4 * len(a[4:])
    [wr(r["sp"] + 4 * i, x, 4) for i, x in enumerate(a[4:])]
    r["lr"] = 1
    pc = func(name)
    steps = 0
    while pc != 1:
        steps += 1
        assert steps < 200000
        if pc in (EXPF, LOG):
            if pc == EXPF:
                HOOK["expf"]()
            pc = r["lr"]
            continue
        if pc in HOOKS:
            HOOKS[pc]()
            pc = r["lr"] & ~1
            continue
        if pc not in C:
            func(pc)
        (b, c, ty), o, lit, nx = C[pc]
        nxt = nx
        if c and not cond(c):
            pc = nxt
            continue
        if b == "nop" or b[:2] == "it":
            pass
        elif b == "b":
            nxt = int(o[0], 16)
        elif b == "bl":
            r["lr"] = nx
            nxt = int(o[0], 16)
        elif b == "blx":
            r["lr"] = nx
            nxt = r[o[0]] & ~1
        elif b == "bx":
            nxt = r[o[0]]
        elif b in ("cbz", "cbnz"):
            if (r[o[0]] == 0) == (b == "cbz"):
                nxt = int(o[1], 16)
        elif b in ("push", "stm", "pop", "ldm"):
            l = regs(o[-1])
            reg = "sp" if len(o) == 1 else o[0].rstrip("!")
            a0 = r[reg]
            if b == "push":
                a0 -= 4 * len(l)
                r["sp"] = a0
            v = [
                None if b in ("push", "stm") else rd(a0 + 4 * i, 4)
                for i in range(len(l))
            ]
            if b == "pop" or b == "ldm" and o[0].endswith("!"):
                r[reg] = a0 + 4 * len(l)
            if b == "stm" and o[0].endswith("!"):
                r[reg] = a0 + 4 * len(l)
            for i, x in enumerate(l):
                if b in ("push", "stm"):
                    wr(a0 + 4 * i, r[x] if x != reg or b == "push" else a0, 4)
                elif x == "pc":
                    nxt = v[i]
                else:
                    r[x] = v[i]
        elif b in ("vpush", "vpop"):
            l = [int(x[1:]) for x in regs(o[0])]
            a0 = r["sp"] - (8 * len(l) if b == "vpush" else 0)
            r["sp"] = a0 + (0 if b == "vpush" else 8 * len(l))
            for i, d in enumerate(l):
                for h in (0, 1):
                    if b == "vpush":
                        wr(a0 + 8 * i + 4 * h, S[2 * d + h], 4)
                    else:
                        S[2 * d + h] = rd(a0 + 8 * i + 4 * h, 4)
        elif b in ("mov", "movs", "movw"):
            r[o[0]] = val(o[1])
            if b == "movs":
                nz(r[o[0]])
        elif b == "movt":
            r[o[0]] = r[o[0]] & 0xFFFF | val(o[1]) << 16
        elif b in ("mvn",):
            assert len(o) == 2
            r[o[0]] = ~val(o[1]) & M32
        elif b in (
            "add",
            "adds",
            "addw",
            "sub",
            "subs",
            "subw",
            "rsb",
            "rsbs",
            "adc",
            "adcs",
            "sbc",
            "sbcs",
            "cmp",
        ):
            fl = b in ("adds", "subs", "rsbs", "adcs", "sbcs", "cmp")
            if b == "cmp":
                d, x, y = None, r[o[0]], val(o[1])
                y = shifted(y, o[2]) if len(o) > 2 else y
            else:
                sh = o[-1] if o[-1][:3] in ("lsl", "lsr", "asr") else None
                p = o[:-1] if sh else o
                d = p[0]
                x, y = (r[p[0]], val(p[1])) if len(p) == 2 else (r[p[1]], val(p[2]))
                y = shifted(y, sh) if sh else y
            if b[:3] == "rsb":
                x, y = y, x
            v = (
                addc(x, y, 0, fl)
                if b[:3] == "add"
                else addc(x, y, F["c"], fl)
                if b[:3] == "adc"
                else addc(x, ~y & M32, F["c"] if b[:3] == "sbc" else 1, fl)
            )
            if d:
                r[d] = v
        elif b in ("and", "ands", "orr", "orrs", "bic", "teq", "tst"):
            sh = o[-1] if o[-1][:3] in ("lsl", "lsr", "asr") else None
            p = o[:-1] if sh else o
            assert len(p) in (2, 3)
            x, y = (r[p[0]], val(p[1])) if len(p) == 2 else (r[p[1]], val(p[2]))
            y = shifted(y, sh) if sh else y
            v = (
                {"a": x & y, "o": x | y, "b": x & ~y}[b[0]]
                if b not in ("teq", "tst")
                else x ^ y
                if b == "teq"
                else x & y
            )
            if b in ("ands", "orrs", "teq", "tst"):
                nz(v)
            if b not in ("teq", "tst"):
                r[o[0]] = v
        elif b in ("lsls", "lsl", "lsr", "lsrs", "asr"):
            x, y = (r[o[1]], val(o[2])) if len(o) == 3 else (r[o[0]], val(o[1]))
            r[o[0]] = {"lsl": x << y, "lsr": x >> y, "asr": sg(x) >> y}[b[:3]] & M32
            if b[-1] == "s":
                nz(r[o[0]])
        elif b == "eor":
            r[o[0]] = r[o[1]] ^ (shifted(r[o[2]], o[3]) if len(o) > 3 else val(o[2]))
        elif b == "vsqrt":
            S[int(o[0][1:])] = f2u(f32(math.sqrt(u2f(S[int(o[1][1:])]))))
        elif b == "asrs":
            r[o[0]] = sg(r[o[1]]) >> val(o[2]) & M32
            nz(r[o[0]])
        elif b == "asrl":
            v = (sg(r[o[1]]) << 32 | r[o[0]]) >> val(o[2])
            r[o[0]], r[o[1]] = v & M32, v >> 32 & M32
        elif b == "lsll":
            k = val(o[2])
            k = sg(k) if o[2][0] != "#" else k
            k = (k + 128) % 256 - 128
            v = r[o[1]] << 32 | r[o[0]]
            v = v << k if k >= 0 else v >> -k
            r[o[0]], r[o[1]] = v & M32, v >> 32 & M32
        elif b in ("mla", "mls"):
            r[o[0]] = r[o[3]] + (1 if b == "mla" else -1) * r[o[1]] * r[o[2]] & M32
        elif b == "umull":
            v = r[o[2]] * r[o[3]]
            r[o[0]], r[o[1]] = v & M32, v >> 32
        elif b in ("smulbb", "smlabb"):
            r[o[0]] = (
                h16(r[o[1]]) * h16(r[o[2]]) + (r[o[3]] if b == "smlabb" else 0) & M32
            )
        elif b == "smlalbb":
            v = (r[o[1]] << 32 | r[o[0]]) + h16(r[o[2]]) * h16(r[o[3]])
            r[o[0]], r[o[1]] = v & M32, v >> 32 & M32
        elif b == "pkhbt":
            r[o[0]] = r[o[1]] & 65535 | shifted(r[o[2]], o[3]) & 0xFFFF0000
        elif b == "sxth":
            r[o[0]] = h16(r[o[-1]]) & M32
        elif b == "sxtah":
            r[o[0]] = r[o[1]] + h16(r[o[2]]) & M32
        elif b == "csneg":
            r[o[0]] = r[o[1]] if cond(o[3]) else -r[o[2]] & M32
        elif b == "cneg":
            r[o[0]] = -r[o[1]] & M32 if cond(o[2]) else r[o[1]]
        elif b == "usat":
            r[o[0]] = max(0, min((1 << val(o[1])) - 1, sg(r[o[2]])))
        elif b == "lsrl":
            v = (r[o[1]] << 32 | r[o[0]]) >> val(o[2])
            r[o[0]], r[o[1]] = v & M32, v >> 32
        elif b in ("mul", "muls"):
            r[o[0]] = r[o[1]] * r[o[2]] & M32
        elif b == "udiv":
            r[o[0]] = r[o[1]] // r[o[2]]
        elif b == "sdiv":
            x, y = sg(r[o[1]]), sg(r[o[2]])
            r[o[0]] = int(abs(x) // abs(y) * (1 if (x < 0) == (y < 0) else -1)) & M32
        elif b in ("uxtb", "uxth"):
            r[o[0]] = r[o[-1]] & (255 if b == "uxtb" else 65535)
        elif b == "sxtb":
            v = r[o[-1]] & 255
            r[o[0]] = (v - 256 if v > 127 else v) & M32
        elif b == "ubfx":
            r[o[0]] = r[o[1]] >> val(o[2]) & (1 << val(o[3])) - 1
        elif b in ("csel", "csinc"):
            r[o[0]] = r[o[1]] if cond(o[3]) else r[o[2]] + (b == "csinc") & M32
        elif b == "cset":
            r[o[0]] = int(cond(o[1]))
        elif b == "cinc":
            r[o[0]] = r[o[1]] + int(cond(o[2])) & M32
        elif b == "ldrsh":
            r[o[0]] = h16(rd(mem(o, 1, lit), 2)) & M32
        elif b in ("ldr", "ldrb", "ldrh", "ldrsb"):
            v = rd(mem(o, 1, lit), {"ldr": 4, "ldrh": 2}.get(b, 1))
            r[o[0]] = v - 256 & M32 if b == "ldrsb" and v > 127 else v
        elif b in ("str", "strb", "strh"):
            v = r[o[0]]
            wr(mem(o, 1, lit), v, {"str": 4, "strh": 2}.get(b, 1))
        elif b == "ldrd":
            a0 = mem(o, 2, lit)
            r[o[0]], r[o[1]] = rd(a0, 4), rd(a0 + 4, 4)
        elif b == "strd":
            x, y = r[o[0]], r[o[1]]
            a0 = mem(o, 2, lit)
            wr(a0, x, 4)
            wr(a0 + 4, y, 4)
        elif b in ("vldr", "vstr"):
            i = int(o[0][1:])
            assert o[0][0] == "s"
            a0 = mem(o, 1, lit)
            if b == "vldr":
                S[i] = rd(a0, 4)
            else:
                wr(a0, S[i], 4)
        elif b == "vmov":
            x = (
                r[o[1]]
                if o[1] in r
                else S[int(o[1][1:])]
                if o[1][0] == "s"
                else f2u(float(o[1][1:]))
            )
            if o[0] in r:
                r[o[0]] = x
            else:
                S[int(o[0][1:])] = x
        elif b == "vcmp":
            x = u2f(S[int(o[0][1:])])
            y = 0.0 if o[1][0] == "#" else u2f(S[int(o[1][1:])])
            V = dict(n=x < y, z=x == y, c=x >= y, v=False)
        elif b == "vmrs":
            F.update({k: int(v) for k, v in V.items()})
        elif b in ("vselgt", "vseleq"):
            S[int(o[0][1:])] = S[int(o[1 if cond(b[4:]) else 2][1:])]
        elif b in ("vadd", "vsub", "vmul", "vdiv"):
            x, y = u2f(S[int(o[1][1:])]), u2f(S[int(o[2][1:])])
            S[int(o[0][1:])] = f2u(
                f32(
                    {
                        "vadd": lambda: x + y,
                        "vsub": lambda: x - y,
                        "vmul": lambda: x * y,
                        "vdiv": lambda: x / y if y else float("nan"),
                    }[b]()
                )
            )
        elif b == "vrinta":
            x = u2f(S[int(o[1][1:])])
            S[int(o[0][1:])] = f2u(math.floor(abs(x) + 0.5) * (1 if x >= 0 else -1))
        elif b == "vcvt":
            S[int(o[0][1:])] = (
                f2u(f32(float(S[int(o[1][1:])])))
                if ty == ["f32", "u32"]
                else {"u32": lambda x: max(0, min(M32, int(x)))}[ty[0]](
                    u2f(S[int(o[1][1:])])
                )
            )
        else:
            raise Exception(b)
        pc = nxt
    return r["r0"]


# ---- scenario: some hours of one value a second, motion windows, settings
W, MIN = 51200, 60000
base = (
    1798400040000 // (W * 150) * (W * 150)
)  # a common multiple of minute and window: 128 min
MINS = 100
age, rest, male = R.randint(18, 80), R.randint(45, 80), R.random() < 0.5
mx = 206 - 0.64 * age
z = sorted(R.sample(range(95, 175), 3))
hr = []
t = 70.0
goal = 80
for i in range(MINS * 60):
    if i % 600 == 0:
        goal = R.choice([60, 75, 95, 110, 130, 150, 175])
    t += (goal - t) / 90 + R.uniform(-1.5, 1.5)
    hr.append(
        (
            int(max(40, min(200, t))),
            R.choice([5, 5, 5, 4, 3, 2]) if (i // 700) % 5 == 4 else R.choice([5, 4]),
        )
    )
cyc = [
    R.choice([0, 0, 1, 10, 80, 89, 90, 91, 130, 200])
    if R.random() < 0.5
    else R.choice([0, 180])
    for _ in range(MINS * MIN // W + 1)
]
exp = []
# zones
Z = RAM + 0x100
wr(Z, 1, 1)
[wr(Z + 1 + i, z[i], 1) for i in range(3)]
A = RAM + 0x1000
cfg = struct.pack("<6fB3xfB3x", 1.92, 1.67, 0.64, 0.431304, 0.4, 0.3, 90, 0.6, 2)
ram[0x1000 : 0x1000 + 0x420] = bytes(0x420)
ram[0x1000 + 0x3F0 : 0x1000 + 0x3F0 + len(cfg)] = cfg
wr(A + 8, 60, 2)  # as the constructor leaves it; numbers from the app's setup
call(
    "19CardioLoadAlgorithm20SetUserConfiguration",
    A,
    2 if male else 1,
    f2u(f32(mx)),
    f2u(rest),
)
call("19CardioLoadAlgorithm10SetOnWristEb", A, 1)
O = RAM + 0x3000
NS = 10**6
T0 = 10**12
tot = 0.0
w = 0
for m in range(MINS):
    for s in range(60):
        ms = m * MIN + s * 1000
        while (w + 1) * W <= ms:
            g = cyc[w]
            call("CardioLoadAlgorithm20HandleGrokSampleData", A, 0, g << 16, 0, 0)
            w += 1
        v, acc = hr[m * 60 + s]
        call("algo_zone_minutes_bpm_update", Z, v, {5: 2, 4: 2, 3: 1}.get(acc, 0))
        tn = T0 + ms * NS
        call(
            "CardioLoadAlgorithm19HandleHeartRateDataEfy",
            A,
            0,
            tn & M32,
            tn >> 32,
            s=(float(v),),
        )
    end = (m + 1) * MIN
    while (w + 1) * W <= end:
        call("CardioLoadAlgorithm20HandleGrokSampleData", A, 0, cyc[w] << 16, 0, 0)
        w += 1
    q = call("algo_zone_minutes_60s_update", Z, cyc[w - 1], 0)
    if q >> 8:
        exp.append((end, 0, f"65537 {q >> 8} {q & 255}"))
    tn = T0 + end * NS
    call("CardioLoadAlgorithm22GenerateCardioLoadDataEy", O, A, tn & M32, tn >> 32)
    l = u2f(rd(O + 16, 4))
    if l:
        tot += l
        exp.append((end, 1, f"65545 {l:.2f}"))
# skin temperature: a value every 5 s and every 60 s, jumps, gaps between nights of data
B = RAM + 0x5000
ram[0x5000:0x5100] = bytes(256)
temps = []
rec = []
for step in (5000, 60000):
    B0 = RAM + 0x5000
    ram[0x5000:0x5100] = bytes(256)
    x = 33.0
    tt = base
    one = []
    got = []
    for i in range(504 if step == 60000 else 3600):
        x += R.uniform(-0.04, 0.04) + (
            R.choice([-1.5, 1.5]) if R.random() < 0.01 else 0
        )
        c = int(f32(x) * 100)
        amb = int(f32(x - 3) * 100)
        one.append((tt, f32(x), f32(x - 3)))
        k = 60000 // step
        if len(one) % k:
            tt += step
            continue  # the chip averages a minute before this function
        mean = lambda q: int(f32(f32(sum(v[q] for v in one[-k:]) / k) * 100))
        c, amb, tr = mean(1), mean(2), one[-k][0]
        for ty, v in ((1, c), (0, amb)):
            sp = RAM + 0x6000
            wr(sp, (tr - base + 10**6) * 2, 8)
            wr(sp + 8, tr // 1000, 4)
            wr(sp + 12, v, 4)
            out = RAM + 0x6100
            q = call("27ProcessAndRecordTemperature", sp, ty, B0, out)
            if q == 0:
                got.append((ty, bytes(ram[0x6100:0x6115])))
        tt += step
    for ty in (1, 0):
        if rd(B0 + ty * 0x1C + 0x15, 1):
            call("13MarkCompletedERNS0_23SensorTemperatureRecordE", B0 + ty * 0x1C)
            got.append((ty, bytes(ram[0x5000 + ty * 0x1C : 0x5000 + ty * 0x1C + 21])))
    temps.append(one)
    rec.append(got)
os.makedirs(WD, exist_ok=True)
p = f"{WD}/s{seed}.txt"
with open(p, "w") as f:
    print(base, *z, rest, age, int(male), file=f)
    for i, (v, a) in enumerate(hr):
        print("h", base + i * 1000, v, a, file=f)
    for i, v in enumerate(cyc):
        print("s", base + (i + 1) * W, v, file=f)
    for i, one in enumerate(temps):
        [print("t", i, a, b.hex(), c.hex(), file=f) for a, b, c in one]
o = subprocess.run(
    ["java", "-cp", CP, "com.android.clockwork.healthservices.C", p],
    capture_output=True,
    text=True,
)
assert o.returncode == 0, o.stderr[-900:]
L = o.stdout.split("\n")
got = [l[2:] for l in L if l[:2] == "d "]
want = [f"{(base + e - 1000)} {x}" for e, _, x in sorted(exp)]


def cmp(n, a, b):
    ok = a == b
    print("PASS" if ok else "FAIL", n, len(b))
    [
        print("  first difference", x, y)
        for x, y in [next((q for q in zip(a, b) if q[0] != q[1]), (len(a), len(b)))]
        if not ok
    ]
    return not ok


bad = cmp(
    "zone minutes",
    [x for x in got if " 65537" in x],
    [x for x in want if " 65537" in x],
) + cmp(
    "cardio load", [x for x in got if " 65545" in x], [x for x in want if " 65545" in x]
)
for i in (0, 1):
    for ty in (1, 0):
        bad += cmp(
            f"temperature {('5 s', '60 s')[i]} sensor {ty}",
            [l.split()[3] for l in L if l.startswith(f"r {i} {ty} ")],
            [b.hex() for t, b in rec[i] if t == ty],
        )
print("age", age, "rest", rest, "male", male, "zones", z, "total", round(tot, 2))
sys.exit(bad > 0)
