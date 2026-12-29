# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Our records read by Fitbit's own unpacking code: python3 -I -B records.py <class dir> <dir with Fit.class>"""

import sys, os, struct, subprocess, random, statistics

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, H + "/..")
import night

CP, FP = sys.argv[1:]
N = night.load(H + "/../../../../logs/diag19/night/nd/n01.bin")
R = random.Random(7)
T0 = 1798329600
real = lambda a, b: [x for x in N if a <= x[0] < b]
t0 = N[0][0]
on = t0 + 4577  # about 02:08, asleep by Samsung's detection


def fake(n, lo, hi, p=0.9):  # seconds with values lo..hi
    v = 0
    o = []
    for i in range(n):
        v = min(hi, max(lo, (v or hi) + R.choice((-1, 0, 0, 0, 1))))
        k = v - 69 if R.random() < p else 0
        o.append((T0 + i, bytes((k, 0, 0, k))))
    return o


C = {
    "whole night": N,
    "from 02:08": real(on, 1 << 40),
    "empty": [],
    "1 s": fake(1, 95, 98),
    "60 s": fake(60, 95, 98),
    "61 s": fake(61, 95, 98),
    "no signal 4 h": [(T0 + i, b"\x40\0\0\x40") for i in range(14400)],
    "179 min": fake(179 * 60 + 1, 94, 99),
    "180 min": fake(180 * 60 + 1, 94, 99),
    "3 h with 34 good, high": fake(25 * 60 + 34 * 60, 95, 99)
    + [(T0 + i, b"\x40\0\0\x40") for i in range(59 * 60, 200 * 60)],
    "3 h with 34 good, low": fake(25 * 60 + 34 * 60, 80, 84)
    + [(T0 + i, b"\x40\0\0\x40") for i in range(59 * 60, 200 * 60)],
    "3 h with 34 good, 89.5-89.9": [
        (
            T0 + i,
            bytes((20 + (i // 60 % 3 > 0), 0, 0, 20 + (i // 60 % 3 > 0)))
            if i < 59 * 60
            else b"\x40\0\0\x40",
        )
        for i in range(200 * 60)
    ],
    "26 h": fake(26 * 3600, 93, 100),
    "lowest 70": fake(12000, 70, 72),
    "100 only": fake(12000, 100, 100),
}
q = struct.pack(">i", len(C)) + b"".join(
    struct.pack(">i", len(s))
    + b"".join(struct.pack(">q", t) for t, _ in s)
    + b"".join(v for _, v in s)
    for s in C.values()
)
L = (
    subprocess.run(
        ["java", "-cp", CP, "Night"], input=q, capture_output=True, check=True
    )
    .stdout.decode()
    .splitlines()
)
assert len(L) == len(C)


def vi(b, o):
    r = s = 0
    while 1:
        r |= (b[o] & 127) << s
        s += 7
        o += 1
        if not b[o - 1] & 128:
            return r, o


def site(b):
    k, o = vi(b, 0)
    n, o = vi(b, o)
    assert k == 10 and o + n == len(b)
    b = b[o:]
    f = {}
    o = 0
    while o < len(b):
        k, o = vi(b, o)
        v, o = vi(b, o)
        if k & 7 == 2:
            v, o = b[o : o + v], o + v
        assert k >> 3 not in f
        f[k >> 3] = v
    assert sorted(f) == [1, 2, 3, 4, 5, 6] and f[5] == len(f[6]) == f[3] * f[4]
    return f


biggest = 0
for (name, s), l in zip(C.items(), L):
    done, cnt, mins, summ, mid, used = l.split(";")
    cnt = int(cnt)
    J = lambda t: [int(x) for x in t[1:-1].split(",")] if t != "[]" else []
    mid, used = J(mid), J(used)
    parts = [bytes.fromhex(x) for x in mins.split(",") if x]
    biggest = max([biggest] + [len(p) for p in parts])
    F = [site(p) for p in parts]
    z = site(bytes.fromhex(summ))
    assert all((f[1], f[2], f[3]) == (0x127, 7, 7) for f in F) and (
        z[1],
        z[2],
        z[3],
        z[4],
    ) == (0x128, 8, 26, 1)
    out = (
        subprocess.run(
            ["java", "-cp", FP, "Fit"],
            input="\n".join(
                "%d %d %d %s" % (f[2], f[3], f[4], f[6].hex()) for f in F + [z]
            ).encode(),
            capture_output=True,
            check=True,
        )
        .stdout.decode()
        .splitlines()
    )
    M = [x.split()[1:] for x in out if x[0] == "M"]
    Z = [int(x) for x in out[-1].split()[1:]]
    assert len(M) == cnt == max(0, (min(len(s), 86400) - 1) // 60)
    good = []
    for i, m in enumerate(M):
        t, v, c, ok, cov = int(m[0]), int(m[1]), int(m[2]), m[3] == "true", int(m[4])
        assert (
            t == s[60 * i][0]
            and cov == used[i] <= 60
            and v == (max(mid[i] - 50, 0) * 10)
            and 0 <= c <= 100
            and ok == (c >= 50) == (mid[i] > 0 and used[i] >= 30)
        ), (name, i, m)
        if ok and t - s[0][0] >= 1500:
            good.append(v + 500)
    g = sorted(good)
    avg = int(statistics.mean(g) + 0.5) if g else 0
    whole = cnt >= 180 and (
        len(g) >= 40 or len(g) >= 30 and avg >= 900
    )  # the chip's rule
    exp = (
        [
            s[0][0],
            int(M[-1][0]) + 60,
            avg,
            min(avg, g[19]) if len(g) >= 20 else avg,
            max(avg, g[-20]) if len(g) >= 20 else avg,
            0,
            0,
            0,
            0,
            cnt,
            len(g) if whole else 0,
        ]
        if M
        else [0] * 11
    )
    assert Z == exp, (name, Z, exp)
    fit = Z[9] >= 180 and (Z[10] >= 40 or int(Z[2] / 10 + 0.5) >= 90) and Z[10] >= 30
    assert (done == "true") == fit == whole, name  # Fitbit's own rule (abtz.j)
    print(
        "ok  %-24s minutes %4d valid %4d  average %5.1f  range %5.1f-%5.1f  Fitbit accepts: %s"
        % (name, cnt, len(g), Z[2] / 10, Z[3] / 10, Z[4] / 10, fit)
    )
open("/dev/stderr", "w").write("largest minute message %d bytes\n" % biggest)
import tempfile

print(
    subprocess.run(
        ["protoc", "--decode_raw"],
        input=bytes.fromhex(L[1].split(";")[3]),
        capture_output=True,
    ).stdout.decode()[:300]
)
