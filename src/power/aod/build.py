#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Blood oxygen and sleep shim (announces 65537-65540 and 65545, sends live heart rate, zone minutes, cardio load, energy burned, finished nights and one prepared message for each): adds R930Spo2, R930Heart, R930Auto, R930Day, R930Energy, R930Steps, R930Move, R930Motion, R930Warm, the converters and the hooks to our wear-service.jar.
usage: python3 -I build.py <in.jar> <out.jar> <new work dir>"""

import sys, os, re, struct, zlib, hashlib, zipfile, subprocess, glob, shutil

inp, out, wd = sys.argv[1:]
AOD = os.path.dirname(os.path.abspath(__file__))
H = AOD + "/../../bridge/shim"
SDK = os.path.expanduser("~/Android/Sdk")
os.makedirs(wd)
run = lambda *a: subprocess.run(a, check=True)


def sums(d):
    d[12:32] = hashlib.sha1(d[32:]).digest()
    d[8:12] = struct.pack("<I", zlib.adler32(d[12:]))
    return d


z = zipfile.ZipFile(inp)
d = bytearray(z.read("classes.dex"))
assert hashlib.sha256(open(inp, "rb").read()).hexdigest().startswith("4ba30c90"), (
    "wrong input"
)
# version 041 with a single dex inside: same layout as 039 apart from the longer header, but baksmali 2.5.2 refuses the number
assert d[4:7] == b"041" and struct.unpack_from("<II", d, 0x70) == (len(d), 0)
d[4:7] = b"039"
open(wd + "/in.dex", "wb").write(sums(d))
run("baksmali", "d", "-o", wd + "/smali", wd + "/in.dex")
# helper class
src = glob.glob(H + "/stubs/**/*.java", recursive=True)
J = sorted(
    glob.glob(H + "/java/com/android/clockwork/healthservices/*.java")
    + glob.glob(H + "/../sleep/java/com/android/clockwork/healthservices/*.java")
    + glob.glob(H + "/../spo2/java/com/android/clockwork/healthservices/*.java")
    + glob.glob(AOD + "/java/com/android/clockwork/healthservices/*.java")
)
os.makedirs(wd + "/cls")
aj = sorted(glob.glob(SDK + "/platforms/*/android.jar"))[0]
run(
    "javac",
    "-encoding",
    "UTF-8",
    "-nowarn",
    "-source",
    "11",
    "-target",
    "11",
    "-cp",
    aj,
    "-d",
    wd + "/cls",
    *J,
    *[s for s in src if "/android/os/" not in s],
    *[
        H + "/stubs/android/os/" + x + ".java"
        for x in (
            "SystemProperties",
            "FileUtils",
            "WearModeManagerInternal",
            "ServiceManager",
            "Temperature",
        )
    ],
)
os.makedirs(wd + "/hdex")
run(
    SDK + "/build-tools/36.0.0/d8",
    "--min-api",
    "33",
    "--release",
    "--lib",
    aj,
    "--classpath",
    wd + "/cls",
    "--output",
    wd + "/hdex",
    *glob.glob(wd + "/cls/com/android/clockwork/healthservices/R930*.class"),
)
run("baksmali", "d", "-o", wd + "/hs", wd + "/hdex/classes.dex")
hs = glob.glob(wd + "/hs/**/*.smali", recursive=True)
print("helpers", *sorted(os.path.basename(x)[:-6] for x in hs))
assert len(hs) == 31, (
    hs
)  # 14 + R930Aod, R930Aod$Sys, R930AodSys, R930State, R930State$1, R930Steps, R930Energy, R930Energy$Minute, R930Energy$Out, R930Age, R930Heat, R930State$Mode, R930State$$ExternalSyntheticLambda0, R930Water
A = "com/android/clockwork/healthservices/"
K = {os.path.basename(x)[:-6]: x for x in hs}
h = open(K["R930Spo2"]).read()
[shutil.copy(x, f"{wd}/smali/{A}{n}.smali") for n, x in K.items() if n != "R930Spo2"]
# DataUpdate has no constructor of its own any more (inlined by Google's compiler): do what Google's code does, call Object's
X = "Lcom/google/android/clockwork/healthservices/types/DataUpdate;-><init>()V"
assert h.count(X) == 1
open(f"{wd}/smali/{A}R930Spo2.smali", "w").write(
    h.replace(X, "Ljava/lang/Object;-><init>()V")
)
# hooks
C = "Lcom/android/clockwork/healthservices/R930Spo2;"
V = "Lvendor/google_clockwork/healthservices/"
D = "Lcom/google/android/clockwork/healthservices/types/DataUpdate;"


def edit(f, name, entry="", ret=None):
    p = f"{wd}/smali/{f}.smali"
    t = open(p).read()
    m = re.findall(
        r"^\.method [^\n]*\b" + re.escape(name) + r".*?^\.end method\n", t, re.S | re.M
    )
    assert len(m) == 1, (name, len(m))
    n = m[0]
    if entry:
        n, k = re.subn(
            r"(\n    \.registers \d+\n)", lambda x: x[1] + "\n" + entry, n, count=1
        )
        assert k == 1
    if ret:
        k = n.count("    return-object p0\n")
        assert k == 1, (name, k)
        n = n.replace("    return-object p0\n", ret + "\n    return-object p0\n")
    open(p, "w").write(t.replace(m[0], n))
    print("hooked", name.split("(")[0])


I = lambda reg, sig: f"    invoke-static {{{reg}}}, {C}->{sig}\n"


def guard(
    r, pre="", mark="", extra=""
):  # nothing but 65538 -> do not call the driver; else take it out
    return (
        (I(r, mark + "([I)V") if mark else "")
        + I(r, "only([I)Z")
        + f"\n    move-result v0\n\n    if-eqz v0, :r930_go\n\n{pre}    return-void\n\n    :r930_go\n"
        + I(r, "strip([I)[I")
        + f"\n    move-result-object {r}\n\n"
        + extra
    )


P = "vendor/google_clockwork/healthservices/IHealthServices$Stub$Proxy"
obj = lambda r, t: (
    I(r, f"strip([{V}{t};)[{V}{t};") + f"\n    move-result-object {r}\n\n"
)
edit(
    P, "startTracking(", guard("p2", mark="started", extra=obj("p3", "DataTypeOffset"))
)
edit(
    P,
    "startTrackingWithAggregations(",
    I("p2", "started([I)V")
    + I("p2", "strip([I)[I")
    + "\n    move-result-object p2\n\n"
    + obj("p3", "DataTypeOffset")
    + obj("p5", "AggregationConfigWithStartInfo"),
)
edit(P, "stopTracking(", guard("p1", mark="stopped"))
for n, r in (
    ("updateTrackingConfig(", "p2"),
    ("pauseTracking(", "p1"),
    ("resumeTracking(", "p1"),
):
    edit(P, n, guard(r))
edit(
    P,
    "flush(",
    I("", "flushing()V") + "\n" + guard("p2", pre=I("p1", "flushed(I)V") + "\n"),
)
edit(P, "setProfile(", I("p1, p2, p3, p4", "profile(FFIB)V") + "\n")
edit(P, "setOemCustomConfiguration(", I("p1, p2", "configured(I[B)V") + "\n")
edit(
    P,
    "getSupportedMetrics(",
    ret=I("p0", "announce([I)[I") + "\n    move-result-object p0\n",
)
edit(
    P,
    "getSupportedMetricsMapping(",
    ret=I("p0", f"announce([{V}MetricsMapping;)[{V}MetricsMapping;")
    + "\n    move-result-object p0\n",
)
edit(
    A + "HealthService",
    "onHalConnected(",
    I("p0", "attach(Lcom/android/clockwork/healthservices/HealthService;)V") + "\n",
)
edit(
    A + "HealthService",
    "onStart(",
    "    invoke-static {}, Lcom/android/clockwork/healthservices/R930Hub;->register()V\n",
)
edit(
    A + "HealthService",
    "onBootPhase(",
    "    invoke-static {p1}, Lcom/android/clockwork/healthservices/R930State;->phase(I)V\n",
)
edit(
    A + "HealthService",
    "onDataUpdate(",
    I("p1", f"fromDriver([{D})[{D}")
    + "\n    move-result-object p1\n\n    if-nez p1, :r930_go\n\n    return-void\n\n    :r930_go\n",
)
O = "com/android/clockwork/displayoffload/"
Q = "Lcom/android/clockwork/healthservices/R930AodSys;"
edit(
    O + "DisplayOffloadService$7",
    "onDisplayChanged(",
    f"    invoke-static {{}}, {Q}->changed()V\n",
)
edit(
    O + "WearAsyncDisplayOffloader",
    "startOffload(",
    f"    invoke-static {{}}, {Q}->noOffload()Z\n\n    move-result v0\n\n    if-eqz v0, :r930_go\n\n    const/4 v0, 0x0\n\n    return v0\n\n    :r930_go\n",
)
run("smali", "a", "-j", "1", "--api", "29", "-o", wd + "/out.dex", wd + "/smali")
x = bytearray(open(wd + "/out.dex", "rb").read())


# smali does not count filled-new-array arguments in outs_size, Google's compiler does: put the original numbers back
def outs(p):
    r = {}
    T = subprocess.run(
        [SDK + "/build-tools/36.0.0/dexdump", "-d", p],
        capture_output=True,
        text=True,
        errors="replace",
        check=True,
    ).stdout
    c = None
    for l in T.split("\n"):
        if m := re.match(r"  Class descriptor +: '(.*)'", l):
            c = m[1]
        elif m := re.match(r"      name +: '(.*)'", l):
            n = m[1]
        elif m := re.match(r"      type +: '(.*)'", l):
            ty = m[1]
        elif m := re.match(r"      (registers|ins|outs) +: (\d+)", l):
            r.setdefault((c, n, ty), {})[m[1]] = int(m[2])
        elif m := re.match(r"^([0-9a-f]{6}): +\|\[([0-9a-f]{6})\]", l):
            r[c, n, ty]["off"] = int(m[2], 16)
    return r


open(wd + "/orig.dex", "wb").write(z.read("classes.dex"))
a, b = outs(wd + "/orig.dex"), outs(wd + "/out.dex")
fixed = 0
for k, v in a.items():
    w = b[k]
    if w["outs"] < v["outs"]:
        o = w["off"]
        assert (
            struct.unpack_from("<HHH", x, o) == (w["registers"], w["ins"], w["outs"])
            and w["registers"] == v["registers"]
        ), k
        struct.pack_into("<H", x, o + 4, v["outs"])
        fixed += 1
sums(x)
print("dex", bytes(x[:7]), len(d), "->", len(x), "outs restored", fixed)
# same packing as the input: stored, dex aligned to 4 bytes
i = z.getinfo("classes.dex")
assert i.compress_type == 0
with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as o:
    for e in z.infolist():
        n = zipfile.ZipInfo(e.filename, e.date_time)
        n.external_attr = e.external_attr
        n.compress_type = e.compress_type
        n.create_system = e.create_system
        if e.filename == "classes.dex":
            n.extra = b"\0" * (-(o.fp.tell() + 30 + len(e.filename)) % 4)
        o.writestr(n, bytes(x) if e.filename == "classes.dex" else z.read(e))
q = zipfile.ZipFile(out)
assert q.testzip() is None
h = q.getinfo("classes.dex").header_offset
b = open(out, "rb").read()
off = h + 30 + sum(struct.unpack("<HH", b[h + 26 : h + 30]))
assert off % 4 == 0 and b[off : off + 4] == b"dex\n"
print(hashlib.sha256(b).hexdigest(), out)
