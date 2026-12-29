# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# GPS driver: position time always from getSystemTimeNS() (boot clock) instead of the chip time conversion, which gives times in the future.
import hashlib

a = bytearray(open("src/gps_fix/orig.so", "rb").read())
assert (
    hashlib.sha256(a).hexdigest()
    == "686adf23e354c893a307f567f5f1a2ba5cf14f9ba1c969db3e71b9778ee253de"
)
o = 0x659C4 - 0x1000
assert a[o : o + 4] == bytes.fromhex("0300001a")  # bne 0x659d8
a[o : o + 4] = bytes.fromhex("0c0000ea")  # b   0x659fc
open("src/gps_fix/gnss.so", "wb").write(a)
print(hashlib.sha256(a).hexdigest())
