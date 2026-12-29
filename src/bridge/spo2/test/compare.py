# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Our Java calculation against Samsung's library: python3 -I -B compare.py <class dir> <seconds per worker>"""

import sys, os, random, struct, subprocess, time, multiprocessing as mp, collections

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, H + "/..")
import samsung, night

CP, LIM = sys.argv[1], float(sys.argv[2])
NIGHT = b"".join(
    v for _, v in night.load(H + "/../../../../logs/diag19/night/nd/n01.bin")
)


def make(R):
    kind = R.choice(
        ["walk", "walk", "steps", "low", "noise", "sparse", "any", "night", "short"]
    )
    n = (
        R.choice([1, 5, 10, 11, 12, 59, 60, 61, 119, 120, 121, 122, 180, 181])
        if kind == "short"
        else R.randint(100, 4000)
    )
    if kind == "any":
        return kind, bytes(R.randrange(256) for _ in range(4 * n))
    if kind == "night":
        a = R.randrange(len(NIGHT) // 4 - n)
        return kind, NIGHT[4 * a : 4 * (a + n)]
    out = bytearray(4 * n)
    chans = R.choice([(0, 3), (0, 3), (0,), (3,), (0, 1, 2, 3)])
    base = {c: R.uniform(86, 99) for c in chans}
    v = R.uniform(-1, 1)
    on = 1
    pm = R.choice([0, 0.002, 0.01, 0.05])
    bits = R.choice([0x40, 0x40, 0x20, 0x60])
    pd = R.choice([0.01, 0.05, 0.2])
    amp = R.choice([0.3, 1, 3])
    dip = 0
    for i in range(n):
        v = max(-25, min(8, v * 0.98 + R.gauss(0, amp)))
        if kind == "low" and R.random() < 0.01:
            dip = R.randint(1, 90)
        dip = max(0, dip - 1)
        if R.random() < pd:
            on = R.random() < (0.25 if kind == "sparse" else 0.8)
        if R.random() < pm:
            if kind == "steps":
                base = {c: R.uniform(80, 99) for c in chans}
            for c in chans:
                out[4 * i + c] |= 0x80 * (R.random() < 0.8)
        for c in chans:
            x = round(base[c] + v - (12 if dip else 0)) + (
                R.randint(-12, 3) if kind == "noise" else 0
            )
            if on and R.random() < 0.95:
                out[4 * i + c] |= max(1, min(31, x - 69))
            elif R.random() < 0.5:
                out[4 * i + c] |= bits
    return kind, bytes(out)


def work(seed):
    R = random.Random(seed)
    cs = [("full night", NIGHT)] if seed == 0 else []
    t = time.time()
    S = []
    if cs:
        S.append(samsung.run(NIGHT))
    while time.time() - t < LIM:
        c = make(R)
        cs.append(c)
        S.append(samsung.run(c[1]))
    q = struct.pack(">i", len(cs)) + b"".join(
        struct.pack(">i", len(r) // 4) + r for _, r in cs
    )
    L = (
        subprocess.run(
            ["java", "-Xshare:auto", "-XX:TieredStopAtLevel=1", "-cp", CP, "Cases"],
            input=q,
            capture_output=True,
            check=True,
        )
        .stdout.decode()
        .splitlines()
    )
    assert len(L) == len(cs)
    bad = []
    st = collections.Counter()
    for (k, r), s, l in zip(cs, S, L):
        f = l.split(";")
        J = lambda i: [int(x) for x in f[i][1:-1].split(",")] if f[i] != "[]" else []
        j = dict(
            ref=int(f[0]),
            mean=int(f[1]),
            lowCount=int(f[2]),
            sec=J(5),
            time=J(6),
            low=J(7),
            mid=J(8),
            high=J(9),
        )
        d = [x for x in j if j[x] != s[x]]
        if abs(float(f[3]) - s["cov"]) > 1e-4 and abs(float(f[4]) - s["cov"]) > 1e-4:
            d.append("cov")
        if abs(float(f[3]) - s["cov"]) > 1e-4:
            st["cov is seconds"] += 1
        if abs(float(f[4]) - s["cov"]) > 1e-4:
            st["cov is minutes"] += 1
        st[k] += 1
        st["has values"] += any(s["sec"])
        st["lowCount > 0"] += s["lowCount"] > 0
        st["drops < 15 (second alignment)"] += float(f[10]) < 15
        st["marks"] += any(x > 127 for x in r)
        if d:
            bad.append((k, len(r) // 4, d, seed))
        if k == "full night":
            st[
                "~night ref %d mean %d minutes %d with value %d low minutes %d drops/h %s coverage %.1f"
                % (
                    s["ref"],
                    s["mean"],
                    s["min"],
                    sum(x > 0 for x in s["mid"]),
                    s["lowCount"],
                    f[10],
                    s["cov"],
                )
            ] += 1
    return st, bad


if __name__ == "__main__":
    with mp.Pool(8) as p:
        R = p.map(work, range(8))
    T = sum((r[0] for r in R), collections.Counter())
    B = [b for r in R for b in r[1]]
    [print("%6d %s" % (v, k)) for k, v in sorted(T.items())]
    print("DIFFERENT:", len(B))
    [print(b) for b in B[:15]]
