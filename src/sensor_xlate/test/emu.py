# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Runs our library together with Samsung's real driver code in an ARM emulator. Only the chip side and system libraries are imitated.
import struct, sys, subprocess, re
from unicorn import *
from unicorn.arm_const import *

U, DRV = sys.argv[1:3]
BREAK = sys.argv[3] if len(sys.argv) > 3 else ""
R = [UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3]
mu = Uc(UC_ARCH_ARM, UC_MODE_ARM)
mu.reg_write(UC_ARM_REG_C1_C0_2, mu.reg_read(UC_ARM_REG_C1_C0_2) | (0xF << 20))
mu.reg_write(UC_ARM_REG_FPEXC, 0x40000000)
STACK, HEAP, STUB = 0x70000000, 0x60000000, 0x50000000
mu.mem_map(STACK, 0x100000)
mu.mem_map(HEAP, 0x400000)
mu.mem_map(STUB, 0x10000)
mu.mem_write(STUB, b"\x1e\xff\x2f\xe1" * 0x4000)  # bx lr
heap = [HEAP + 16]
stubs = {}
order = []
imps = {}
log = []
prints = []


def w32(a, v):
    mu.mem_write(a, struct.pack("<I", v & 0xFFFFFFFF))


def r32(a):
    return struct.unpack("<I", mu.mem_read(a, 4))[0]


def cs(a):
    b = b""
    while a and mu.mem_read(a, 1) != b"\0":
        b += bytes(mu.mem_read(a, 1))
        a += 1
    return b.decode(errors="replace")


def alloc(n):
    a = heap[0]
    heap[0] = (a + n + 31) & ~15
    return a


def text(s):
    a = alloc(len(s) + 1)
    mu.mem_write(a, s.encode() + b"\0")
    return a


def stub(n):
    if n not in stubs:
        stubs[n] = STUB + 4 * len(order)
        order.append(n)
    return stubs[n]


def load(path, base):
    d = open(path, "rb").read()
    ph = struct.unpack_from("<I", d, 28)[0]
    n = struct.unpack_from("<H", d, 44)[0]
    dyn = None
    top = 0
    segs = []
    for i in range(n):
        t, o, v, _, fs, ms, fl, _a = struct.unpack_from("<8I", d, ph + 32 * i)
        if t == 1:
            segs.append((o, v, fs))
            top = max(top, v + ms)
        if t == 2:
            dyn = v
    mu.mem_map(base, (top + 0xFFFF) & ~0xFFF)
    for o, v, fs in segs:
        mu.mem_write(base + v, d[o : o + fs])
    sy = subprocess.run(
        ["llvm-readelf", "-W", "--dyn-syms", path], capture_output=True, text=True
    ).stdout
    S = {}
    for l in sy.splitlines():
        p = l.split()
        if len(p) >= 8 and p[0][:-1].isdigit() and p[6] != "UND":
            S[p[7].split("@")[0]] = base + int(p[1], 16)
    rl = subprocess.run(
        ["llvm-readelf", "-rW", path], capture_output=True, text=True
    ).stdout
    for l in rl.splitlines():
        m = re.match(
            r"([0-9a-f]{8})\s+[0-9a-f]+\s+(R_ARM_\w+)\s*(?:([0-9a-f]+)\s+(\S+))?", l
        )
        if not m:
            continue
        a = base + int(m[1], 16)
        if m[2] == "R_ARM_RELATIVE":
            w32(a, r32(a) + base)
        elif m[2] in ("R_ARM_JUMP_SLOT", "R_ARM_GLOB_DAT", "R_ARM_ABS32"):
            nm = m[4].split("@")[0]
            add = r32(a) if m[2] == "R_ARM_ABS32" else 0
            if nm in IMIT or nm not in S:
                w32(a, (alloc(64) if nm == "__stack_chk_guard" else stub(nm)) + add)
            else:
                w32(a, S[nm] + add)
        else:
            raise SystemExit("relocation " + l)
    return S


# --- imitated parts
HUB = "_ZN7android13HubConnection"
CTOR = "_ZN7android13HubConnectionC1Ev"
SENS = [
    (1, 1, "acc", 0),
    (0x41, 26, "wrist_tilt_gesture", 7),
    (0x48, 69655, "Samsung wrist down Sensor", 6),
    (0x4C, 69659, "offbody", 1),
    (0x53, 21, "heart", 2),
]
if BREAK == "nodown":
    SENS = [s for s in SENS if s[0] != 0x48]
