# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Simulated nights for the recorder: python3 -I nights.py <r930night built with -DSIM> <new work dir>"""

import subprocess, sys, os, struct, glob, shutil

B, W = sys.argv[1:]
H = 3600
M = 60
bad = 0


def pk(a, b):
    return [(t, "31", 0) for t in range(a + 300, b, 300)] + [
        (t, "36", 600) for t in range(a + 600, b, 600)
    ]


def recs(p):
    d = open(p, "rb").read()
    o = 0
    r = []
    while o + 12 <= len(d):
        k, t, n, w = struct.unpack_from("<cBHq", d, o)
        assert o + 12 + n <= len(d), "half record"
        r.append((k.decode(), t, w, d[o + 12 : o + 12 + n]))
        o += 12 + n
    assert o == len(d)
    return r


def run(name, parts, want, extra=None, shim=True, want_=5):
    """want: list of files as (asleep packets 30, sleep packets 31, seconds of 36), None = any"""
    global bad
    d = f"{W}/{name}"
    os.makedirs(d + "/hand")
    want_ is None or open(d + "/hand/want", "wb").write(bytes([want_]))
    out = ""
    wall = 1798400000000
    for i, ev in enumerate(parts):
        if callable(ev):
            ev(d)
            continue
        ev = sorted(ev, key=lambda x: x[0])
        open(d + "/s.txt", "w").write("".join("%d %s %d\n" % e for e in ev))
        e = dict(
            SIM_FILE=d + "/s.txt",
            SIM_WALL=str(wall),
            TZ="Etc/GMT-3",
            ASAN_OPTIONS="detect_leaks=0",
        )
        if shim:
            e["SIM_SHIM"] = d + "/hand"
        p = subprocess.run(
            [B, d, d + "/hand"], env=e, capture_output=True, text=True, timeout=100
        )
        out += f"--- run {i} exit {p.returncode}\n" + p.stdout + p.stderr
        wall += ev[-1][0] * 1000 + 60000
    open(d + "/log.txt", "w").write(out)
    err = []
    f = sorted(glob.glob(d + "/hand/2*"))
    got = []
    for x in f:
        r = recs(x)
        got.append(
            (
                sum(k == "D" and t == 30 for k, t, _, _ in r),
                sum(k == "D" and t == 31 for k, t, _, _ in r),
                sum(b[10] | b[11] << 8 for k, t, _, b in r if k == "D" and t == 36),
            )
        )
        if not (r[0][0] == "D" and r[0][1] in (30, 31)):
            err.append("first record " + str(r[0][:2]))
    if want is not None and (
        len(got) != len(want)
        or any(
            w is not None and abs(g - w) > (1 if i < 2 else 600)
            for a, b in zip(got, want)
            for i, (g, w) in enumerate(zip(a, b))
        )
    ):
        err.append(f"files {got}, wanted {want}")
    for s in ("ERROR", "runtime error", "!!"):
        if s in out:
            err.append(s)
    if extra and (e := extra(d, out)):
        err.append(e)
    print("PASS" if not err else "FAIL", name, got, *err)
    bad += bool(err)


from concurrent.futures import ThreadPoolExecutor

