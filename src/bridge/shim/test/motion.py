#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Runs the Pixel chip's own motion analysis (Fbalg_Grok_*) on random movement; compares motion strength (feature 2) with our Java code.
usage: python3 -I motion.py <disassembly> <elf> <java class path or -> <work dir> [seed]"""

import sys, os

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "pixel.py")).read()
exec(src[: src.index("# ---- scenario")])
sym = lambda n: int(re.search(r"(?m)^([0-9a-f]{8}) <" + n + ">:$", T)[1], 16)


def clear():
    for i in range(r["r1"]):
        wr(r["r0"] + i, 0, 1)


def divs():
    a, b = (r["r1"] << 32 | r["r0"]), (r["r3"] << 32 | r["r2"])
    a -= (a >> 63) << 64
    b -= (b >> 63) << 64
    q = abs(a) // abs(b) * (1 if (a < 0) == (b < 0) else -1)
    m = a - q * b
    r.update(r0=q & M32, r1=q >> 32 & M32, r2=m & M32, r3=m >> 32 & M32)


def divu():
    a, b = (r["r1"] << 32 | r["r0"]), (r["r3"] << 32 | r["r2"])
    q, m = divmod(a, b) if b else (0, 0)
    r.update(r0=q & M32, r1=q >> 32, r2=m & M32, r3=m >> 32)


zero = lambda: r.update(r0=0, r1=0)
HOOKS.update(
    {
        0x32374: clear,
        0xF6F0: divs,
        0x587C: divu,
        sym("steps_was_peak_detected"): zero,
        0x3A94: zero,
        sym("get_realtime_context_ms"): zero,
        sym("algo_generate_grok_feature_records"): zero,
    }
)
_wr = wr


def wr(a, v, k):
    if 0x200D3720 <= a < 0x200D3728:
        return
    _wr(a, v, k)


G = RAM + 0x100
call("Fbalg_Grok_initProcessor", G)
N = 2048 + 1024 * 5
xs = []
want = []
amp = 0.1
f = 1.8
d = [0.3, -0.4, 0.87]
for i in range(N):
    if i % 512 == 0:
        amp = R.choice(
            [0, 0.005, 0.01, 0.015, 0.02, 0.025, 0.03, 0.05, 0.1, 0.3, 1.2, 4]
        )
        f = R.uniform(0.3, 4)
        d = [R.uniform(-1, 1) for _ in range(3)]
        q = math.sqrt(sum(v * v for v in d)) or 1
        d = [v / q for v in d]
    w = math.sin(2 * math.pi * f * i / 20) * amp
    a = [
        max(
            -32767, min(32767, int(8192 * (v * (1 + w) + R.gauss(0, 0.001 + amp / 20))))
        )
        for v in d
    ]
    xs.append(a)
    P = RAM + 0x8000
    [wr(P + 2 * j, v, 2) for j, v in enumerate(a)]
    call("Fbalg_Grok_PushAccelSample", G, P)
    if call("Fbalg_Grok_CalculateFeatures", G):
        want.append(f"{i + 1} {rd(G + 0x2D2, 1)}")
        call("Fbalg_Grok_FlushBuffer", G)
os.makedirs(WD, exist_ok=True)
p = f"{WD}/m{seed}.txt"
open(p, "w").write("".join("%d %d %d\n" % tuple(a) for a in xs))
print("Pixel:", want)
if CP != "-":
    o = subprocess.run(
        ["java", "-cp", CP, "com.android.clockwork.healthservices.M", p],
        capture_output=True,
        text=True,
    )
    assert o.returncode == 0, o.stderr[-900:]
    got = o.stdout.split("\n")[:-1]
    print(
        "PASS" if got == want else "FAIL",
        "motion strength",
        len(want),
        "" if got == want else got,
    )
    sys.exit(got != want)
