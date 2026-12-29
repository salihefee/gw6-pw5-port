# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

import sys, struct, subprocess, re, capstone

L, D = sys.argv[1:3]
syms = {}
for f in (L, D):
    for l in subprocess.run(
        ["readelf", "-Ws", f], capture_output=True, text=True
    ).stdout.splitlines():
        p = l.split()
        if len(p) >= 8 and p[3] == "FUNC" and int(p[1], 16):
            syms.setdefault(p[7].split("@")[0], (int(p[1], 16), int(p[2], 0)))
addr = {}
for n, (a, s) in syms.items():
    addr.setdefault(a & ~1, n)
data = open(L, "rb").read()


def off(a):
    if a < 0x638000:
        return a - 0x1000 if a >= 0x153C70 else a
    return a - 0x2000 if a < 0x65A888 else a - 0x3000


# plt map
rel = {}
for l in subprocess.run(
    ["readelf", "-rW", L], capture_output=True, text=True
).stdout.splitlines():
    p = l.split()
    if len(p) >= 5 and "JUMP_SLOT" in p[2]:
        rel[int(p[0], 16)] = p[4].split("@")[0]
arm = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_ARM)


def plt(a):
    try:
        i = list(arm.disasm(data[off(a) : off(a) + 12], a))
        v = a + 8
        for x in i:
            m = re.search(r"#(0x[0-9a-f]+|\d+)(?:, #(\d+))?", x.op_str)
            if x.mnemonic == "add":
                imm = int(m.group(1), 0)
                if m.group(2):
                    r = int(m.group(2))
                    imm = ((imm >> r) | (imm << (32 - r))) & 0xFFFFFFFF
                v += imm
            elif x.mnemonic == "ldr":
                return rel.get(v + int(m.group(1), 0))
    except Exception:
        return None


def name(a):
    a &= ~1
    return addr.get(a) or (plt(a) if 0x6238E0 <= a < 0x638000 else None)


th = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_THUMB)
for n in sys.argv[3:]:
    if n not in syms:
        print("no", n)
        continue
    a, s = syms[n]
    b = a & ~1
    print("\n==", n, hex(a), s)
    pc = b
    code = data[off(b) : off(b) + s]
    p = 0
    while p < s:
        got = False
        for x in th.disasm(code[p:], b + p):
            got = True
            p = x.address + x.size - b
            t = f"{x.address:x} {x.mnemonic} {x.op_str}"
            m = re.search(r"#(0x[0-9a-f]+)$", x.op_str)
            if x.mnemonic in ("bl", "blx", "b", "b.w") and m:
                q = name(int(m.group(1), 16))
                if q:
                    t += "   ; " + q
            m = re.search(r"\[pc, #(0x[0-9a-f]+|\d+)\]", x.op_str)
            if m:
                la = ((x.address + 4) & ~3) + int(m.group(1), 0)
                t += "   ; =0x%x" % struct.unpack("<I", data[off(la) : off(la) + 4])
            print(t)
        if not got:
            p += 2