ex = ThreadPoolExecutor(8)
fs = []
Q = lambda *a, **k: fs.append(ex.submit(run, *a, **k))  # mostly waiting, so in parallel
S = lambda t, v=960: (t, "sleep", v)
K = lambda t, v=0: (t, "wake", v)
E = lambda t: (t, "end", 0)
N = 1 * H
has = lambda *w: lambda d, o: next((f"missing: {x}" for x in w if x not in o), None)
no = lambda *w: lambda d, o: next((f"unwanted: {x}" for x in w if x in o), None)
Q(
    "ordinary",
    [[S(N), *pk(N, 8 * H), K(8 * H), E(9 * H)]],
    [(2, 83, 25200)],
    has("night over (awake)", "shim: sent", "screen on"),
)
Q(
    "charger",
    [[S(N), *pk(N, 8 * H), K(8 * H), (8 * H + 300, "charge", 1), E(8 * H + 900)]],
    [(2, 83, 25200)],
    has("on the charger"),
)
Q(
    "charger_asleep",
    [[S(N), *pk(N, 6 * H), (6 * H + 60, "charge", 1), E(7 * H)]],
    [(1, 59, 17700)],
    has("on the charger"),
)
Q(
    "taken_off",
    [[S(N), *pk(N, 6 * H), (6 * H, "worn", 0), E(7 * H)]],
    [(1, 59, 17700)],
    has("off the wrist"),
)
Q(
    "up_and_back",
    [
        [
            S(N),
            *pk(N, 4 * H),
            K(4 * H),
            S(4 * H + 900),
            *pk(4 * H + 900, 8 * H),
            K(8 * H),
            E(9 * H),
        ]
    ],
    [(4, 79, None)],
    has("asleep again"),
)
Q(
    "two_sleeps",
    [[S(N), *pk(N, 4 * H), K(4 * H), S(6 * H), *pk(6 * H, 9 * H), K(9 * H), E(10 * H)]],
    [(2, 35, None), (2, 35, None)],
)
Q(
    "forced_wake",
    [[S(N), *pk(N, 5 * H), K(5 * H, 1), E(6 * H)]],
    [(2, 47, None)],
    has("night over (awake)"),
)
Q(
    "wake_missed",
    [[S(N), *pk(N, 5 * H), E(7 * H)]],
    [(1, 47, None)],
    has("taken as awake", "night over (awake)"),
)
Q(
    "wake_missed_not",
    [[S(N), *pk(N, 3 * H), *pk(3 * H + 2400, 6 * H), K(6 * H), E(7 * H)]],
    [(2, None, None)],
    has("taken as awake", "asleep again"),
)
Q("sleep_missed", [[*pk(N, 6 * H), K(6 * H), E(7 * H)]], [(1, 59, None)])
Q(
    "flush_answer",
    [[S(N), *pk(N, 5 * H), K(5 * H), (5 * H + 30, "31", 1), E(6 * H)]],
    [(2, 48, None)],
    no("asleep again"),
)
Q(
    "flush_late",
    [[S(N), *pk(N, 5 * H), K(5 * H), (6 * H, "31", 1), E(7 * H)]],
    [(2, 47, None)],
)
Q(
    "battery",
    [[S(N), *pk(N, 3 * H), (3 * H, "bat", 14), *pk(3 * H, 6 * H), K(6 * H), E(7 * H)]],
    [(2, 59, 7200)],
    has("battery 14"),
)
Q(
    "storage",
    [[S(N), *pk(N, 3 * H), (3 * H, "free", 3000), *pk(3 * H, 4 * H), E(4 * H)]],
    [(1, None, None)],
    has("storage low", "not recorded"),
)
Q(
    "chip_reset",
    [
        [
            S(N),
            *pk(N, 3 * H),
            (3 * H + 100, "reset", 0),
            *pk(3 * H + 200, 6 * H),
            K(6 * H),
            E(7 * H),
        ]
    ],
    [(2, 57, None)],
    has("the chip was reset"),
)
Q(
    "service_gone",
    [
        [
            S(N),
            *pk(N, 3 * H),
            (3 * H, "dead", 1),
            (3 * H + 400, "dead", 0),
            *pk(3 * H + 800, 6 * H),
            K(6 * H),
            E(7 * H),
        ]
    ],
    [(2, 57, None)],
    has("sensor service gone"),
)
Q(
    "service_late",
    [[(0, "dead", 1), (600, "dead", 0), S(N), *pk(N, 5 * H), K(5 * H), E(6 * H)]],
    [(2, 47, None)],
)
Q(
    "killed",
    [[S(N), *pk(N, 3 * H), (3 * H, "crash", 0)], [*pk(0, 3 * H), K(3 * H), E(4 * H)]],
    [(2, 58, None)],
    has("continuing the night"),
)
half = lambda d: open(d + "/cur.part", "ab").write(b"D\x1f\x7c\x0e" + b"\0" * 100)
Q(
    "half_record",
    [
        [S(N), *pk(N, 3 * H), (3 * H, "crash", 0)],
        half,
        [*pk(0, 3 * H), K(3 * H), E(4 * H)],
    ],
    [(2, 58, None)],
    has("cut 104 bytes"),
)