if BREAK == "variant":
    SENS.append((0x54, 26, "own variant", 6))
chip = []
out = []
hubobj = [0]
tid = [7]


def a(i):
    return mu.reg_read(R[i]) if i < 4 else r32(mu.reg_read(UC_ARM_REG_SP) + 4 * (i - 4))


def ctor():
    # only the chip connection is imitated; the driver's own constructor runs for real
    hubobj[0] = a(0)
    z = alloc(64)
    w32(a(0), z + 32)


def slist():
    v = a(1)
    p = alloc(0x44 * len(SENS))
    for i, (h, t, n, f) in enumerate(SENS):
        mu.mem_write(
            p + 0x44 * i,
            struct.pack(
                "<IIiiifffiII",
                text(n),
                text("Samsung"),
                1,
                h,
                t,
                1.0,
                1.0,
                0.1,
                -1 if t in (26, 69655) else 10000,
                0,
                0,
            )
            + struct.pack(
                "<IIiI", text("t%d" % t), text("perm") if t > 65536 else text(""), 0, f
            ).ljust(24, b"\0"),
        )
    w32(v, p)
    w32(v + 4, p + 0x44 * len(SENS))
    w32(v + 8, p + 0x44 * len(SENS))


def hs(o, s, n):
    w32(o, s)
    w32(o + 8, n)
    mu.mem_write(o + 12, b"\0")


def conv():  # as in AOSP convertFromSensorEvent
    s, e = a(0), a(1)
    ty = r32(s + 8)
    mu.mem_write(
        e,
        bytes(mu.mem_read(s + 16, 8))
        + struct.pack("<ii", r32(s + 0x1C) if ty == 0 else r32(s + 4), ty)
        + bytes(mu.mem_read(s + 24, 64)),
    )


refuse = set()


def act():
    chip.append(("on" if a(2) & 255 else "off", a(1)))
    return -1 if a(1) in refuse else 0


def bat():
    chip.append(("rate", a(1), a(2) | a(3) << 32))
    return 0


def flush():
    h = a(1)
    known = h in [s[0] for s in SENS]
    if not known:
        return -1
    e = alloc(0x68)
    mu.mem_write(e, b"\0" * 0x68)
    w32(e + 4, h)
    w32(e + 0x18, 1)
    w32(e + 0x1C, h)
    post([bytes(mu.mem_read(e, 0x68))], 0, True)
    return 0


IMIT = {
    CTOR: ctor,
    HUB
    + "20updateSensorInfoListEPNSt3__16vectorI8sensor_tNS1_9allocatorIS3_EEEE": slist,
    HUB + "14sensorActivateEib": act,
    HUB + "11sensorBatchEixx": bat,
    HUB + "11sensorFlushEi": flush,
}
SH = {
    "dlopen": lambda: 0 if BREAK == "nodriver" else 0x1234,
    "dlsym": lambda: D.get(cs(a(1)), 0),
    "dlerror": lambda: text("none"),
    "pthread_once": lambda: call(a(1)),
    "pthread_mutex_lock": lambda: lk(1),
    "pthread_mutex_unlock": lambda: lk(-1),
    "gettid": lambda: tid[0],
    "malloc": lambda: alloc(a(0)),
    "_Znwj": lambda: alloc(a(0)),
    "_Znaj": lambda: alloc(a(0)),
    "memcpy": lambda: (mu.mem_write(a(0), bytes(mu.mem_read(a(1), a(2)))), a(0))[1],
    "__cxa_guard_acquire": lambda: 1,
    "_ZN7android8hardware11hidl_stringC1Ev": lambda: (
        mu.mem_write(a(0), b"\0" * 16),
        a(0),
    )[1],
    "_ZN7android8hardware11hidl_stringaSEPKc": lambda: hs(a(0), a(1), len(cs(a(1)))),
    "_ZN7android8hardware11hidl_stringaSEOS1_": lambda: mu.mem_write(
        a(0), bytes(mu.mem_read(a(1), 16))
    ),
    "_ZN7android8hardware7sensors4V1_014implementation22convertFromSensorEventERK15sensors_event_tPNS2_5EventE": conv,
    "__aeabi_memcpy": lambda: mu.mem_write(a(0), bytes(mu.mem_read(a(1), a(2)))),
}
QUIET = {
    "_ZN7android7RefBaseC2Ev",
    "free",
    "_ZdlPvj",
    "_ZdaPvj",
    "_ZN7android8hardware11hidl_stringD1Ev",
    "__cxa_guard_release",
    "__cxa_atexit",
    "__cxa_finalize",
    "__register_atfork",
    "_ZN7android14sp_report_raceEv",
    "_ZNK7android7RefBase9incStrongEPKv",
    "_ZNK7android7RefBase9decStrongEPKv",
    "_ZN7android8hardware7sensors4V2_014implementation14ScopedWakelockC1EOS4_",
    "_ZN7android8hardware7sensors4V2_014implementation14ScopedWakelockD1Ev",
}
held = [0]


