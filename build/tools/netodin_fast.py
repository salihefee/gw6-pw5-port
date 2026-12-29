#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Faster sender for Samsung's wireless download mode; the package stays raw, LZ4 is made while sending.
From the watch's own wirelessd (recovery ramdisk, 2CZF5): 102/5 starts a compressed window, 102/6 announces its bytes,
102/7 commits it (size = UNPACKED bytes). Payload: 1 MiB blocks, each u32 length (bit 31 = stored) + data, no LZ4 frame header.
Limits: 32 MiB per receive buffer (packed, with padding) and per unpacked window. The piece size is what 100/5 sets.
usage: netodin_fast.py --ap <package.tar.md5> [--raw]   (--raw: no LZ4, only bigger pieces and no wait for each)"""

import sys, os, struct, socket, tarfile, time, ctypes, argparse, importlib.util
from concurrent.futures import ThreadPoolExecutor

_s = importlib.util.spec_from_file_location(
    "nr", os.path.join(os.path.dirname(os.path.abspath(__file__)), "netodin_r930.py")
)
nr = importlib.util.module_from_spec(_s)
_s.loader.exec_module(nr)
MB = 1 << 20
PIECE = MB
WINDOW = 30 * MB
AHEAD = 4
BUF = 32 * MB
SMALL = MB  # members below SMALL go raw, as always
L = ctypes.CDLL("liblz4.so.1")


def pack(b):
    n = len(b)
    o = ctypes.create_string_buffer(n)
    k = L.LZ4_compress_HC(b, o, n, n - 1 if n > 1 else 0, 9)
    if k <= 0:
        return struct.pack("<I", n | 1 << 31) + b
    c = o.raw[:k]
    t = ctypes.create_string_buffer(n)
    if L.LZ4_decompress_safe(c, t, k, n) != n or t.raw != b:
        raise RuntimeError("LZ4 block does not unpack to the original")
    return struct.pack("<I", k) + c


def ack(s, what, cmd=None):
    a, b = struct.unpack("<Ii", nr.recv_exact(s, 8))
    if a == 0xFFFFFFFF or b < 0 or (cmd is not None and a != cmd):
        raise IOError(f"{what}: watch answered {a:#x} {b}")
    return b


def ctl(s, cmd, sub, data=None, what=""):
    s.sendall(nr.build_control_packet(cmd, sub, data))
    return ack(s, what or f"command {cmd}/{sub}", cmd)


def window(s, data, size, pid, last, lz, st):
    a, b, c = (5, 6, 7) if lz else (0, 2, 3)
    data += bytes(-len(data) % PIECE)
    n = len(data) // PIECE
    assert len(data) <= BUF and size <= WINDOW
    ctl(s, 102, a)
    ctl(s, 102, b, [len(data)])
    t = time.time()
    got = 0
    v = memoryview(data)
    for i in range(n):
        s.sendall(v[i * PIECE : (i + 1) * PIECE])
        if i - got >= AHEAD:
            assert ack(s, "piece", 0) == got
            got += 1
    while got < n:
        assert ack(s, "piece", 0) == got
        got += 1
    u = time.time()
    ctl(s, 102, c, [0, size, 0, 0, pid, last, 0, 0], "write")
    st["send"] += u - t
    st["write"] += time.time() - u
    st["wire"] += len(data)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--ap", required=True)
    p.add_argument("--raw", action="store_true")
    p.add_argument("--port", type=int, default=nr.ODIN_PORT)
    p.add_argument("--host", default="0.0.0.0")
    g = p.parse_args()
    if not nr.verify_md5(g.ap):
        sys.exit("package checksum wrong")
    tar = tarfile.open(g.ap, "r:")
    mem = [m for m in tar.getmembers() if m.isfile()]
    assert not any(m.name.endswith((".lz4", ".pit")) for m in mem)
    total = sum(m.size for m in mem)
    print(*(f"  {m.name} {m.size}" for m in mem), sep="\n")
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((g.host, g.port))
    srv.listen(1)
    print(f"listening on {g.port}")
    s, who = srv.accept()
    print("watch connected", who[0])
    s.settimeout(300)
    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
    s.sendall(b"ODIN")
    r = nr.recv_exact(s, 4)
    assert r == b"LOKE", r
    v = ctl(s, 100, 0, [3, 0, 0])
    print(f"protocol {v >> 16}, compressed download {'yes' if v & 0x8000 else 'NO'}")
    lz = not g.raw and bool(v & 0x8000)
    ctl(s, 100, 5, [PIECE])
    ctl(s, 100, 2, [total & 0xFFFFFFFF, total >> 32])
    n = ctl(s, 101, 1)
    assert 0 < n < 100000
    pit = b""
    for i in range((n + 499) // 500):
        s.sendall(nr.build_control_packet(101, 2, [i]))
        pit += nr.recv_exact(s, min(500, n - len(pit)))
    ctl(s, 101, 3)
    ids = nr.parse_pit(pit)
    miss = [m.name for m in mem if m.name not in ids]
    if miss:
        raise RuntimeError(f"not in the partition table, nothing written: {miss}")
    ex = ThreadPoolExecutor(max(2, (os.cpu_count() or 4) // 2))
    one = ThreadPoolExecutor(1)
    for m in mem:
        f = tar.extractfile(m)
        z = lz and m.size >= SMALL
        st = dict(send=0.0, write=0.0, wire=0)
        t0 = time.time()
        done = 0
        shown = 0

        def nxt():
            d = f.read(WINDOW)
            return len(d), (
                b"".join(ex.map(pack, [d[i : i + MB] for i in range(0, len(d), MB)]))
                if z
                else d
            )

        print(f"{m.name} -> partition {ids[m.name]}, {'LZ4' if z else 'raw'}")
        fut = one.submit(nxt)
        while done < m.size:
            size, d = fut.result()
            assert size
            done += size
            fut = one.submit(nxt) if done < m.size else None
            window(s, d, size, ids[m.name], int(done == m.size), z, st)
            e = time.time() - t0
            if e - shown > 5 or done == m.size:
                shown = e
                print(
                    f"  {100 * done / m.size:5.1f}%  {done / MB:.0f} of {m.size / MB:.0f} MB, sent {st['wire'] / MB:.0f} MB, link {st['wire'] / MB / max(st['send'], 1e-3):.1f} MB/s, waited for writing {st['write']:.0f} s, {e:.0f} s, about {e / done * (m.size - done) / 60:.1f} min left"
                )
    ctl(s, 103, 0, what="final check")
    ctl(s, 103, 1)
    print("PASS! Galaxy Watch is now rebooting.")


if __name__ == "__main__":
    main()
