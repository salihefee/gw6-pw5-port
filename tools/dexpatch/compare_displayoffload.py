# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

import sys, re


def load(p):
    t = open(p, errors="replace").read()
    r = {}
    for k in re.split(r"(?=^Class #\d+ )", t, flags=re.M):
        m = re.search(r"Class descriptor  : '([^']+)'", k)
        if m:
            r[m[1]] = k
    return r


def meth(k):
    for b in re.split(r"(?=^    #\d+ +: \(in )", k, flags=re.M)[1:]:
        n = re.search(r"name +: '([^']+)'", b)
        ty = re.search(r"type +: '([^']+)'", b)
        if n and ty:
            yield n[1], ty[1], b


def codes(c, v):
    o = {}
    for n, ty, b in meth(
        c.get(f"Lvendor/google_clockwork/displayoffload/{v}/IDisplayOffload$Proxy;", "")
    ):
        i = b.find("HwBinder;.transact")
        if i < 0:
            continue
        line = b[:i].splitlines()[-1]
        reg = re.search(r"\{\w+, (\w+),", line)
        val = (
            re.findall(rf"const(?:/\w+)? {reg[1]}, #\w+ (-?\d+)", b[:i]) if reg else []
        )
        o[n] = (val[-1] if val else "?", ty)
    return o


def sizes(c):
    o = {}
    for cn, k in c.items():
        if "google_clockwork/displayoffload/V" in cn:
            for n, ty, b in meth(k):
                if n == "writeToParcel":
                    m = re.search(r"const(?:/\w+)? \w+, #\w+ (\d+)", b)
                    o[cn.split("displayoffload/")[1]] = m and m[1]
    return o


a, b = load(sys.argv[1]), load(sys.argv[2])
for v in ("V1_0", "V1_1", "V2_0", "V2_1"):
    x, y = codes(a, v), codes(b, v)
    print("##", v, "pixel", len(x), "samsung", len(y))
    for n in sorted(
        set(x) | set(y),
        key=lambda n: int((x.get(n) or y.get(n))[0].replace("?", "999")),
    ):
        if x.get(n) != y.get(n):
            print("  DIFF", n, "pixel", x.get(n), "| samsung", y.get(n))
x, y = sizes(a), sizes(b)
print("## struct sizes")
for n in sorted(set(x) | set(y)):
    print("  ", "    " if x.get(n) == y.get(n) else "DIFF", n, x.get(n), y.get(n))