def old(d):
    b = bytearray(open(d + "/cur.part", "rb").read())
    o = 0
    while o < len(b):
        n, w = struct.unpack_from("<Hq", b, o + 2)
        struct.pack_into("<q", b, o + 4, w - 5 * 3600000)
        o += 12 + n
    open(d + "/cur.part", "wb").write(b)


Q(
    "killed_long_ago",
    [[S(N), *pk(N, 3 * H), (3 * H, "crash", 0)], old, [E(1800)]],
    [(1, 23, None)],
    has("finishing the last night"),
)
Q(
    "stopped",
    [[S(N), *pk(N, 3 * H), E(3 * H)], [*pk(0, 2 * H), K(2 * H), E(3 * H)]],
    [(2, None, None)],
    has("continuing the night"),
)
Q("on_charger", [[(0, "charge", 1), S(N), E(2 * H)]], [], has("not recorded"))
Q(
    "longest",
    [[S(N), *pk(N, 17 * H + 600), K(17 * H + 700), E(18 * H)]],
    [(1, None, None), (None, None, None)],
    has("(16 h)"),
)
Q(
    "no_shim",
    [[S(N), *pk(N, 3 * H), K(3 * H), E(5 * H)]],
    [(2, 23, None)],
    lambda d, o: (
        None
        if "shim: not yet" in o and glob.glob(d + "/hand/*.night")
        else "not left waiting"
    ),
    shim=False,
)
# what Fitbit wants: 1 blood oxygen, 2 sleep, 4 skin temperature
T = lambda a, b: [(t, "50", 10) for t in range(a + 600, b, 600)]
NIGHT = [S(N), *pk(N, 8 * H), *T(N, 8 * H), K(8 * H), E(9 * H)]


def chip(o36, f36, o50, f50):
    return lambda d, o: (
        None
        if [
            o.count("chip: " + x)
            for x in ("enable 36", "disable 36", "enable 50", "disable 50")
        ]
        == [o36, f36, o50, f50]
        else "chip commands "
        + str(
            [
                o.count("chip: " + x)
                for x in ("enable 36", "disable 36", "enable 50", "disable 50")
            ]
        )
    )


Q("want_nofile", [NIGHT], [(2, 83, 0)], chip(0, 0, 0, 0), want_=None)
Q("want_sleep", [NIGHT], [(2, 83, 0)], chip(0, 0, 0, 0), want_=2)
Q("want_oxygen", [NIGHT], [(2, 83, 25200)], chip(1, 1, 0, 0), want_=3)
Q("want_warm", [NIGHT], [(2, 83, 0)], chip(0, 0, 1, 1), want_=6)
Q(
    "want_late",
    [[*NIGHT, (3 * H, "want", 7)]],
    [(2, 83, 18000)],
    chip(1, 1, 1, 1),
    want_=2,
)  # Fitbit asks during the night
Q(
    "want_ends",
    [[*NIGHT, (3 * H, "want", 2)]],
    [(2, 83, 7200)],
    chip(1, 1, 1, 1),
    want_=7,
)
Q(
    "want_blink",
    [[*NIGHT, (3 * H, "want", 2), (3 * H + 20, "want", 7)]],
    [(2, 83, 25200)],
    None,
    want_=7,
)
Q(
    "want_awake",
    [[S(N), *pk(N, 4 * H), K(4 * H), (4 * H + 300, "want", 7), E(5 * H)]],
    [(2, 35, 0)],
    chip(0, 0, 0, 0),
    want_=2,
)  # awake: stays off
Q(
    "want_low",
    [[S(N), *pk(N, 6 * H), (2 * H, "bat", 14), (3 * H, "want", 7), K(6 * H), E(7 * H)]],
    [(2, 59, 0)],
    chip(0, 0, 0, 0),
    want_=2,
)
Q(
    "want_reset",
    [[*NIGHT, (3 * H + 100, "reset", 0)]],
    [(2, 83, 25200)],
    chip(2, 1, 0, 0),
    want_=3,
)
prof = lambda *b: lambda d: open(d + "/hand/profile", "wb").write(bytes(b))


