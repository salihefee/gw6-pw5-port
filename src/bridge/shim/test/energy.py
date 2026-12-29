#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Runs the Pixel chip's own calorie counter (profile, resting energy, 1 s, 30 s and 60 s events, conversion to kcal) and compares it with R930Energy.
usage: python3 -I energy.py <disassembly of mcu_wisteria_*_main.elf> <elf> <java class path> <work dir> [seed] [minutes] [single cases]"""

import sys, os

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "pixel.py")).read()
src = src[: src.index("# ---- scenario")]
EXTRA = """
        elif b == 'umlal': v = (r[o[1]] << 32 | r[o[0]]) + r[o[2]] * r[o[3]]; r[o[0]], r[o[1]] = v & M32, v >> 32 & M32
        elif b == 'uxtah': r[o[0]] = r[o[1]] + (r[o[2]] & 65535) & M32
        elif b == 'uxtab': r[o[0]] = r[o[1]] + (r[o[2]] & 255) & M32
        elif b == 'mvns': r[o[0]] = ~val(o[1]) & M32; nz(r[o[0]])
        elif b == 'cmn': addc(r[o[0]], shifted(val(o[1]), o[2]) if len(o) > 2 else val(o[1]), 0, True)
        elif b == 'vmla': x, y, w = (u2f(S[int(q[1:])]) for q in o); S[int(o[0][1:])] = f2u(f32(x + f32(y * w)))
        else: raise Exception(b)"""
assert src.count("\n        else: raise Exception(b)") == 1
src = src.replace("\n        else: raise Exception(b)", EXTRA).replace(
    "vsqrt it ite", "vsqrt umlal uxtah uxtab mvns cmn vmla it ite"
)
q = "q[2]).split(None, 1);"
assert src.count(q) == 1
src = src.replace(q, "q[2]).split(None, 1) or ['nop'];")
exec(src)  # llvm does not know one instruction on the way to a log line
r["zr"] = 0
MINS = int(sys.argv[6]) if len(sys.argv) > 6 else 60
CASES = int(sys.argv[7]) if len(sys.argv) > 7 else 1500
sym = lambda n: int(re.search(r"(?m)^([0-9a-f]{8}) <" + n + ">:$", T)[1], 16)
mem8 = {}
_rd, _wr = rd, wr


def rd(a, k):
    if 0x20000000 <= a < 0x30000000:
        return sum(mem8.get(a + i, 0) << 8 * i for i in range(k))
    return _rd(a, k)


def wr(a, v, k):
    if 0x20000000 <= a < 0x30000000:
        for i in range(k):
            mem8[a + i] = v >> 8 * i & 255
    else:
        _wr(a, v, k)


s64 = lambda lo, hi: (hi << 32 | lo) - ((hi >> 31) << 64)


def div(signed):
    a, b = (
        (s64(r["r0"], r["r1"]), s64(r["r2"], r["r3"]))
        if signed
        else (r["r1"] << 32 | r["r0"], r["r3"] << 32 | r["r2"])
    )
    q = abs(a) // abs(b) * (1 if (a < 0) == (b < 0) else -1)
    m = a - q * b
    r.update(r0=q & M32, r1=q >> 32 & M32, r2=m & M32, r3=m >> 32 & M32)


def copy():
    [wr(r["r0"] + i, rd(r["r1"] + i, 1), 1) for i in range(r["r2"])]


def clear():
    [wr(r["r0"] + i, 0, 1) for i in range(r["r1"])]


CTX, CONS, OBJ, STATS, CAL = 0x21000000, 0x24000000, 0x23000000, 0x22000000, 0x2006D784
got = []
nop = lambda: None
ret = lambda v: lambda: r.update(r0=v, r1=0)
HOOKS.update(
    {
        sym("__aeabi_ldivmod"): lambda: div(True),
        sym("__aeabi_uldivmod"): lambda: div(False),
        sym("__aeabi_memcpy8"): copy,
        sym("__aeabi_memclr8"): clear,
        sym("update_time"): nop,
        sym("broadcast_notification"): nop,
        sym("publish_event"): nop,
        sym("memcmp"): ret(1),
        sym("is_processing_enabled"): ret(1),
        sym("track_exercise"): ret(0),
        sym("increment_distance_steps_m"): nop,
        sym("set_steps"): nop,
        sym("chreGetTime"): ret(0),
        sym("get_algorithm_object"): lambda: r.update(r0=OBJ + r["r1"] * 0x1000),
        sym(r"_ZN4chre6fitbit8calories16CaloriesConsumer8OnSampleEyf"): lambda: (
            got.append(S[0])
        ),
    }
)
A = {
    k: sym(v)
    for k, v in dict(
        body="algo_set_body_data_unsafe",
        init="initializeCalorieCounter",
        prof=r"_ZN4chre6fitbit8calories16CaloriesConsumer17ConfigUserProfile\S+",
        rest=r"_ZN4chre6fitbit8calories16CaloriesConsumer22ConfigRestingHeartrate\S+",
        s30="runCalorieSleep30sEvent",
        s60="runCalorieCounter60sEvent",
        upd=r"_ZN4chre6fitbit\S+CaloriesUpdated\S+",
        step="pedometer_mimic_process_step",
        minute="pedometer_mimic_process_minute",
        acc="fbalg_autoSleep_ProcessSample",
        areset="fbalg_autoSleep_Reset",
        ainit="fbalg_autoSleep_Init",
    ).items()
}
q = [m.start() for m in re.finditer(r"(?m)^[0-9a-f]{8} <process_event_1s>:$", T)]
A["s1"] = next(
    int(T[i : i + 8], 16)
    for i in q
    if "runCalorieCounter1sEvent>" in T[i : T.index("\n\n", i)]
)
PED = 0x20051C78
assert "%08x" % PED in T[T.index("<pedometer_mimic_get_state>:") :][:300].replace(
    "0x", ""
)
SL = OBJ + 0x11000 + 0x9C
HYB = 0x201565E4


def boot():
    mem8.clear()
    got.clear()
    wr(0x2006D240, CTX, 4)
    wr(CTX + 0x60, STATS, 4)
    wr(CTX + 0xAC60, 0x101, 2)
    wr(CTX + 0xAC77, 1, 1)
    wr(CTX, 0xC000, 2)  # site settings as the chip's start leaves them
    call(A["body"], CTX, 0)
    call(A["init"], CAL)
    call(A["ainit"], SL)


def profile(cm, kg, age, sex):
    p = RAM + 0x100
    wr(p, f2u(cm), 4)
    wr(p + 4, f2u(kg), 4)
    wr(p + 8, age, 4)
    wr(p + 12, (1, 2, 0)[sex], 4)
    call(A["prof"], CONS, CTX, p)


def people():
    k = R.random()
    if k < 0.1:
        return []
    l = [
        (
            "p",
            f32(R.uniform(140, 205)),
            f32(R.uniform(38, 160)),
            R.randint(13, 95),
            R.choice([0, 1, 2]),
        )
    ]
    if k < 0.2:
        l = [("p", 0.0, 0.0, 0, R.choice([0, 1, 2]))]
    if R.random() < 0.8:
        l.insert(
            R.randint(0, 1),
            (
                "q",
                R.choice(
                    [
                        0,
                        30,
                        36,
                        37,
                        200,
                        R.randint(40, 90),
                        R.randint(40, 90),
                        R.randint(40, 90),
                    ]
                ),
            ),
        )
    return l


def setup(l):
    for x in l:
        if x[0] == "p":
            profile(*x[1:])
        else:
            call(A["rest"], CONS, CTX, x[1])


line = lambda x: " ".join(
    [x[0]] + [str(f2u(v)) if isinstance(v, float) else str(v) for v in x[1:]]
)
out, want = [], []
# ---- 1. single minutes, any combination
for c in range(CASES):
    if c % 10 == 0:
        boot()
        who = people()
        setup(who)
    hr = R.choice([0, 0, R.randint(1, 255), R.randint(35, 200), R.randint(35, 120)])
    n = R.choice(
        [0, 0, R.randint(1, 8), R.randint(60, 80), R.randint(0, 260), R.randint(0, 700)]
    )
    run = R.choice([0, n, R.randint(0, n)])
    arm = R.choice([0, 49, 50, 51, 400])
    rng = R.randint(0, 15)
    g = R.randint(0, 1)
    wr(CAL + 0x30, hr * 60, 4)
    wr(CAL + 0x34, 60 if hr else 0, 1)
    wr(CAL, arm, 2)
    wr(CAL + 0x15, g, 1)
    wr(CAL + 0x1C, rng, 1)
    wr(PED + 0x40, n, 4)
    wr(PED + 0x44, run, 4)
    b = rd(STATS + 0x1C, 4)
    call(A["s60"], CAL)
    want.append(f"c {rd(STATS + 0x1C, 4) - b} {rd(CAL + 0x15, 1)} {rd(CTX + 0xA, 2)}")
    out.append("n")
    out += map(line, who)
    out.append(f"c {hr} {n} {run} {arm} {rng} {g}")
# ---- 2. a stretch of time through the live path
boot()
who = people()
setup(who)
out.append("n")
out += map(line, who)
out.append("begin")
total = 0.0
steps = 0
hr = 65.0
goal = 65
nxt = None
rest_hr = 60
kinds = ["sit", "sleep", "walk", "run", "cycle", "off", "still", "stroll"]
ev = []
T0 = 600000
base = T0
for m in range(MINS):
    if m % 5 == 0:
        kind = R.choice(kinds)
    goal = dict(
        sit=72,
        sleep=50,
        walk=105,
        run=160,
        cycle=140,
        off=0,
        still=R.choice([75, 110, 130]),
        stroll=88,
    )[kind]
    gap = dict(
        walk=R.randint(480, 620), run=R.randint(330, 420), stroll=R.randint(700, 2500)
    ).get(kind)
    sense = kind in ("still", "cycle", "run") or R.random() < 0.1
    if gap and nxt is None:
        nxt = base + m * 60000 + 137
    g0 = [R.uniform(-0.6, 0.6) for _ in range(3)]
    amp = 0.004 if kind == "still" else R.choice([0.01, 0.025, 0.04, 0.2, 1.5, 3])
    for s in range(60):
        t = base + m * 60000 + s * 1000 + 500
        hr += (goal - hr) / 25 + R.uniform(-2, 2) if goal else 0
        v = int(max(38, min(205, hr)))
        acc = 1 if kind == "off" else R.choice([5, 5, 5, 4, 3, 2])
        ev.append((t, "h", v, acc))
        conf = {5: 2, 4: 2, 3: 1}.get(acc, 0)
        while gap and nxt < t + 500:
            steps += 1
            ev.append((nxt, "s", steps))
            ns = nxt * 10**6
            call(A["step"], PED, 0, ns & M32, ns >> 32)
            nxt += gap
        if not gap:
            nxt = None
        if sense:
            for i in range(20):
                a = [
                    int(
                        8192
                        * (
                            g0[k]
                            + amp * math.sin(i * 0.9 + s + k) * 0.5
                            + R.gauss(0, 0.001)
                        )
                    )
                    for k in range(3)
                ]
                ev.append((t - 500 + i * 50 + 3, "a", *a))
                P = RAM + 0x200
                for k in range(3):
                    wr(P + 2 * k, max(-24000, min(24000, a[k])), 2)
                call(A["acc"], SL, P)
        wr(CTX + 0x73, v, 1)
        wr(CTX + 0x74, conf, 1)
        wr(CTX + 0xAB1B, int(kind == "off"), 1)
        call(A["s1"], CTX)
        if s in (29, 59):
            call(A["s30"])
            call(A["areset"], SL)
    call(A["s60"], CAL)
    call(A["minute"], PED)
    call(A["upd"], CTX)
    total = f32(total + u2f(got[-1]))
    want.append(f"m {(m + 1) * 60000 + base} {f2u(total):08x}")
ev.sort(key=lambda e: e[0])
out += [" ".join(map(str, (e[1], e[0]) + e[2:])) for e in ev]
out.append(f"end {base + MINS * 60000 + 1000}")
os.makedirs(WD, exist_ok=True)
p = f"{WD}/e{seed}.txt"
open(p, "w").write("\n".join(out) + "\n")
o = subprocess.run(
    ["java", "-cp", CP, "com.android.clockwork.healthservices.E", p],
    capture_output=True,
    text=True,
)
assert o.returncode == 0, o.stderr[-900:]
L = o.stdout.split("\n")[:-1]
bad = 0
for k, n in (("c ", "single minutes"), ("m ", "running total, bit for bit, minutes")):
    a, b = [x for x in L if x[:2] == k], [x for x in want if x[:2] == k]
    ok = a == b
    bad += not ok
    print("PASS" if ok else "FAIL", n, len(b))
    if not ok:
        print(
            "  first difference (ours, chip)",
            next((q for q in zip(a, b) if q[0] != q[1]), (len(a), len(b))),
            next((i for i, q in enumerate(zip(a, b)) if q[0] != q[1]), None),
        )
print("people in the stretch:", who, "total", round(total, 2))
sys.exit(bad > 0)
