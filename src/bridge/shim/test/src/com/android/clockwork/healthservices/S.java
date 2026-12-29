// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.*;
import com.google.android.clockwork.healthservices.types.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/**
 * Sending, the end of the settling time, the device state's text: java S <blood oxygen message>
 * <sleep message>
 */
public class S {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static HealthService h;
    static File d;
    static void fresh() throws Exception {
        Handler.q.clear();
        Handler.hold = true;
        d = Files.createTempDirectory("r930").toFile();
        R930Auto.sDir = d;
        R930Auto.sWatch = null;
        R930Spo2.sWanted = 0;
        R930Spo2.sFirst = 0;
        R930Spo2.sSettled = false;
        R930Spo2.sBefore = -1;
        R930Spo2.sSaved = -1;
        h = new HealthService();
        R930Spo2.attach(h);
        SystemProperties.v = "";
    }
    static DataUpdate[] beat() {
        DataUpdate u = new DataUpdate();
        u.metricData = new MetricData();
        u.metricData.dataType = 2;
        u.metricData.metricValue = new MetricValue();
        return new DataUpdate[] {u};
    }
    static int want() throws Exception {
        File f = new File(d, "want");
        return f.exists() ? Files.readAllBytes(f.toPath())[0] : -1;
    }
    public static void main(String[] z) throws Exception {
        for (int i = 0; i < 2; i++) {
            int t = 65538 + i;
            byte[] M = Files.readAllBytes(Paths.get(z[i]));
            fresh();
            R930Spo2.send(t, M);
            DataUpdate u = h.data.size() == 1 ? h.data.get(0)[0] : null;
            ok(t + " sent once, through our own filter", u != null && h.data.get(0).length == 1);
            ok(t + " exact bytes, number, type",
                    u != null && u.metricData.dataType == t && u.metricData.metricValue.type == 2
                            && Arrays.equals(u.metricData.metricValue.byteArrayValue, M)
                            && u.statsData == null && u.largeDataUpdate == null);
            ok(t + " the same from the driver is dropped",
                    R930Spo2.fromDriver(h.data.get(0)) == null);
            R930Spo2.sService = null;
            R930Spo2.send(t, M);
            ok(t + " no service: no crash", h.data.size() == 1);
            fresh();
            h.fail = true;
            try {
                R930Spo2.send(t, M);
            } catch (Throwable e) {
            }
            ok(t + " error in the service: filter closed again", R930Spo2.sOwn == null);
        }
        // Fitbit asks for its numbers one by one; what it wanted before counts for 30 min after its
        // first request, by the clock that also runs while the watch sleeps
        fresh();
        Files.write(new File(d, "want").toPath(), new byte[] {7});
        SystemClock.ms = 1000000;
        R930Spo2.started(new int[] {1, 65539});
        Handler.step(9);
        ok("old wishes count at first", want() == 7);
        SystemClock.ms += R930Spo2.SETTLE - 1000;
        R930Spo2.fromDriver(beat());
        Handler.step(9);
        ok("still before the end", want() == 7 && !R930Spo2.sSettled);
        SystemClock.ms += 2000;
        R930Spo2.fromDriver(beat());
        Handler.step(9);
        ok("first delivery after the end makes them final", want() == 2 && R930Spo2.sSettled);
        R930Spo2.fromDriver(beat());
        ok("only once",
                Handler.q.stream().noneMatch(
                        r -> r instanceof R930Spo2 && ((R930Spo2) r).mFlushId == R930Spo2.WANT));
        R930Spo2.started(new int[] {65538});
        Handler.step(9);
        ok("a later request counts at once", want() == 3);
        R930Spo2.stopped(new int[] {65538});
        Handler.step(9);
        ok("a stop too", want() == 2);
        fresh();
        Files.write(new File(d, "want").toPath(), new byte[] {7});
        SystemClock.ms = 1000000;
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        SystemClock.ms += R930Spo2.SETTLE;
        R930Spo2.flushing();
        Handler.step(9);
        ok("a flush ends it as well", want() == 2);
        fresh();
        R930Spo2.fromDriver(beat());
        ok("nobody has asked: nothing to end", Handler.q.isEmpty() && want() == -1);
        String[] p = {"0 0 1 0 4 1", "0 0 0 0 4 1", "0 0 1 1 4 1", "0 0 0 1 4 1"};
        for (int i = 0; i < 4; i++) ok("position " + i, R930State.text(0, 0, i, 4, 1).equals(p[i]));
        ok("position unknown = left wrist, buttons right",
                R930State.text(0, 0, 9, 0, 1).equals("0 0 1 0 0 1"));
        ok("bedtime, saver, touch", R930State.text(1, 1, 0, 0, 0).equals("1 1 1 0 0 0"));
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}