def lk(d):
    held[0] += d
    assert held[0] in (0, 1), "lock taken twice"
    return 0


def logp():
    prints.append(cs(a(1)) + ": " + cs(a(2)))


SH["__android_log_print"] = logp
CB = {}  # python functions the driver calls


def hook(u, ad, size, _):
    i = (ad - STUB) // 4
    if i >= len(order):
        return
    n = order[i]
    f = IMIT.get(n) or CB.get(n) or SH.get(n)
    if not f:
        if n in QUIET:
            return
        raise SystemExit("call without imitation: " + n)
    lr = mu.reg_read(UC_ARM_REG_LR)
    r = f()
    mu.reg_write(UC_ARM_REG_LR, lr)
    if isinstance(r, int):
        mu.reg_write(R[0], r & 0xFFFFFFFF)


mu.hook_add(UC_HOOK_CODE, hook, begin=STUB, end=STUB + 0xFFFF)
END = STUB + 0xFFF0
depth = [0]


def call(f, *args):
    ctx = mu.context_save()
    sp = (mu.reg_read(UC_ARM_REG_SP) or STACK + 0xFF000) - 0x400 & ~7
    st = args[4:]
    for i, x in enumerate(st):
        w32(sp + 4 * i, x)
    mu.reg_write(UC_ARM_REG_SP, sp)
    [mu.reg_write(R[i], x & 0xFFFFFFFF) for i, x in enumerate(args[:4])]
    mu.reg_write(UC_ARM_REG_LR, END)
    mu.emu_start(f, END, count=2000000)
    r = mu.reg_read(R[0])
    pc = mu.reg_read(UC_ARM_REG_PC)
    assert pc == END, hex(pc)
    mu.context_restore(ctx)
    return r


D = {}
mu.reg_write(UC_ARM_REG_SP, STACK + 0xFF000)
D.update(load(DRV, 0x10000000))
if BREAK == "table":
    D[
        "_ZN7android8hardware7sensors4V2_16subhal14implementation13SensorsSubHal5flushEi"
    ] += 8
W = load(U, 0x20000000)
v = alloc(4)
obj = call(W["sensorsHalGetSubHal_2_1"], v)
obj2 = call(W["sensorsHalGetSubHal_2_1"], v)
assert obj == obj2
bad = 0


def ok(n, c, x=""):
    global bad
    bad += not c
    print("ok  " if c else "FAIL", n, x if not c else "")


if BREAK == "nodriver":
    ok("driver missing: nothing returned, no crash", obj == 0)
    sys.exit(bad)
if BREAK == "table":
    pass
own = 0x20000000 <= r32(obj) < 0x20100000
ok("version 2.1 passed on", r32(v) == 0x2010000)
if BREAK == "table":
    ok(
        "unknown function table: driver returned untouched",
        not own
        and r32(obj + 4)
        == D[
            "_ZTVN7android8hardware7sensors4V2_16subhal14implementation13SensorsSubHalE"
        ]
        + 0x88,
    )
    sys.exit(bad)
ok("our functions in place", own)


def vcall(slot, *x):
    t = r32(obj)
    ret = alloc(64)
    mu.mem_write(ret, b"\xaa" * 64)
    call(r32(t + 4 * slot), ret, obj, *x)
    return struct.unpack("<i", mu.mem_read(ret + 0x18, 4))[0]


got = []


def recv():
    p, n = r32(a(1)), r32(a(1) + 8)
    for i in range(n):
        q = p + 0x70 * i
        got.append(
            (
                r32(q),
                r32(q + 0x2C),
                cs(r32(q + 8)),
                r32(q + 0x6C),
                r32(q + 0x10),
                struct.unpack("<i", mu.mem_read(q + 0x4C, 4))[0],
            )
        )