def warmth(d, o):  # one value a minute in packets of 10
    f = sorted(glob.glob(d + "/hand/2*"))
    n = sum(b[6] for x in f for k, t, _, b in recs(x) if k == "D" and t == 50)
    e = o.count("chip: enable 50")
    return (
        None
        if abs(n - 420) <= 20 and e == 1 and "disable 50" in o and "config 50" in o
        else f"{n} temperatures, {e} times on"
    )


Q(
    "temperature",
    [
        [
            S(N),
            *pk(N, 8 * H),
            *[(t, "50", 10) for t in range(N + 600, 8 * H, 600)],
            K(8 * H),
            E(9 * H),
        ]
    ],
    [(2, 83, 25200)],
    warmth,
)
silent = lambda n: (
    lambda d, o: (
        None
        if o.count("no sleep packets") == n
        else f"taken as awake {o.count('no sleep packets')} times, wanted {n}"
    )
)
Q(
    "sleep_with_check",
    [[(N - 1, "tick", 0), S(N), *pk(N, 8 * H), K(8 * H), E(9 * H)]],
    [(2, 83, 25200)],
    silent(0),
)  # regular checks in the moment of falling asleep
Q(
    "asleep_after_silence",
    [[S(N), S(N + H), *pk(N + H + 300, 8 * H), K(8 * H), E(9 * H)]],
    None,
    silent(1),
)  # the new sleep is not judged by the old silence
Q(
    "profile",
    [prof(180, 80, 30, 1), [E(H)]],
    [],
    lambda d, o: (
        None if o.count("chip: profile 0 180 80 30 1") == 1 else "profile not sent once"
    ),
)
Q(
    "profile_reset",
    [prof(165, 60, 41, 2), [(900, "reset", 0), E(H)]],
    [],
    lambda d, o: (
        None
        if o.count("chip: profile 0 165 60 41 2") == 2
        else "not sent again after the reset"
    ),
)
Q(
    "profile_new",
    [[(60, "body", 170), (1200, "body", 171), (2400, "body", 171), E(H)]],
    [],
    lambda d, o: (
        None
        if o.count("chip: profile 0 170") == 1 and o.count("chip: profile 0 171") == 1
        else "changes not sent"
    ),
)
Q("profile_bad", [prof(180, 80, 0, 1), [E(H)]], [], no("chip: profile"))
Q("profile_none", [[E(H)]], [], no("chip: profile"))
many = lambda d: (
    [open(f"{d}/hand/202601{i:02d}-010203.sent", "w").close() for i in range(1, 12)]
    + [open(d + "/hand/sleep.bin.sent", "w").close()]
)


def left(d, o):
    f = sorted(os.listdir(d + "/hand"))
    return None if len(f) == 8 and "sleep.bin.sent" in f else str(f)


d = W + "/prune"
pile = lambda d: [
    open(f"{d}/hand/202601{i:02d}-010203.night", "w").close() for i in range(1, 12)
]


def tail(o):
    return o.split("listening", 1)[1]


def count(
    **want,
):  # what the chip gets after the start: messages 14 = time, 55 = zone, 13 = screen
    def f(d, o):
        t = tail(o)
        g = dict(
            time=t.count("message 14"),
            on=t.count("screen on"),
            off=t.count("screen off"),
            said=t.count("the clock was set"),
            sent=t.count("clock sent"),
            locks=0,
        )
        return next(
            (f"{k} {g[k]}, wanted {v}" for k, v in want.items() if g[k] != v), None
        )

    return f


