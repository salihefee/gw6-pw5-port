#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Automatic Bedtime, the recorder's side: what it passes on to R930Hub.java. usage: bedtime.py <new work dir>"""

import subprocess, os, sys, re
from concurrent.futures import ThreadPoolExecutor

W = os.path.abspath(sys.argv[1])
os.makedirs(W)
H = os.path.dirname(os.path.abspath(__file__))
B = W + "/sim"
subprocess.run(
    [
        "cc",
        "-DSIM",
        "-g",
        "-O1",
        "-fsanitize=address,undefined",
        "-w",
        "-o",
        B,
        H + "/../r930night.c",
        "-lpthread",
    ],
    check=True,
)
# name, scenario (second, word, number), expected words, more settings
C = [
    (
        "plain night",
        "60 sleep 960\n400 31 0\n20000 wake 0\n24000 end 0",
        ["asleep", "awake"],
    ),
    ("awake by force", "60 sleep 960\n4000 wake 1\n8000 end 0", ["asleep", "awake"]),
    (
        "awake for a while",
        "60 sleep 960\n4000 wake 0\n4600 sleep 60\n9000 wake 0\n12000 end 0",
        ["asleep", "awake", "asleep", "awake"],
    ),
    (
        "message about sleep missed, analyzer speaks",
        "60 31 0\n360 31 0\n4000 wake 0\n8000 end 0",
        ["asleep", "awake"],
    ),
    (
        "message about waking missed",
        "60 sleep 960\n400 31 0\n9000 end 0",
        ["asleep", "awake"],
    ),
    ("never asleep", "5000 end 0", []),
    ("taken off for 20 s", "60 worn 0\n80 worn 1\n900 end 0", []),
    (
        "taken off for 10 min while awake",
        "60 worn 0\n660 worn 1\n1900 end 0",
        ["awake, worn again"],
    ),
    (
        "taken off for 2 min in the night",
        "60 sleep 960\n400 31 0\n1000 worn 0\n1120 worn 1\n1500 wake 0\n4500 end 0",
        ["asleep", "asleep, worn again", "awake"],
    ),
    (
        "taken off for good in the night",
        "60 sleep 960\n400 31 0\n1000 worn 0\n4000 worn 1\n5000 sleep 100\n6000 wake 0\n9000 end 0",
        ["asleep", "awake", "awake, worn again", "asleep", "awake"],
    ),
    (
        "recording switched off",
        "60 sleep 960\n400 31 0\n700 31 0\n4000 wake 0\n8000 end 0",
        ["asleep", "awake"],
        {"SIM_OFF": "1"},
    ),
    (
        "storage full",
        "10 free 1000\n60 sleep 960\n400 31 0\n700 31 0\n4000 wake 0\n8000 end 0",
        ["asleep", "awake"],
    ),
    (
        "storage full, waking missed",
        "10 free 1000\n60 sleep 960\n400 31 0\n700 31 0\n9000 end 0",
        ["asleep", "awake"],
    ),
    (
        "older shim without the folder",
        "60 sleep 960\n4000 wake 0\n8000 end 0",
        [],
        {},
        "nohub",
    ),
]


def one(c):
    n, s, want = c[:3]
    d = W + "/" + re.sub(r"\W+", "_", n)
    os.makedirs(d + "/hand" + ("" if len(c) > 4 else "/hub"))
    if len(c) < 5:
        open(d + "/hand/hub/state", "w").write(
            "1 0\n"
        )  # left over, must go at the start
    open(d + "/s.txt", "w").write(s + "\n")
    open(d + "/hand/want", "wb").write(b"\7")
    e = dict(
        SIM_FILE=d + "/s.txt",
        SIM_SPEED="2000",
        TZ="Etc/GMT-3",
        ASAN_OPTIONS="detect_leaks=0",
        SIM_SHIM=d + "/hand",
        **(c[3] if len(c) > 3 else {}),
    )
    p = subprocess.run(
        [B, d, d + "/hand"], env=e, capture_output=True, text=True, timeout=50
    )
    o = p.stdout + p.stderr
    # the words are in the event texts of the recording too, but only while one is open; standard output has them all
    got = [
        m[1]
        for m in re.finditer(
            r"bedtime: (.*?), (?:taken|not taken yet|not handed over)", o
        )
    ]
    f = d + "/hand/hub/state"
    last = open(f).read().strip() if os.path.exists(f) else None
    exp = (
        None
        if not want
        else ("1" if want[-1].startswith("asleep") else "0")
        + (" 1" if "again" in want[-1] else " 0")
    )
    got = got if len(got) < 9 else got[:9] + ["and %d more" % (len(got) - 9)]
    ok = (
        got == want
        and last == exp
        and p.returncode == 0
        and "ERROR" not in o
        and "runtime error" not in o
        and "wake lock still held" not in o
        and "not handed" not in o
    )
    return ok, n, got, want, last


R = list(ThreadPoolExecutor(5).map(one, C))
for ok, *r in R:
    print("PASS" if ok else "FAIL", r[0], "" if ok else r[1:])
print(sum(r[0] for r in R), "of", len(R), "passed")
sys.exit(not all(r[0] for r in R))