CB["recv"] = recv
vt = alloc(32)
[w32(vt + 4 * i, stub("recv")) for i in range(7)]
fo = alloc(8)
w32(fo, vt)
fn = alloc(32)
w32(fn + 16, fo)
vcall(23, fn)
if BREAK in ("nodown", "variant"):
    ok(
        "list unchanged",
        len(got) == len(SENS) and [g[0] for g in got] == [s[0] for s in SENS],
    )
else:
    ok(
        "driver sensors unchanged in the list",
        [(g[0], g[1], g[2], g[3]) for g in got[:-1]] == SENS,
        got,
    )
    q = got[-1]
    ok(
        "variant: own number, type 26, does not wake",
        q[0] == 0x1000
        and q[1] == 26
        and q[3] == 6
        and q[4] == len(q[2])
        and q[5] == -1,
        q,
    )
# events: Android's receiver
wl = [0]


def acb():
    wl[0] = a(2) & 255


def pcb():
    b, e = r32(a(1)), r32(a(1) + 4)
    out.append(
        (
            wl[0],
            [
                (
                    struct.unpack("<i", mu.mem_read(x + 8, 4))[0],
                    r32(x + 12),
                    struct.unpack("<f", mu.mem_read(x + 16, 4))[0]
                    if r32(x + 12)
                    else "flush",
                    struct.unpack("<q", mu.mem_read(x, 8))[0],
                )
                for x in range(b, e, 0x50)
            ],
        )
    )


CB["mkwl"] = acb
CB["pev"] = pcb
cvt = alloc(0x100)
w32(cvt + 0x40, stub("pev"))
w32(cvt + 0x44, stub("mkwl"))
vb = cvt
w32(vb - 12, 0) if False else None
cbk = alloc(16)
w32(cbk, cvt)
mu.mem_write(cvt - 12, b"\0" * 12)
w32(obj + 8, cbk)
w32(hubobj[0] + 0x38, obj + 4)


def ev(h, t, val, ts):
    return (
        struct.pack("<iiiiq", 1, h, t, 0, ts)
        + struct.pack("<16f", val, *[0] * 15)
        + b"\0" * 16
    )


WAKE = {0x41}


def post(evs, wake=None, raw=False):
    p = alloc(0x68 * len(evs))
    mu.mem_write(p, b"".join(evs))
    s = obj + 4
    wake = (
        any(struct.unpack_from("<i", e, 4)[0] in WAKE for e in evs)
        if wake is None
        else wake
    )
    call(r32(r32(s) + 8), s, p, len(evs), int(wake))


def go(*e):
    out.clear()
    post([ev(*x) for x in e])
    return [(w, [(h, t, x) for h, t, x, _ in l]) for w, l in out]


UP = (0x41, 26, 1.0, 111)
DN = (0x48, 69655, 1.0, 222)
AC = (1, 1, 9.5, 333)


def sw(h, on):
    chip.clear()
    r = vcall(15, h, on)
    return r, list(chip)


if BREAK in ("nodown", "variant"):
    ok("switching goes straight through", sw(0x41, 1) == (0, [("on", 0x41)]))
    ok(
        "events go straight through",
        go(UP, AC) == [(1, [(0x41, 26, 1.0), (1, 1, 9.5)])],
    )
    sys.exit(bad)
