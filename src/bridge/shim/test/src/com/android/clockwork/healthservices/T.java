// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.SystemProperties;
import com.google.android.clockwork.healthservices.types.*;
import java.util.*;
import vendor.google_clockwork.healthservices.*;
public class T {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static int X;
    static final int A = 65538, B = 65539;
    static MetricsMapping m(int[] e, int[] d) {
        MetricsMapping m = new MetricsMapping();
        m.exerciseTypes = e;
        m.dataTypes = d;
        return m;
    }
    static boolean eq(int[] a, int... b) {
        return Arrays.equals(a, b);
    }
    static DataUpdate u(int t, int k) {
        DataUpdate u = new DataUpdate();
        if (k == 0) {
            u.metricData = new MetricData();
            u.metricData.dataType = t;
        }
        if (k == 1) {
            u.statsData = new StatsData();
            u.statsData.dataType = t;
        }
        if (k == 2) {
            u.largeDataUpdate = new LargeDataUpdate();
            u.largeDataUpdate.dataType = t;
        }
        return u;
    }
    public static void main(String[] z) throws Exception {
        R930Auto.sDir = java.nio.file.Files.createTempDirectory("r930").toFile();
        all(A);
        all(B);
        ok("both numbers filtered together",
                eq(R930Spo2.strip(new int[] {A, 7, B}), 7) && R930Spo2.only(new int[] {B, A}));
        ok("one already there, only the other added",
                eq(R930Spo2.announce(new int[] {B, 1}), 1, A, B, 65540, 65537, 65545));
        ok("65537, 65540, 65545 are ours too",
                R930Spo2.fromDriver(new DataUpdate[] {u(65537, 0), u(65540, 0), u(65545, 0)})
                                == null
                        && R930Spo2.strip(new int[] {65537, 65540, 65545}).length == 0);
        ok("neighbours 65536, 65552, 131072, 131329 pass",
                R930Spo2.fromDriver(new DataUpdate[] {
                                            u(65536, 0), u(65552, 0), u(131072, 0), u(131329, 0)})
                                        .length
                                == 4
                        && eq(R930Spo2.strip(new int[] {65536, 65552, 131329}), 65536, 65552,
                                131329));
        ok("Samsung's other private numbers never pass",
                R930Spo2.fromDriver(
                        new DataUpdate[] {u(65541, 0), u(65544, 1), u(131073, 2), u(131080, 0)})
                                == null
                        && R930Spo2.only(new int[] {65541, 131080})
                        && eq(R930Spo2.strip(new int[] {65542, 3, 131079}), 3));
        // the 13 lists of Samsung's original driver (924fd4fe); passive last
        int[][] og = {{20482, 65539, 65540, 4098, 4107, 20480, 4102},
                {20482, 65539, 65540, 4098, 4107, 4097, 20481, 131079, 20480, 4106, 4108},
                {20482, 65539, 65540, 4098, 4107, 4115},
                {20482, 65539, 65540, 4098, 4107, 4097, 20483, 4096, 20496, 40963},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 20480, 4102, 4103, 40963},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 20480, 4102, 4096, 20496, 40963},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 20480, 40963},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 20480, 4102, 4103, 4096, 20496, 40963,
                        40966, 40967, 4106, 4105, 4108, 131080, 4115},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 40963},
                {20482, 65539, 65540, 4098, 4107, 131074, 131078, 131076, 4097, 131073, 131077,
                        131075, 20481, 131079, 20483, 20492, 20480, 4102, 4096, 20496, 40966, 40967,
                        40963},
                {20482, 65539, 65540, 4098, 4107, 4097, 4106, 4105, 4108, 131080},
                {20482, 65539, 65540, 4098, 4107},
                {1, 2, 3, 6, 7, 20482, 6, 40960, 40961, 40962, 65537, 65538, 65541, 65542, 65543,
                        65539, 65540, 65544, 65545}};
        for (String sw : new String[] {"", "0"}) {
            SystemProperties.v = sw;
            MetricsMapping[] l = new MetricsMapping[13];
            for (int i = 0; i < 13; i++) l[i] = m(new int[] {i == 12 ? 0 : i + 1}, og[i].clone());
            R930Spo2.announce(l);
            boolean k = true;
            for (int i = 0; i < 13; i++) {
                int[] w = Arrays.stream(og[i]).filter(v -> v < 0x10000).toArray();
                if (i == 12) {
                    int[] x = sw.isEmpty() ? new int[] {A, B, 65540, 65537, 65545}
                                           : new int[] {65537, 65545};
                    int q = w.length;
                    w = Arrays.copyOf(w, q + x.length);
                    System.arraycopy(x, 0, w, q, x.length);
                }
                k &= eq(l[i].dataTypes, w);
            }
            ok("original driver's 13 lists" + (sw.isEmpty() ? "" : ", switched off")
                            + ": as with the patched driver",
                    k);
            ok("general list too",
                    eq(R930Spo2.announce(new int[] {1, 65537, 65541, 131073}),
                            sw.isEmpty() ? new int[] {1, A, B, 65540, 65537, 65545}
                                         : new int[] {1, 65537}));
        }
        SystemProperties.v = "";
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
    static void all(int x) {
        X = x;
        R930Spo2.sWanted = 0;
        R930Spo2.sService = null;
        SystemProperties.v = "";
        System.out.println("-- " + x);
        MetricsMapping[] a = {m(new int[] {8, 57}, new int[] {1, 2}),
                m(new int[] {0}, new int[] {1, 65537, 65545}), m(null, new int[] {5}),
                m(new int[] {0}, null), null};
        R930Spo2.announce(a);
        ok("only passive list gets it",
                eq(a[0].dataTypes, 1, 2) && eq(a[1].dataTypes, 1, A, B, 65540, 65537, 65545)
                        && eq(a[2].dataTypes, 5) && a[3].dataTypes == null);
        R930Spo2.announce(a);
        ok("no duplicate on second call", eq(a[1].dataTypes, 1, A, B, 65540, 65537, 65545));
        ok("plain list", eq(R930Spo2.announce(new int[] {1}), 1, A, B, 65540, 65537, 65545));
        ok("null lists",
                R930Spo2.announce((int[]) null) == null
                        && R930Spo2.announce((MetricsMapping[]) null) == null);
        SystemProperties.v = "0";
        MetricsMapping[] b = {m(new int[] {0}, new int[] {1})};
        R930Spo2.announce(b);
        ok("off switch", eq(b[0].dataTypes, 1) && eq(R930Spo2.announce(new int[] {1}), 1));
        ok("still filtered when off", eq(R930Spo2.strip(new int[] {X, 3}), 3));
        SystemProperties.v = "";
        int[] s = {1, 2};
        ok("untouched request is the same object", R930Spo2.strip(s) == s);
        ok("mixed request",
                eq(R930Spo2.strip(new int[] {1, X, 2, X}), 1, 2)
                        && !R930Spo2.only(new int[] {1, X}));
        ok("only ours",
                R930Spo2.only(new int[] {X}) && !R930Spo2.only(new int[0]) && !R930Spo2.only(null)
                        && R930Spo2.strip((int[]) null) == null);
        DataTypeOffset p = new DataTypeOffset(), q = new DataTypeOffset(), r = new DataTypeOffset();
        MetricOffset mo = new MetricOffset();
        mo.dataType = X;
        p._value = mo;
        StatsOffset so = new StatsOffset();
        so.dataType = X;
        q._value = so;
        MetricOffset m2 = new MetricOffset();
        m2.dataType = 1;
        r._value = m2;
        DataTypeOffset[] o = R930Spo2.strip(new DataTypeOffset[] {p, r, q, null});
        ok("offsets, both variants", o.length == 2 && o[0] == r && o[1] == null);
        AggregationConfigWithStartInfo c = new AggregationConfigWithStartInfo();
        c.aggregationConfig = new AggregationConfig();
        c.aggregationConfig.dataTypes = new int[] {X, 4};
        c.aggregationConfig.offsets = new DataTypeOffset[] {p, r};
        R930Spo2.strip(new AggregationConfigWithStartInfo[] {c, null});
        ok("aggregations",
                eq(c.aggregationConfig.dataTypes, 4) && c.aggregationConfig.offsets.length == 1);
        DataUpdate[] d = {u(1, 0), u(X, 0), u(X, 1), u(X, 2), u(2, 1), new DataUpdate()};
        DataUpdate[] e = R930Spo2.fromDriver(d);
        ok("driver's own value dropped, rest kept in order",
                e.length == 3 && e[0] == d[0] && e[1] == d[4] && e[2] == d[5]);
        ok("nothing left gives null", R930Spo2.fromDriver(new DataUpdate[] {u(X, 0)}) == null);
        DataUpdate[] f = {u(1, 0)}, g = {};
        ok("normal data is the same object",
                R930Spo2.fromDriver(f) == f && R930Spo2.fromDriver(g) == g);
        R930Spo2.flushed(6);
        HealthService h = new HealthService();
        R930Spo2.attach(h);
        R930Spo2.flushed(7);
        ok("flush answered, no crash without service", h.got == 7);
        R930Spo2.started(new int[] {1, X});
        ok("start noted", R930Spo2.sWanted != 0);
        R930Spo2.stopped(new int[] {1});
        ok("other stop ignored", R930Spo2.sWanted != 0);
        R930Spo2.stopped(new int[] {X});
        ok("stop noted", R930Spo2.sWanted == 0);
    }
}
