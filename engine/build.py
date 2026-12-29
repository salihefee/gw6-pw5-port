#!/usr/bin/python3 -I
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Builds the images of a target from the original firmware in one go. Never flashes and never touches a watch.
usage: engine/build.py <target> <new work dir> [--root-shell] [--debug] [--package]      e.g. engine/build.py r930 build/out
--root-shell and --debug build in the patches with that option; --debug includes --root-shell. --package also makes the file for the flasher.
Every change is declared in targets/<target>/patches/NN-name/patch.toml; whatever differs from the originals and is not declared stops the build.
patch.toml: remove = [places]; [[dir]] to; [[build]] run = [command]; [[file]] to, from, plus optional changes (see change()).
Places are partition:/path. Sources are pixel:, samsung: (unpacked firmware), repo:, patch: (the patch's own folder), out: (made by [[build]]), secret:, orig: (the file at "to"),
built: (the same as the patches before left it; the only way for two patches to change one file)."""

import sys, os, re, subprocess, tomllib, hashlib, tarfile, io, glob, shutil, stat, time, traceback
from concurrent.futures import ThreadPoolExecutor

R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


class Stop(Exception):
    pass


def die(*a):
    raise Stop(" ".join(map(str, a)))


sha = lambda b: hashlib.sha256(b).hexdigest()


def shaf(p):
    with open(p, "rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def run(*a, ok=(0,), **k):
    r = subprocess.run(
        [str(x) for x in a], capture_output=True, text=True, errors="replace", **k
    )
    if r.returncode not in ok:
        die("failed:", *a[:6], "\n" + (r.stdout + r.stderr)[-1500:])
    return r.stdout


def listing(img, kind):
    """path -> (mode, uid, gid, size, label, sha256 or link target)"""
    t = {}
    for l in run("python3", "-I", f"{R}/engine/{kind}_ls.py", img).splitlines():
        p, m, u, g, n, a, x = l.split("\t")
        if kind == "ext4":
            m = int(m, 8)
            a = (
                dict(re.findall(r"6\.(selinux)=(\S+)", a)).get("selinux", "")
                if a.count("=") == 1
                else a
            )
        else:
            m = {"d": 0o40000, "-": 0o100000, "?": 0o120000}[m[0]] | int(m[1:], 8)
        t[p] = (m, int(u), int(g), n, a, x)
    return t


class Labels:
    """Label for a path on the device, from the firmware's own file_contexts: exact paths first, else the last rule that matches."""

    def __init__(s, files):
        s.exact, s.rules = {}, []
        for f in files:
            for l in open(f):
                w = l.split("#")[0].split()
                if len(w) < 2:
                    continue
                kind = w[1] if len(w) == 3 else None
                if re.search(r"[.^$?*+|\[({]", w[0].replace(r"\.", "")):
                    s.rules.append((re.compile(w[0]), kind, w[-1]))
                else:
                    s.exact[w[0].replace("\\", "")] = w[-1]

    def get(s, p, isdir):
        if p in s.exact:
            return s.exact[p]
        for r, k, l in reversed(s.rules):
            if k in (None, "-d" if isdir else "--") and r.fullmatch(p):
                return l


def change(b, f, where):
    """The changes a [[file]] can make to its source. All of them stop the build when the source is not as expected."""
    if "bytes" in f:  # [[offset, old hex, new hex], ...]
        b = bytearray(b)
        for o, old, new in f["bytes"]:
            old, new = bytes.fromhex(old), bytes.fromhex(new)
            if b[o : o + len(old)] != old or len(old) != len(new):
                die(where, "has other bytes at", hex(o))
            b[o : o + len(new)] = new
        b = bytes(b)
    for old, new, n in f.get(
        "replace", []
    ):  # [[text, new text, how often it must be there], ...]
        c = b.count(old.encode())
        if c != n:
            die(where, f"{c} times instead of {n}:", old[:80])
        b = b.replace(old.encode(), new.encode())
    for pat, new, n in f.get("regex", []):
        b, c = re.subn(pat.encode(), new.encode(), b, flags=re.S)
        if c != n:
            die(where, f"{c} matches instead of {n}:", pat[:80])
    if "set" in f:  # properties: replaced where they are, new ones at the end
        t = b.decode()
        new = []
        for k, v in f["set"].items():
            t, c = re.subn(rf"(?m)^{re.escape(k)}=.*$", lambda m: f"{k}={v}", t)
            if c > 1:
                die(where, k, "is there", c, "times")
            if not c:
                new.append(f"{k}={v}\n")
        b = (t + ("" if t.endswith("\n") else "\n") + "".join(new)).encode()
    if "append" in f:
        b += b"" if b.endswith(b"\n") else b"\n"
        b += source(f["append"], f)
    return b


def source(s, f):
    kind, _, p = s.partition(":")
    if kind in ("orig", "built"):
        return f["_" + kind]()
    if kind not in ROOTS:
        die("unknown source", s)
    return open(
        os.path.join(ROOTS[kind] if kind != "patch" else f["_dir"], p), "rb"
    ).read()


def expand(f, d):
    """A "from" with * stands for several files; sha256 is then the checksum over all names and checksums."""
    f = dict(f, _dir=d)
    if "*" not in f.get("from", ""):
        return [f]
    kind, _, p = f["from"].partition(":")
    g = sorted(glob.glob(f"{ROOTS[kind]}/{p}"))
    s = sha("".join(f"{shaf(x)}  {os.path.basename(x)}\n" for x in g).encode())
    if s != f.get("sha256"):
        die(f["from"], len(g), "files, checksum", s)
    return [
        dict(
            f,
            to=f["to"] + "/" + os.path.basename(x),
            sha256=shaf(x),
            **{"from": f"{kind}:{os.path.relpath(x, ROOTS[kind])}"},
        )
        for x in g
    ]


OPTIONS = {x[2:] for x in sys.argv[1:] if x.startswith("--")}
ARGS = [x for x in sys.argv[1:] if not x.startswith("--")]
if "debug" in OPTIONS:
    OPTIONS.add("root-shell")
if len(ARGS) != 2 or OPTIONS - {"root-shell", "debug", "package"}:
    sys.exit(__doc__)
sys.excepthook = lambda t, e, b: (
    print("STOP:", e) if t is Stop else traceback.print_exception(t, e, b)
)
POOL = ThreadPoolExecutor(8)
T = f"{R}/targets/{ARGS[0]}"
W = os.path.abspath(ARGS[1])
C = tomllib.load(open(T + "/target.toml", "rb"))
if os.path.exists(W):
    die(W, "exists already")
os.makedirs(W + "/out")
os.makedirs(W + "/files")
os.makedirs(os.path.join(R, C["roots"]["secret"]), mode=0o700, exist_ok=True)
rel = lambda p: os.path.join(R, os.path.expanduser(p))
ROOTS = {k: rel(v) for k, v in C["roots"].items()} | {
    "repo": R,
    "out": W + "/out",
    "patch": None,
}
ENV = dict(
    os.environ,
    E2FSPROGS_FAKE_TIME=str(C["time"]),
    SOURCE_DATE_EPOCH=str(C["time"]),
    LC_ALL="C",
)
VARS = (
    {"R": R, "OUT": W + "/out", "T": T}
    | {k.upper(): v for k, v in ROOTS.items() if v}
    | {
        k: (sorted(glob.glob(rel(v))) or die("not found:", v))[-1]
        for k, v in C["tools"].items()
    }
)

# 1. the inputs are the known originals
P = C["partitions"]
lists = {p: POOL.submit(listing, rel(c["image"]), c["type"]) for p, c in P.items()}
for (p, h), x in zip(
    C["inputs"].items(), POOL.map(lambda p: shaf(rel(p)), C["inputs"])
):
    if x != h:
        die("not the known original:", p)
print("inputs checked:", len(C["inputs"]))
orig = {p: x.result() for p, x in lists.items()}
labels = {p: Labels([rel(x) for x in c["contexts"]]) for p, c in P.items()}

# 2. collect the patches
want = {p: dict(t) for p, t in orig.items()}
new = {p: {} for p in P}
gone = {p: set() for p in P}
owner = {}


def place(s):
    p, _, x = s.partition(":")
    if p not in P or not re.fullmatch(r"/[\w./@+=-]+", x):
        die("bad place", s)
    return p, x


def add(p, x, mode, gid, label, data, n, again=False):
    if (p, x) in owner and not again:
        die(p + ":" + x, "is written by", owner[p, x], "and", n)
    owner[p, x] = n
    d = data is None
    up = os.path.dirname(x)
    if up not in want[p] or not stat.S_ISDIR(want[p][up][0]):
        die(p + ":" + x, "has no folder", up, f"({n})")
    label = (
        f"u:object_r:{label}:s0"
        if label
        else labels[p].get(P[p]["mount"] + x, d) or die("no label for", p + ":" + x)
    )
    want[p][x] = (
        (0o40000 if d else 0o100000) | mode,
        0,
        gid,
        "" if d else str(len(data)),
        label,
        "" if d else sha(data),
    )
    new[p][x] = data


PATCHES = sorted(os.path.dirname(x) for x in glob.glob(T + "/patches/*/patch.toml"))
conf = {d: tomllib.load(open(d + "/patch.toml", "rb")) for d in PATCHES}
conf = {d: c for d, c in conf.items() if c.get("option") in OPTIONS | {None}}


def commands(c):
    for b in c.get("build", []):
        run(
            *[re.sub(r"\$\{(\w+)\}", lambda m: VARS[m[1]], a) for a in b["run"]],
            cwd=R,
            env=ENV,
        )


built = {
    d: POOL.submit(commands, c) for d, c in conf.items()
}  # in order within a patch, patches side by side
for d, c in conf.items():
    n = os.path.basename(d)
    done = 0
    built[d].result()
    if bad := set(c) - {"name", "why", "option", "remove", "dir", "build", "file"}:
        die(n, "unknown keys", bad)
    for s in c.get("remove", []):
        p, x = place(s)
        k = [y for y in want[p] if y == x or y.startswith(x + "/")]
        if not k:
            die(n, "nothing to remove at", s)
        for y in k:
            del want[p][y]
        gone[p] |= set(k)
        done += 1
    for f in c.get("dir", []):
        p, x = place(f["to"])
        add(
            p, x, int(f.get("mode", "755"), 8), f.get("gid", 0), f.get("label"), None, n
        )
        done += 1
    for f in [y for x in c.get("file", []) for y in expand(x, d)]:
        if bad := {k for k in f if k[0] != "_"} - {
            "to",
            "from",
            "sha256",
            "mode",
            "gid",
            "label",
            "bytes",
            "replace",
            "regex",
            "set",
            "append",
        }:
            die(n, "unknown keys", bad)
        p, x = place(f["to"])
        old = orig[p].get(x)

        def original():
            if P[p]["type"] != "ext4" or not old:
                die(f["to"], "has no original")
            t = f"{W}/files/orig"
            run("debugfs", "-R", f"dump {x} {t}", rel(P[p]["image"]))
            b = open(t, "rb").read()
            return b if sha(b) == old[5] else die("could not read", f["to"])

        def earlier():
            return new[p].get(x) or die(f["to"], "was not written by a patch before")

        again = f["from"] == "built:"
        f["_orig"], f["_built"] = original, earlier
        b = source(f["from"], f)
        if "sha256" in f and sha(b) != f["sha256"]:
            die(f["from"], "is not the known file:", sha(b))
        if f["from"].split(":")[0] in ("pixel", "samsung") and "sha256" not in f:
            die(f["from"], "needs its sha256:", sha(b))
        # a file that replaces an original keeps its mode, group and label unless told otherwise
        keep = want[p].get(x) if again else old
        keep = keep if keep and not keep[0] & 0o40000 else None
        add(
            p,
            x,
            int(f["mode"], 8) if "mode" in f else keep[0] & 0o7777 if keep else 0o644,
            f.get("gid", keep[2] if keep else 0),
            f.get("label") or (keep[4].split(":")[2] if keep else None),
            change(b, f, f["to"]),
            n,
            again,
        )
        done += 1
    print(f"{n}: {done} changes")


# 3. write the images
def files(p):
    for i, (x, b) in enumerate(sorted(new[p].items())):
        h = f"{W}/files/{p}{i}"
        if b is not None:
            open(h, "wb").write(b)
            os.chmod(h, 0o600)
            os.utime(h, (C["time"],) * 2)
        yield x, b, h


def ext4(p, img):
    shutil.copyfile(rel(P[p]["image"]), img)
    size = os.path.getsize(img)
    os.truncate(img, size + (P[p]["grow_mb"] << 20))
    run("resize2fs", img, env=ENV)
    run(
        "e2fsck", "-fy", "-E", "unshare_blocks", img, ok=(0, 1), env=ENV
    )  # Pixel's images share equal blocks between files
    q = []
    rm = gone[p] | {x for x in new[p] if x in orig[p]}
    for x in sorted(rm, reverse=True):
        q.append(
            (
                "rmdir "
                if orig[p][x][0] & 0o40000 == 0o40000 and not orig[p][x][0] & 0o100000
                else "rm "
            )
            + x
        )
    labs = {}
    for x, b, h in files(p):
        m, u, g, _, l, _ = want[p][x]
        lf = labs.setdefault(l, f"{W}/files/label{len(labs)}")
        open(lf, "wb").write(l.encode() + b"\0")
        q += [
            f"mkdir {x}" if b is None else f"write {h} {x}",
            f"sif {x} mode 0{m:o}",
            f"sif {x} uid {u}",
            f"sif {x} gid {g}",
            f"ea_set -f {lf} {x} security.selinux",
        ]
    open(f"{W}/{p}.debugfs", "w").write("\n".join(q) + "\n")
    r = subprocess.run(
        ["debugfs", "-w", "-f", f"{W}/{p}.debugfs", img],
        capture_output=True,
        text=True,
        env=ENV,
    )
    bad = [
        l
        for l in (r.stdout + r.stderr).splitlines()
        if l.strip() and not re.match(r"debugfs|Allocated inode", l)
    ]
    if bad or r.returncode:
        die("debugfs on", p, *bad[:5])  # debugfs reports errors only as text
    run("e2fsck", "-fy", img, ok=(0, 1), env=ENV)
    for _ in range(2):
        run("resize2fs", "-M", img, env=ENV)
    run(
        "tune2fs",
        "-T",
        time.strftime("%Y%m%d%H%M%S", time.gmtime(C["time"])),
        img,
        env=dict(ENV, TZ="UTC"),
    )  # date of the last check
    run("e2fsck", "-fn", img, env=ENV)


def erofs(p, img):
    d = f"{W}/files/{p}"
    run("fsck.erofs", "--extract=" + d, "--no-preserve", rel(P[p]["image"]))
    own = {x: b for x, b, _ in files(p)}
    if gone[p]:
        die("removing files is not supported on", p)
    with tarfile.open(f"{W}/files/{p}.tar", "w", format=tarfile.PAX_FORMAT) as t:
        for x, (m, u, g, _, l, _) in sorted(want[p].items()):
            i = tarfile.TarInfo("." + x if x != "/" else "./")
            i.mode = m & 0o7777
            i.uid, i.gid, i.mtime = u, g, P[p]["time"]
            i.pax_headers = {"SCHILY.xattr.security.selinux": l}
            if m & 0o170000 == 0o40000:
                i.type = tarfile.DIRTYPE
                t.addfile(i)
                continue
            if m & 0o170000 != 0o100000:
                die("only files and folders are supported on", p)
            b = own[x] if x in own else open(d + x, "rb").read()
            i.size = len(b)
            t.addfile(i, io.BytesIO(b))
    run(
        "mkfs.erofs",
        "--quiet",
        "-b4096",
        "-T",
        P[p]["time"],
        "-U",
        P[p]["uuid"],
        "--tar=f",
        img,
        f"{W}/files/{p}.tar",
    )
    run("fsck.erofs", img)


def write(p):
    img = f"{W}/{p}.img"
    if not (new[p] or gone[p]):
        shutil.copyfile(rel(P[p]["image"]), img)
        return f"{p}: unchanged"
    {"ext4": ext4, "erofs": erofs}[P[p]["type"]](p, img)
    # 4. read back: originals plus the declared changes, nothing else
    got = listing(img, P[p]["type"])
    bad = [k for k in sorted(set(got) | set(want[p])) if got.get(k) != want[p].get(k)]
    if bad:
        die(
            len(bad),
            "wrong entries in",
            p,
            *[f"\n  {k} should be {want[p].get(k)} is {got.get(k)}" for k in bad[:10]],
        )
    return f"{p}: {len(got)} entries checked, {len(new[p])} written, {len(gone[p])} removed, {os.path.getsize(img)} bytes"


print(*POOL.map(write, P), sep="\n")

# 5. boot images and super
for i in C.get("image", []):
    if "run" in i:
        run(
            *[re.sub(r"\$\{(\w+)\}", lambda m: VARS[m[1]], a) for a in i["run"]],
            f"{W}/{i['name']}.img",
            cwd=R,
            env=ENV,
        )
    else:
        open(f"{W}/{i['name']}.img", "wb").write(
            change(open(rel(i["from"]), "rb").read(), i, i["name"])
        )
s = C["super"]
a = []
for p in s["order"]:
    a += [
        "--partition",
        f"{p}:readonly:{os.path.getsize(f'{W}/{p}.img')}:{s['group']}",
        "--image",
        f"{p}={W}/{p}.img",
    ]
if (n := sum(os.path.getsize(f"{W}/{p}.img") for p in s["order"])) > s["group_size"]:
    die("too big for super:", n)
run(
    "lpmake",
    "--metadata-size",
    s["metadata_size"],
    "--super-name",
    "super",
    "--metadata-slots",
    s["slots"],
    "--device",
    f"super:{s['size']}",
    "--group",
    f"{s['group']}:{s['group_size']}",
    "--sparse",
    *a,
    "--output",
    W + "/super.img",
)
shutil.rmtree(W + "/files")  # holds copies of the secrets
with open(W + "/SHA256SUMS", "w") as f:
    g = sorted(glob.glob(W + "/*.img"))
    for x, h in zip(g, POOL.map(shaf, g)):
        f.write(f"{h}  {os.path.basename(x)}\n")
if (
    "package" in OPTIONS
):  # tar with its md5 sum as the last line, as Samsung's flasher wants it
    k = C["package"]
    t = f"{W}/{k['name']}{'_debug' if 'debug' in OPTIONS else ''}.tar"
    with tarfile.open(t, "w", format=tarfile.GNU_FORMAT) as f:
        for n in k["files"]:
            i = f.gettarinfo(f"{W}/{n}", n)
            i.uid = i.gid = 0
            i.uname = i.gname = "root"
            i.mode, i.mtime = 0o644, C["time"]
            with open(f"{W}/{n}", "rb") as b:
                f.addfile(i, b)
    with open(t, "rb") as f:
        h = hashlib.file_digest(f, "md5").hexdigest()
    with open(t, "a") as f:
        f.write(f"{h}  {os.path.basename(t)}\n")
    os.rename(t, t + ".md5")
    print("package:", t + ".md5")
print("done:", W)
