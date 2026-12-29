#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only
"""Takes the images a target needs out of the downloaded firmware packages and unpacks them into folders.
usage: engine/unpack.py <target>
Put the packages where targets/<target>/target.toml expects them ([[unpack]]): Samsung's AP_...tar.md5, and the zip with Pixel's images (a zip inside
that zip is found too). What is there already is left alone; delete it to have it made again. Every image is compared with the known checksum."""

import glob
import hashlib
import io
import os
import shutil
import subprocess
import sys
import tarfile
import tomllib
import zipfile
from concurrent.futures import ThreadPoolExecutor

R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def run(*a, **k):
    r = subprocess.run(a, stdout=subprocess.PIPE, stderr=subprocess.PIPE, **k)
    if r.returncode:
        raise SystemExit(
            f"STOP: {a[0]} failed: {r.stderr.decode(errors='replace')[-800:]}"
        )
    return r.stdout


def raw(p):
    """Android's sparse format becomes a plain image."""
    with open(p, "rb") as f:
        sparse = f.read(4) == b"\x3a\xff\x26\xed"
    if sparse:
        run("simg2img", p, p + ".raw")
        os.replace(p + ".raw", p)


def from_tar(package, names, to):
    with tarfile.open(package) as t:
        for m in t:
            n = os.path.basename(m.name).removesuffix(".lz4").removesuffix(".img")
            if n not in names or not m.isfile():
                continue
            with open(f"{to}/{n}.img", "wb") as o:
                if not m.name.endswith(".lz4"):
                    shutil.copyfileobj(t.extractfile(m), o, 1 << 20)
                    continue
                z = subprocess.Popen(["lz4", "-dc"], stdin=subprocess.PIPE, stdout=o)
                shutil.copyfileobj(t.extractfile(m), z.stdin, 1 << 20)
                z.stdin.close()
                if z.wait():
                    raise SystemExit(f"STOP: {m.name} in {package} is damaged")


def from_zip(package, names, to):
    with zipfile.ZipFile(package) as z:
        for m in z.infolist():
            n = os.path.basename(m.filename)
            if n.removesuffix(".img") in names and n.endswith(".img"):
                with z.open(m) as i, open(f"{to}/{n}", "wb") as o:
                    shutil.copyfileobj(i, o, 1 << 20)
            elif n.endswith(
                ".zip"
            ):  # Google's download holds a second zip with the images
                with z.open(m) as i:
                    from_zip(i if i.seekable() else io.BytesIO(i.read()), names, to)


def folder(img, to):
    """A partition as a folder. Owners and labels are not kept: the build reads those from the image."""
    tmp = to + ".new"
    if os.path.exists(tmp):
        raise SystemExit(f"STOP: {tmp} is left from an interrupted run, delete it")
    os.makedirs(os.path.dirname(to), exist_ok=True)
    with open(img, "rb") as f:
        f.seek(1024)
        erofs = f.read(4) == b"\xe2\xe1\xf5\xe0"
    if erofs:
        run("fsck.erofs", "--extract=" + tmp, "--no-preserve", img)
    else:
        os.mkdir(tmp)
        run("debugfs", "-R", f'rdump / "{tmp}"', img)
    os.rename(tmp, to)


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    with open(f"{R}/targets/{sys.argv[1]}/target.toml", "rb") as f:
        conf = tomllib.load(f)
    os.chdir(R)
    for u in conf["unpack"]:
        want = [n for n in u["images"] if n != "super"] + u.get("super", [])
        missing = [n for n in want if not os.path.exists(f"{u['to']}/{n}.img")]
        if missing:
            found = glob.glob(u["package"])
            if len(found) != 1:
                sys.exit(f"STOP: need exactly one {u['package']}, found {len(found)}")
            tmp = u["to"] + "/unpack.tmp"
            os.makedirs(tmp)
            try:
                inside = [n for n in missing if n in u.get("super", [])]
                names = [n for n in missing if n not in inside] + ["super"] * bool(
                    inside
                )
                print(f"{found[0]}: {', '.join(names)}")
                (from_zip if found[0].endswith(".zip") else from_tar)(
                    found[0], names, tmp
                )
                for n in names:
                    if not os.path.exists(f"{tmp}/{n}.img"):
                        sys.exit(f"STOP: no {n} in {found[0]}")
                    raw(f"{tmp}/{n}.img")
                for n in inside:
                    run("lpunpack", "-p", n, f"{tmp}/super.img", tmp)
                for n in missing:
                    p = f"{u['to']}/{n}.img"
                    with open(f"{tmp}/{n}.img", "rb") as f:
                        h = hashlib.file_digest(f, "sha256").hexdigest()
                    if h != conf["inputs"].get(p, h):
                        sys.exit(
                            f"STOP: {n} in {found[0]} is another version than this target knows"
                        )
                    os.rename(f"{tmp}/{n}.img", p)
            finally:
                shutil.rmtree(tmp)
        todo = [n for n in u["folders"] if not os.path.exists(f"{u['folders_to']}/{n}")]
        with ThreadPoolExecutor() as pool:
            list(
                pool.map(
                    lambda n: folder(f"{u['to']}/{n}.img", f"{u['folders_to']}/{n}"),
                    todo,
                )
            )
        print(
            f"{u['to']}: {len(missing)} images and {len(todo)} folders made, the rest was there"
        )


if __name__ == "__main__":
    main()