Q = 0x1000
S1 = 10**9
ok("nothing on: turned away is dropped", go(DN) == [])
ok("other sensors pass", go(AC) == [(0, [(1, 1, 9.5)])])
ok("other sensor switches straight through", sw(0x53, 1) == (0, [("on", 0x53)]))
ok(
    "tilt on: also turned away, 1 s rate",
    sw(0x41, 1) == (0, [("on", 0x41), ("rate", 0x48, S1), ("on", 0x48)]),
    chip,
)
ok("raised passes unchanged", go(UP) == [(1, [(0x41, 26, 1.0)])])
ok("turned away becomes 26 = 0, keeps awake", go(DN) == [(1, [(0x41, 26, 0.0)])], out)
out.clear()
post([ev(*DN)])
ok("time stamp kept", out[0][1][0][3] == 222)
ok(
    "mixed batch keeps its order",
    [x for w, l in go(AC, DN, UP, AC) for x in l]
    == [(1, 1, 9.5), (0x41, 26, 0.0), (0x41, 26, 1.0), (1, 1, 9.5)],
    out,
)
ok(
    "value 0 from the chip is not passed as turned away",
    go((0x48, 69655, 0.0, 1)) == [],
)
ok(
    "variant on too: no new rate, driver keeps it on",
    sw(Q, 1) == (0, [("on", 0x48)]),
    chip,
)
ok("both get it", go(DN) == [(1, [(0x41, 26, 0.0)]), (0, [(Q, 26, 0.0)])], out)
ok(
    "raise reaches both",
    [x for w, l in go(UP) for x in l] == [(0x41, 26, 1.0), (Q, 26, 1.0)],
    out,
)
ok(
    "tilt off: turned away stays on for the variant",
    sw(0x41, 0) == (0, [("off", 0x41)]),
    chip,
)
ok("variant alone: never holds the watch awake", go(DN) == [(0, [(Q, 26, 0.0)])], out)
ok(
    "Samsung sensor asked for directly",
    sw(0x48, 1)[0] == 0 and go(DN) == [(0, [(0x48, 69655, 1.0)]), (0, [(Q, 26, 0.0)])],
    out,
)
ok(
    "variant off: stays on for the direct user",
    sw(Q, 0)[0] == 0 and ("off", 0x48) not in chip,
    chip,
)
ok("direct user still served", go(DN) == [(0, [(0x48, 69655, 1.0)])], out)
ok("last one off: chip off", sw(0x48, 0) == (0, [("off", 0x48)]), chip)
ok("off twice is harmless", sw(Q, 0)[0] == 0 and ("on", 0x48) not in chip)
chip.clear()
r = vcall(17, Q, 0, 200000000, 0, 0, 0)
ok(
    "rate for the variant goes to the real sensor",
    r == 0 and chip == [("rate", 0x48, 200000000)],
    chip,
)
chip.clear()
vcall(17, 0x41, 0, 200000000, 0, 0, 0)
ok("rate for tilt unchanged", chip == [("rate", 0x41, 200000000)], chip)
out.clear()
r = vcall(18, Q)
ok(
    "flush of the variant answered under its number",
    r == 0 and [(w, l[0][0], l[0][2]) for w, l in out] == [(0, Q, "flush")],
    out,
)
out.clear()
r = vcall(18, 0x48)
ok("flush of the Samsung sensor unchanged", r == 0 and out[0][1][0][0] == 0x48, out)
ok("flush of an unknown number refused", vcall(18, 0x60) < 0)
sw(0x41, 1)
[vcall(15, s, 0) for s in (1, 0x41, 0x48, 0x4C, 0x53, Q)]
ok(
    "Android restart (everything off): clean",
    go(DN) == [] and sw(0x41, 1)[1][-1] == ("on", 0x48),
)
refuse.add(0x48)
sw(0x41, 0)
ok(
    "turned away refused: tilt still works",
    sw(0x41, 1)[0] == 0 and go(UP) == [(1, [(0x41, 26, 1.0)])],
)
ok(
    "variant refused: Android is told",
    sw(Q, 1)[0] != 0 and go(UP) == [(1, [(0x41, 26, 1.0)])],
    out,
)
refuse.clear()
ok(
    "next request tries again and works",
    sw(Q, 1) == (0, [("rate", 0x48, S1), ("on", 0x48)])
    and go(DN) == [(1, [(0x41, 26, 0.0)]), (0, [(Q, 26, 0.0)])],
    (chip, out),
)
sw(Q, 0)
sw(0x41, 0)
refuse.add(0x41)
ok(
    "tilt refused: Android is told, nothing left on",
    sw(0x41, 1)[0] != 0 and ("on", 0x48) not in chip and go(DN) == [],
    chip,
)
refuse.clear()
ok(
    "tilt works afterwards",
    sw(0x41, 1) == (0, [("on", 0x41), ("rate", 0x48, S1), ("on", 0x48)]),
    chip,
)
sw(0x41, 0)
# every other function of the table must be the driver's own
vtb = D["_ZTVN7android8hardware7sensors4V2_16subhal14implementation13SensorsSubHalE"]
diff = [i for i in range(-3, 29) if r32(r32(obj) + 4 * i) != r32(vtb + 12 + 4 * i)]
ok("only the 5 meant functions replaced", diff == [15, 17, 18, 23, 28], diff)
diff = [i for i in range(-2, 3) if r32(r32(obj + 4) + 4 * i) != r32(vtb + 0x88 + 4 * i)]
ok("second table: only event delivery", diff == [2], diff)
ok("lock free at the end", held[0] == 0)
print("failed:", bad)
sys.exit(bad)