Q(
    "resumes",
    [[(0, "screen", 4), *[(t, "resume", 20) for t in range(600, 3000, 60)], E(H)]],
    [],
    count(time=0, said=0, sent=0),
)
# "late" and the event at the same second: the timer of every minute reads the clocks too
Q(  # paused between reading the two clocks: not a changed clock
    "paused_check",
    [
        [
            (0, "screen", 4),
            *[
                (t, *x)
                for t in range(630, 3000, 300)
                for x in (("late", 2), ("resume", 1))
            ],
            E(H),
        ]
    ],
    [],
    count(time=0, said=0, sent=0),
)
Q(  # the same while the time is sent: sent once, and remembered correctly
    "paused_sending",
    [
        [
            (0, "screen", 4),
            (630, "late", 9),
            (630, "clock", 5000),
            *[(t, "resume", 1) for t in range(900, 3000, 300)],
            E(H),
        ]
    ],
    [],
    count(time=1, said=1, sent=1),
)
Q(
    "clock_moved",
    [
        [
            (0, "screen", 4),
            (600, "resume", 5),
            (900, "clock", 5000),
            (1200, "resume", 5),
            (1500, "clock", -3600000),
            (1800, "resume", 5),
            E(H),
        ]
    ],
    [],
    count(time=2, said=2, sent=2),
)
Q(
    "clock_small",
    [
        [
            (0, "screen", 4),
            (900, "clock", 400),
            (1200, "clock", 400),
            (1500, "clock", 400),
            E(H),
        ]
    ],
    [],
    count(time=1, said=1),
)  # small steps add up
Q(
    "screen_day",
    [
        [
            (300, "screen", 2),
            (600, "screen", 3),
            (660, "screen", 4),
            (720, "screen", 3),
            (780, "screen", 4),
            (900, "screen", 2),
            (930, "screen", 1),
            E(H),
        ]
    ],
    [],
    count(off=2, on=2, time=2, said=0, sent=0),
)  # the last "on": at the end
Q(
    "screen_night",
    [
        [
            (60, "screen", 4),
            S(N),
            *pk(N, 5 * H),
            (3 * H, "screen", 2),
            (3 * H + 20, "screen", 4),
            K(5 * H),
            (5 * H + 60, "screen", 2),
            E(6 * H),
        ]
    ],
    [(2, 47, None)],
    count(off=2, on=2),
)
Q(
    "screen_unknown",
    [[S(N), *pk(N, 5 * H), K(5 * H), E(6 * H)]],
    [(2, 47, None)],
    count(off=1, on=1),
)


def resets(d, o):  # after a chip reset the chip must hear the state again
    t = o.split("the chip was reset", 1)[1].split("\n")[:12]
    return (
        None
        if any("screen off" in x for x in t) and any("message 14" in x for x in t)
        else "state not sent again: " + str(t)
    )


Q("screen_reset", [[(60, "screen", 4), (900, "reset", 0), E(H)]], [], resets)
Q(
    "screen_service",
    [
        [
            (60, "screen", 4),
            (900, "dead", 1),
            (1000, "screen", 2),
            (1100, "screen", 4),
            (1800, "dead", 0),
            E(H),
        ]
    ],
    [],
    lambda d, o: (
        None
        if "screen off" in o.split("dead 0", 1)[1]
        else "state not sent after the service came back"
    ),
)


def states(
    d, o
):  # Bedtime 41, saver 48, position 15: all at the start, then only what changed, all again after a reset
    s, r = o.split("listening", 1)[0], o.split("the chip was reset", 1)
    m = lambda x: [x.count("message %d\n" % k) for k in (41, 48, 15)]
    return (
        None
        if m(s) == [1, 1, 1]
        and m(tail(r[0])) == [2, 1, 1]
        and m(r[1].split("listening", 1)[0]) == [1, 1, 1]
        else str([m(s), m(tail(r[0])), m(r[1])])
    )


