#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Compares two builds file by file: contents, owner, mode, label. Text files that differ only in comments and blank lines are counted apart.
usage: engine/compare.py <old build dir> <new build dir>"""

import sys, os, re, subprocess, tempfile
from concurrent.futures import ThreadPoolExecutor

R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A, B = sys.argv[1:]
real = 0
KIND = {"system": "ext4", "system_ext": "ext4", "product": "ext4", "odm": "erofs"}


def ls(a):
    return {
        l.split("\t")[0]: l.split("\t")[1:]
        for l in subprocess.run(
            [
                "python3",
                "-I",
                f"{R}/build/scripts_v15/{KIND[a[1]]}_ls.py",
                f"{a[0]}/{a[1]}.img",
            ],
            check=True,
            capture_output=True,
            text=True,
        ).stdout.splitlines()
    }


def dump(d, p, x):
    with tempfile.TemporaryDirectory() as t:
        subprocess.run(
            ["debugfs", "-R", f"dump {x} {t}/f", f"{d}/{p}.img"],
            check=True,
            capture_output=True,
        )
        return open(t + "/f", "rb").read()


def text(b):
    return [
        l
        for l in re.sub(rb"(?s)<!--.*?-->", b"", b).splitlines()
        if l.strip() and l.lstrip()[:1] not in b"#;"
    ]


with ThreadPoolExecutor(8) as pool:
    L = dict(
        zip(
            [(d, p) for d in (A, B) for p in KIND],
            pool.map(ls, [(d, p) for d in (A, B) for p in KIND]),
        )
    )
for p in KIND:
    a, b = L[A, p], L[B, p]
    bad = [x for x in sorted(set(a) | set(b)) if a.get(x) != b.get(x)]
    print(f"{p}: {len(a)} and {len(b)} entries, {len(bad)} differ")
    for x in bad:
        if x not in a or x not in b:
            print("  ", x, "only in", B if x in b else A)
            real += 1
            continue
        meta = [
            i for i in (0, 1, 2, 4) if a[x][i] != b[x][i]
        ]  # mode, uid, gid, attributes
        if meta:
            print(
                "  ",
                x,
                "owner, mode or label",
                [a[x][i] for i in meta],
                [b[x][i] for i in meta],
            )
            real += 1
            continue
        same = False
        if KIND[p] == "ext4":
            o, n = dump(A, p, x), dump(B, p, x)
            same = b"\0" not in o + n and text(o) == text(n)
        print("  ", x, "only comments and blank lines" if same else "CONTENT")
        real += not same
print("real differences:", real)
