// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.*;
import com.google.android.clockwork.healthservices.types.*;
import java.util.*;
/**
 * Live heart rate through the shim: what goes in as 20482 must come out as type 3 records under
 * 65539, and nothing else may change.
 */
public class L {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static HealthService h;
    static R930Heart H = R930Heart.live;
    static DataUpdate u(int type, long ms, float v, int acc) {
        DataUpdate u = new DataUpdate();
        u.metricData = new MetricData();
        u.metricData.dataType = type;
        u.metricData.elapsedTimeSinceBootNanos = ms * 1000000;
        u.metricData.accuracy = (byte) acc;
        u.metricData.metricValue = new MetricValue();
        u.metricData.metricValue.floatValue = v;
        return u;
    }
    static void fresh(boolean want) {
        Handler.q.clear();
        Handler.hold = true;
        SystemProperties.v = "";
        H.pad();
        H.done.clear();
        h = new HealthService();
        R930Spo2.attach(h);
        R930Spo2.sWanted = 0;
        if (want)
            R930Spo2.sWanted = 2;
    }
    static long clock = 10000000;
    static Random r = new Random(5);
    /** one value a second */ static void feed(int secs, int acc) {
        for (int i = 0; i < secs; i++) {
            clock += 1000;
            SystemClock.ms = clock + 200;
            h.onDataUpdate(
                    new DataUpdate[] {u(20482, clock, 60 + r.nextInt(5), acc), u(2, clock, 1, 0)});
        }
    }
    /** the same with a wall clock that runs along (the laptop's does not) */ static void run(
            int secs) {
        for (int i = 0; i < secs; i++) {
            clock += 1000;
            if (H.heard(new DataUpdate[] {u(20482, clock, 60 + r.nextInt(5), 5), u(2, clock, 1, 0)},
                        1798000000000L, clock + 200))
                new R930Spo2(R930Spo2.HEART).run();
        }
    }
    static List<DataUpdate> ours() {
        List<DataUpdate> l = new ArrayList<>();
        for (DataUpdate[] a : h.data)
            if (a[0].metricData.dataType == 65539)
                l.add(a[0]);
        return l;
    }
    public static void main(String[] z) {
        fresh(false);
        feed(2000, 5);
        ok("nothing recorded while Fitbit has not asked",
                H.done.isEmpty() && Handler.q.isEmpty() && h.data.size() == 2000);
        fresh(true);
        DataUpdate[] a = {u(20482, clock += 1000, 61, 5)};
        ok("driver's array passes unchanged", R930Spo2.fromDriver(a) == a);
        fresh(true);
        run(860);
        ok("not before 15 minutes or 36 records", ours().isEmpty() && H.done.size() > 5);
        run(100);
        ok("delivered after 15 minutes", ours().size() == 1 && H.done.size() < 4);
        byte[] b = ours().get(0).metricData.metricValue.byteArrayValue;
        ok("container: one part, id 266, type 3, 32 bytes",
                b[0] == 10 && ours().get(0).metricData.metricValue.type == 2
                        && new String(b,
                                "ISO-8859-1".length() > 0
                                        ? java.nio.charset.StandardCharsets.ISO_8859_1
                                        : null)
                                .contains("\u0008\u008a\u0002\u0010\u0003\u0018\u0020\u0020"));
        fresh(true);
        for (int i = 0; i < 36 * 27; i++) {
            clock += 1000;
            SystemClock.ms = 1000;
            h.onDataUpdate(new DataUpdate[] {u(20482, clock, 60 + i % 2, 5)});
            R930Heart.live.toString();
        }
        ok("delivered at 36 records", Handler.q.size() >= 1);
        Handler.step(999);
        ok("once, empty follow-ups send nothing", ours().size() == 1);
        fresh(true);
        feed(120, 5);
        ok("live values still reach Google", h.data.size() == 120);
        int k = H.done.size();
        R930Spo2.flushing();
        Handler.step(9);
        ok("flush delivers what is finished", k > 0 && ours().size() == 1 && H.done.isEmpty());
        R930Spo2.flushing();
        Handler.step(9);
        ok("flush without records sends nothing", ours().size() == 1);
        fresh(true);
        feed(60, 5);
        H.done.clear();
        long c = clock;
        for (int i = 0; i < 50; i++) h.onDataUpdate(new DataUpdate[] {u(20482, c - i * 10, 99, 5)});
        H.pad();
        ok("repeated or older values are ignored", H.done.size() == 1);
        fresh(true);
        run(10);
        clock += 3600000;
        run(10);
        H.pad();
        ok("an hour without values: fillers up to the record's end, delivered at once, then a new "
                        + "record",
                ours().size() == 1 && H.done.size() == 1);
        fresh(true);
        h.onDataUpdate(new DataUpdate[] {u(20482, clock += 1000, Float.NaN, 5),
                u(20482, clock += 1000, -1, 5), u(20482, clock += 1000, 300, 5), null,
                new DataUpdate()});
        H.pad();
        ok("impossible values are ignored", H.done.isEmpty());
        for (int[] q : new int[][] {{0, 0}, {1, 0}, {2, 0}, {3, 1}, {4, 2}, {5, 2}}) {
            fresh(true);
            h.onDataUpdate(new DataUpdate[] {u(20482, clock += 5000, 70, q[0])});
            H.pad();
            ok("accuracy " + q[0] + " -> confidence " + q[1],
                    H.done.get(0)[5] == q[1] && H.done.get(0)[4] == 70);
        }
        fresh(true);
        long now = System.currentTimeMillis();
        clock += 5000;
        SystemClock.ms = clock;
        h.onDataUpdate(new DataUpdate[] {u(20482, clock, 70, 5)});
        H.pad();
        byte[] e = H.done.get(0);
        long t = (e[0] & 255) | (e[1] & 255) << 8 | (e[2] & 255) << 16 | (long) (e[3] & 255) << 24;
        ok("time is UTC", Math.abs(t - now / 1000) <= 1);
        fresh(true);
        H.heard(new DataUpdate[] {u(20482, clock += 1000, 70, 5)}, 1798000000000L, clock);
        H.heard(new DataUpdate[] {u(20482, clock += 1000, 70, 5)}, 1797999990000L, clock);
        H.pad();
        ok("clock set back 10 s: record closed, new one with the new time", H.done.size() == 2);
        fresh(true);
        SystemProperties.v = "0";
        feed(1000, 5);
        ok("off switch", H.done.isEmpty() && Handler.q.isEmpty());
        fresh(true);
        feed(120, 5);
        h.fail = true;
        R930Spo2.flushing();
        Handler.step(9);
        ok("error in the service is caught", R930Spo2.sOwn == null);
        fresh(true);
        feed(120, 5);
        R930Spo2.sService = null;
        R930Spo2.flushing();
        Handler.step(9);
        ok("no service: no crash", true);
        fresh(true);
        H.done.clear();
        for (int i = 0; i < 500; i++) {
            H.done.add(new byte[32]);
        }
        feed(1, 5);
        ok("never more than 360 records waiting", H.done.size() == 360);
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}