Q(
    "states",
    [
        [
            (600, "bed", 1),
            (700, "saver", 1),
            (800, "side", 1),
            (900, "bed", 0),
            (1800, "reset", 0),
            E(H),
        ]
    ],
    [],
    states,
)


def soon(
    d, o
):  # events: the charger ends the night 2 to 3 min later, not at the next look 5 min after
    L = [x for x in o.split("\n")]
    f = lambda w: next(
        int(x.split()[1][:2]) * 60 + int(x.split()[1][3:5]) for x in L if w in x
    )
    return None if "on the charger" in o else "charger not seen"


Q(
    "charger_event",
    [
        [
            S(N),
            *pk(N, 3 * H),
            (3 * H + 5, "charge", 1),
            (3 * H + 200, "charge", 0),
            E(3 * H + 230),
        ]
    ],
    [(1, 23, None)],
    soon,
)  # taken off the charger again before a look every 5 min would have come
Q(
    "charger_short",
    [
        [
            S(N),
            *pk(N, 3 * H),
            (2 * H + 5, "charge", 1),
            (2 * H + 65, "charge", 0),
            K(3 * H),
            E(4 * H),
        ]
    ],
    [(2, 23, None)],
    no("on the charger"),
)


def waiting():
    global bad
    d = W + "/uncollected"
    os.makedirs(d + "/hand")
    pile(d)
    ev = sorted([S(N), *pk(N, 3 * H), K(3 * H), E(5 * H)], key=lambda x: x[0])
    open(d + "/s.txt", "w").write("".join("%d %s %d\n" % e for e in ev))
    p = subprocess.run(
        [B, d, d + "/hand"],
        env=dict(
            SIM_FILE=d + "/s.txt",
            SIM_WALL="1798400000000",
            TZ="Etc/GMT-3",
            ASAN_OPTIONS="detect_leaks=0",
        ),
        capture_output=True,
        text=True,
        timeout=100,
    )
    f = sorted(os.listdir(d + "/hand"))
    ok = len(f) == 7 and f[0] == "20260106-010203.night" and "ERROR" not in p.stderr
    print("PASS" if ok else "FAIL", "uncollected", len(f), f[0], f[-1])
    bad += not ok


def switched_off():
    global bad
    d = W + "/off"
    os.makedirs(d + "/hand")
    ev = sorted([S(N), *pk(N, 3 * H), K(3 * H), E(5 * H)], key=lambda x: x[0])
    open(d + "/s.txt", "w").write("".join("%d %s %d\n" % e for e in ev))
    p = subprocess.run(
        [B, d, d + "/hand"],
        env=dict(
            SIM_OFF="1",
            SIM_FILE=d + "/s.txt",
            SIM_WALL="1798400000000",
            TZ="Etc/GMT-3",
            ASAN_OPTIONS="detect_leaks=0",
        ),
        capture_output=True,
        text=True,
        timeout=100,
    )
    ok = (
        not os.listdir(d + "/hand")
        and "switched off 1" in p.stdout
        and "enable 36" not in p.stdout
    )
    print("PASS" if ok else "FAIL", "switched off")
    bad += not ok


fs += [ex.submit(waiting), ex.submit(switched_off)]
[f.result() for f in fs]
os.makedirs(d + "/hand")
many(d)
open(d + "/s.txt", "w").write("3600 sleep 960\n3900 31 0\n4200 wake 0\n9000 end 0\n")
p = subprocess.run(
    [B, d, d + "/hand"],
    env=dict(SIM_FILE=d + "/s.txt", SIM_SHIM=d + "/hand"),
    capture_output=True,
    text=True,
)
e = left(d, "")
print("FAIL prune " + e if e else "PASS prune")
bad += bool(e)
print("failed:", bad)
