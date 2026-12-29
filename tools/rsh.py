# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

import socket, subprocess, sys, time

# rsh.py <timeout> <command>: run one command in the watch's root shell (v12+: loopback only, through adb, with a token)
import os

A = [
    "adb",
    "-s",
    os.environ.get("R930_DEV") or os.environ.get("R930", "10.42.0.9") + ":5555",
]  # R930_DEV: whole adb name, e.g. from wireless debugging
tok = (
    open(
        os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "../secrets/shell_token"
        )
    )
    .read()
    .strip()
)
port = int(
    subprocess.run(
        A + ["forward", "tcp:0", "tcp:2323"],
        capture_output=True,
        text=True,
        check=True,
        timeout=10,
    ).stdout
)
b = b""
try:
    t = float(sys.argv[1])
    s = socket.create_connection(("127.0.0.1", port), 5)
    s.sendall((tok + "\n" + sys.argv[2] + '\necho __E""ND__\n').encode())
    e = time.time() + t
    s.settimeout(1)
    while time.time() < e and b"__END__" not in b:
        try:
            d = s.recv(65536)
        except socket.timeout:
            continue
        if not d:
            break
        b += d
finally:
    subprocess.run(A + ["forward", "--remove", f"tcp:{port}"], timeout=10)
sys.stdout.write(b.decode(errors="replace").replace("__END__", ""))
