#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Shift IDisplayOffload 2.0 transaction codes 13..33 by +1 in Pixel's wear-service.jar.
Samsung's HAL has an extra method (setAutoBrightnessConfiguration) at 13.
usage: fix_displayoffload.py <in.jar> <out.jar> <dexdump>"""

import sys, re, zipfile, struct, zlib, hashlib, subprocess, tempfile, os

inp, out, dd = sys.argv[1:]
z = zipfile.ZipFile(inp)
i = z.getinfo("classes.dex")
assert i.compress_type == 0
jar = bytearray(open(inp, "rb").read())
h = i.header_offset
off = h + 30 + sum(struct.unpack("<HH", jar[h + 26 : h + 30]))
dex = bytearray(jar[off : off + i.file_size])
assert dex == z.read(i)
with tempfile.TemporaryDirectory() as t:
    p = os.path.join(t, "c.dex")
    open(p, "wb").write(dex)
    txt = subprocess.run(
        [dd, "-d", p], capture_output=True, text=True, errors="replace", check=True
    ).stdout
k = [
    x
    for x in re.split(r"(?=^Class #\d+ )", txt, flags=re.M)
    if "'Lvendor/google_clockwork/displayoffload/V2_0/IDisplayOffload$Proxy;'"
    in x.split("\n", 4)[1] + x.split("\n", 4)[2]
]
assert len(k) == 1
seen = []
for b in re.split(r"(?=^    #\d+ +: \(in )", k[0], flags=re.M)[1:]:
    n = re.search(r"name +: '([^']+)'", b)[1]
    j = b.find("IHwBinder;.transact")
    if j < 0:
        continue
    r = re.search(r"\{\w+, (v\d+),", b[:j].splitlines()[-1])[1]
    m = [x for x in b[:j].splitlines() if re.search(rf"const(/\w+)? {r}, #", x)][-1]
    if "#int" not in m:
        assert "0f445343" in m or "0x0f445343" in m or n == "toString", (n, m)
    if "#int" not in m:
        continue  # HIDL built-in code
    c = int(re.search(r"#int (\d+)", m)[1])
    if c < 13:
        continue
    a = int(m.split(":")[0], 16)
    assert dex[a] == 0x13 and struct.unpack("<H", dex[a + 2 : a + 4])[0] == c, (n, m)
    dex[a + 2 : a + 4] = struct.pack("<H", c + 1)
    seen.append(c)
    print(f"{n}: {c} -> {c + 1}")
assert sorted(seen) == list(range(13, 34)), sorted(seen)
dex[12:32] = hashlib.sha1(dex[32:]).digest()
dex[8:12] = struct.pack("<I", zlib.adler32(dex[12:]))
crc = struct.pack("<I", zlib.crc32(dex))
old = struct.pack("<I", i.CRC)
jar[off : off + len(dex)] = dex
if jar[h + 14 : h + 18] == old:
    jar[h + 14 : h + 18] = crc
cd = z.start_dir
assert jar[cd : cd + 4] == b"PK\1\2"
while jar[cd : cd + 4] == b"PK\1\2":
    nl, el, cl = struct.unpack("<HHH", jar[cd + 28 : cd + 34])
    if jar[cd + 46 : cd + 46 + nl] == b"classes.dex":
        assert jar[cd + 16 : cd + 20] == old
        jar[cd + 16 : cd + 20] = crc
    cd += 46 + nl + el + cl
if i.flag_bits & 8:
    e = off + len(dex)
    e += 4 if jar[e : e + 4] == b"PK\7\x08" else 0
    assert jar[e : e + 4] == old
    jar[e : e + 4] = crc
open(out, "wb").write(jar)
assert zipfile.ZipFile(out).testzip() is None
