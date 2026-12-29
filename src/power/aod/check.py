#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Compares two wear-service jars method by method, independent of index numbers, and checks that every reference from the helper resolves.
usage: python3 -I check.py <old.jar> <new.jar> <build work dir>"""

import sys, re, subprocess, os, tempfile, zipfile
from concurrent.futures import ThreadPoolExecutor

DD = os.path.expanduser("~/Android/Sdk/build-tools/36.0.0/dexdump")
old, new, wd = sys.argv[1:]


def load(j):
    with tempfile.TemporaryDirectory() as t:
        p = zipfile.ZipFile(j).extract("classes.dex", t)
        r = subprocess.run(
            [DD, "-d", p], capture_output=True, text=True, errors="replace"
        )
        assert r.returncode == 0, r.stderr[-500:]
    C = {}
    for k in re.split(r"(?m)^Class #\d+ +-\n", r.stdout)[1:]:
        n = re.search(r"Class descriptor +: '([^']+)'", k)[1]
        hdr, L = [], {}
        cur = hdr
        name = None
        for l in k.split("\n"):
            if re.match(r"^    #\d+ +: \(in ", l):
                cur = []
                name = None
                hdr.append(cur)
                continue
            m = re.match(r"^      name +: '(.*)'", l)
            l = re.sub(
                r"^[0-9a-f]{6}: [0-9a-f. ]*\|", "|", l
            )  # file offset and raw bytes
            l = re.sub(
                r" // (method|field|type|string|proto|call_site|method_handle)@[0-9a-f]+",
                "",
                l,
            )
            l = re.sub(r"\|\[[0-9a-f]{6}\]", "|", l)
            l = re.sub(r"const-string/jumbo", "const-string", l)
            if re.match(
                r"^ +(source_file_idx|class_idx|superclass_idx|.*_off|.*_idx) ", l
            ):
                l = re.sub(r":\s*\d+( \(0x[0-9a-f]+\))?", ":", l)
            cur.append(l)

        def flat(h):
            return ["\n".join(x) if isinstance(x, list) else x for x in h]

        f = flat(hdr)
        mem = {}
        for x in f:
            if "\n" not in x and not x.startswith("      name"):
                mem.setdefault("_hdr", []).append(x)
                continue
            a = re.search(r"name +: '(.*)'", x)
            b = re.search(r"type +: '(.*)'", x)
            mem[(a[1], b[1])] = x
        assert n not in C
        C[n] = mem
    return C, r.stdout


with ThreadPoolExecutor(2) as e:
    (A, _), (B, txt) = e.map(load, (old, new))
print(
    "classes",
    len(A),
    len(B),
    "new:",
    sorted(set(B) - set(A)),
    "missing:",
    sorted(set(A) - set(B)),
)
tot = 0
ch = []
for c in A:
    for k in set(A[c]) | set(B.get(c, {})):
        tot += 1
        if A[c].get(k) != B.get(c, {}).get(k):
            ch.append((c, k))
print("members compared", tot, "changed", len(ch))
for c, k in sorted(ch, key=str):
    print("  ", c.split("/")[-1], k if isinstance(k, str) else k[0])
# references of the helper
H = "".join(
    open(wd + "/smali/com/android/clockwork/healthservices/" + x + ".smali").read()
    for x in (
        "R930Spo2",
        "R930Heart",
        "R930Auto",
        "R930Auto$Night",
        "R930Day",
        "R930Day$Out",
        "R930Warm",
        "R930Move",
        "R930Motion",
        "R930Sleep",
        "R930Sleep$Minute",
        "R930SleepBeats",
        "R930Spo2Calc",
        "R930Spo2Night",
        "R930Aod",
        "R930Aod$Sys",
        "R930AodSys",
        "R930State",
        "R930State$1",
        "R930Water",
        "R930State$Mode",
        "R930State$$ExternalSyntheticLambda0",
        "R930Age",
        "R930Heat",
        "R930Hub",
        "R930Hub$1",
        "R930Steps",
        "R930Energy",
        "R930Energy$Minute",
        "R930Energy$Out",
    )
)
N = "Lcom/google/wear/services/submersion/SubmersionNotifier;"
SDK = {
    (N, "<init>", "Landroid/content/Context;)V"),
    (N, "notifySubmersionLevel", "I)V"),
}
bad = 0
for cl, mem, ty in set(re.findall(r"(L[\w/$]+;|\[L[\w/$]+;)->([\w<>$]+)[:(](\S*)", H)):
    if not re.match(r"L(vendor|com/google|com/android/clockwork)", cl):
        continue
    ok = any(
        k != "_hdr" and k[0] == mem and (k[1] == ty or k[1] == "(" + ty)
        for k in B.get(cl, {})
    )
    # in wear-sdk.jar; signatures read there
    ok |= (cl, mem, ty) in SDK
    bad += not ok
    if not ok:
        print("UNRESOLVED", cl, mem, ty)
print("helper references", "all resolve" if not bad else "BAD")
