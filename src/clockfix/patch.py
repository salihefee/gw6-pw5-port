#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""R930: the dimmed clock was one minute behind (HANDOFF 35.21). Pixel's face engine (libpele.google.so) asks before each picture whether a timer
is overdue, but compares whole seconds. The clock's timer is due 5 ms after the minute and the picture comes 30-150 ms after it: same second,
"not overdue", old minute. Both divisions by 1000 become divisions by 1, so milliseconds are compared. Usage: patch.py <original> <new file>"""

import hashlib, sys

OLD = "64613b4a15ed7f09cbbe4f2cd8fbaf07dcff69feb928cc8115c0e396e5f82a9c"
FROM, TO = (
    bytes.fromhex("4ff47a72"),
    bytes.fromhex("4ff00102"),
)  # mov.w r2,#1000 -> mov.w r2,#1
AT = (0x1ADB22, 0x1ADB40)  # file offsets; addresses 0x1aeb22, 0x1aeb40
d = bytearray(open(sys.argv[1], "rb").read())
assert hashlib.sha256(d).hexdigest() == OLD, "not the known library"
for a in AT:
    assert d[a : a + 4] == FROM, hex(a)
    d[a : a + 4] = TO
open(sys.argv[2], "wb").write(d)
print(hashlib.sha256(d).hexdigest())
