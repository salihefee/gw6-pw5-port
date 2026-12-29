// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.*;
import com.google.android.clockwork.healthservices.types.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
/**
 * Energy burned: midnight, restarts, off the wrist, gaps, clock, profile, workouts, requests, the
 * driver's own values. The arithmetic itself: test/energy.py.
 */
public class G {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static R930Energy e;
    static long OFF;
    static int walked;
    static final int M = 60000;
    /**
     * Health Services' own rule (boj.g and bes.g of the installed app): the difference to the last
     * total, all of it if the new one is smaller; the day is that of the interval's start.
     */
    static class Whs {
        MetricData last;
        double all;
        int points, zero;
        long before = -1;
        boolean rising = true;
        TreeMap<LocalDate, Double> day = new TreeMap<>();
        void take(float v, long at, long off) {
            float d = v;
            long from = at;
            if (last != null) {
                from = last.elapsedTimeSinceBootNanos / 1000000;
                if (last.metricValue.floatValue <= v)
                    d -= last.metricValue.floatValue;
            }
            last = C.u(3, at, 0, v, 0).metricData;
            rising &= at > before;
            before = at;
            all += d;
            points++;
            if (d == 0)
                zero++;
            day.merge(Instant.ofEpochMilli(from + off).atZone(ZoneId.systemDefault()).toLocalDate(),
                    (double) d, Double::sum);
        }
    }
    static Whs w;
    static void fresh() {
        e = new R930Energy();
        w = new Whs();
        walked = 0;
    }
    static void hear(long now, DataUpdate... a) {
        e.heard(a, now, OFF);
        for (R930Energy.Out x : e.take()) w.take(x.total, x.at, OFF);
    }
    static void run(long from, int secs, int hr, int acc, int perMin) {
        for (int i = 0; i < secs; i++) {
            long t = from + i * 1000L;
            hear(t + 5, C.u(20482, t, 0, hr, acc));
            if (perMin > 0 && i % 10 == 9)
                hear(t + 505, C.u(1, t + 500, walked += perMin / 6, 0, 0));
        }
    }
    static boolean near(double a, double b, double d) {
        return Math.abs(a - b) <= d;
    }
    static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
    static byte[] rest(int v) {
        return new byte[] {8, (byte) v};
    }
    public static void main(String[] z) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT-3"));
        R930Day.sDir = Files.createTempDirectory("r930g").toFile();
        File file = new File(R930Day.sDir, "energy.txt");
        long mid = LocalDate.of(2026, 12, 30)
                           .atStartOfDay(ZoneId.systemDefault())
                           .toInstant()
                           .toEpochMilli();
        long T = 10 * 3600000L;
        OFF = mid - T; // midnight is at T
        final double Q = .906; // kcal of a quiet minute without a profile
        fresh();
        e.start(T - 3600000, OFF, true);
        hear(T - M * 48 + 1);
        ok("quiet: nothing before the values can be late, then every minute", w.points == 0);
        hear(T - M * 47 + 1);
        ok("one minute at 1.0 MET, no profile: 0.906 kcal",
                w.points == 1 && near(w.all, Q, 1e-6) && w.before == T - 59 * M);
        fresh();
        e.start(T - 3600000, OFF, true);
        hear(T + 3600000 + R930Energy.LATE);
        ok("two hours around midnight: 60 minutes each day",
                w.points == 120 && near(w.day.get(LocalDate.of(2026, 12, 29)), 59 * Q + Q, 1e-3)
                        && near(w.day.get(LocalDate.of(2026, 12, 30)), 60 * Q, 1e-3));
        ok("every minute has its own time, full minutes", w.rising && w.before == T + 3600000);
        fresh();
        e.start(T - M * 30, OFF, true);
        run(T - M * 30, 3600, 105, 5, 110);
        hear(T + M * 30 + R930Energy.LATE);
        double d1 = w.day.get(LocalDate.of(2026, 12, 29)),
               d2 = w.day.get(LocalDate.of(2026, 12, 30));
        ok("walk across midnight: both halves alike " + f(d1) + " " + f(d2),
                near(d1, d2, .5) && d1 > 30 * Q * 3 && near(d1 + d2, w.all, 1e-3));
        // restarts
        double a0;
        {
            fresh();
            e.start(T, OFF, true);
            run(T, 1800, 70, 5, 0);
            hear(T + 1800000 + R930Energy.LATE);
            a0 = w.all;
            Whs k = w;
            e = new R930Energy();
            e.start(T + 1800000 + R930Energy.LATE + M, OFF, true);
            run(T + 1800000 + R930Energy.LATE + M, 1800, 70, 5, 0);
            hear(T + 7200000);
            ok("restart of the interface, same receiver: goes on without a jump " + f(a0) + " "
                            + f(w.all),
                    w == k && w.rising
                            && near(w.all,
                                    a0
                                            + (7200000 - 1800000 - R930Energy.LATE - M
                                                      - R930Energy.LATE)
                                                    / M * Q,
                                    8));
        }
        {
            fresh();
            e.start(T, OFF, true);
            hear(T + 20 * 3600000L);
            double all = w.all;
            w = new Whs();
            e.stop();
            e.start(T + 20 * 3600000L + 5000, OFF, true);
            hear(T + 21 * 3600000L + R930Energy.LATE);
            ok("receiver restarts: the day is not counted again " + f(all) + " + " + f(w.all),
                    w.all <= (60 + 12) * Q + 1e-3 && w.all >= 59 * Q);
            fresh();
            e.start(T, OFF, true);
            hear(T + 20 * 3600000L);
            w = new Whs();
            e.start(T + 20 * 3600000L + 5000, OFF, true);
            hear(T + 21 * 3600000L + R930Energy.LATE);
            ok("the same without a stop before it",
                    w.all <= (60 + 12) * Q + 1e-3 && w.all >= 59 * Q);
            fresh();
            e.start(T, OFF, true);
            hear(T + 3600000);
            double h = w.all;
            e.start(T + 3600000 + 1, OFF, true);
            hear(T + 7200000 + R930Energy.LATE);
            ok("asked twice, same receiver: nothing lost or doubled " + f(w.all),
                    near(w.all, 120 * Q, 1e-3));
        }
        // off the wrist, gaps, collected values
        fresh();
        e.start(T, OFF, true);
        run(T, 1800, 120, 1, 0);
        hear(T + M * 30 + R930Energy.LATE);
        ok("off the wrist or on the charger: 1.0 MET goes on",
                w.points == 30 && near(w.all, 30 * Q, 1e-3));
        fresh();
        e.start(T, OFF, true);
        run(T, 1800, 120, 2, 0);
        hear(T + M * 30 + R930Energy.LATE);
        ok("doubtful heart rate is not used", near(w.all, 30 * Q, 1e-3));
        fresh();
        e.start(T, OFF, true);
        run(T, 600, 60, 5, 0);
        hear(T + 9 * 3600000L);
        ok("nothing for almost nine hours: every minute filled in, once",
                w.points == 9 * 60 - 12 && w.rising && w.zero == 0
                        && w.before == T + 9 * 3600000L - R930Energy.LATE);
        for (int walk : new int[] {0, 108}) {
            double[] r = new double[3];
            for (int mode = 0; mode < 3; mode++) {
                fresh();
                e.start(T, OFF, true);
                List<DataUpdate> hb = new ArrayList<>(), sb = new ArrayList<>();
                for (int i = 0; i < 3600; i++) {
                    long t = T + i * 1000L;
                    DataUpdate h = C.u(20482, t, 0, walk > 0 ? 108 : 52, 5),
                               s = walk > 0 && i % 10 == 9 ? C.u(1, t + 500, walked += 18, 0, 0)
                                                           : null;
                    if (mode == 0) {
                        hear(t + 5, h);
                        if (s != null)
                            hear(t + 505, s);
                    } else {
                        hb.add(h);
                        if (s != null)
                            sb.add(s);
                        if (i % 600 == 599) {
                            if (mode == 1) {
                                hb.addAll(sb);
                                hear(t + 600, hb.toArray(new DataUpdate[0]));
                            } else {
                                hear(t + 600, hb.toArray(new DataUpdate[0]));
                                hear(t + 700, sb.toArray(new DataUpdate[0]));
                            }
                            hb.clear();
                            sb.clear();
                        }
                    }
                }
                hear(T + 3600000 + R930Energy.LATE);
                r[mode] = w.all;
            }
            ok((walk > 0 ? "walking" : "asleep")
                            + ", live and collected for 10 minutes in two ways: the same "
                            + f(r[0]),
                    r[0] == r[1] && r[0] == r[2]
                            && (walk > 0 ? r[0] > 200 * Q : near(r[0], 60 * Q, 1e-3)));
        }
        // the clock
        for (long jump : new long[] {3600000, -3600000, 30000, -30000, 86400000L}) {
            fresh();
            long keep = OFF;
            e.start(T, OFF, true);
            run(T, 1810, 60, 5, 0);
            OFF += jump;
            run(T + 1810000, 1790, 60, 5, 0);
            hear(T + 3600000 + R930Energy.LATE + M);
            ok("clock set by " + jump / 1000 + " s: 60 minutes, one more or less, in order ("
                            + w.points + ")",
                    w.points >= 59 && w.points <= 62 && w.rising && w.zero == 0
                            && (w.before + OFF) % M == 0);
            OFF = keep;
        }
        fresh();
        e.start(T, OFF, true);
        for (int i = 0; i < 60; i++) {
            OFF += i % 2 == 0 ? 900 : -900;
            run(T + i * M, 60, 60, 5, 0);
        }
        hear(T + 3600000 + R930Energy.LATE);
        ok("small corrections of the clock: 60 minutes", w.points == 60);
        OFF = mid - T;
        // the body
        fresh();
        ok("defaults of the chip", e.resting == 9060 && e.rest == 50);
        e.configure(3, rest(58));
        ok("only the resting heart rate known: 170 cm, 70 kg, 35, male",
                e.rest == 58 && e.resting == 11073);
        e.profile(182.6f, 81.27f, 41, 1);
        ok("profile: whole cm, 0.1 kg; " + e.resting,
                e.height == 1820 && e.mass == 812 && e.age == 41 && e.female
                        && e.resting == R930Energy.resting(812, 1820, 41, true));
        e.save();
        int kept = e.resting;
        R930Energy e2 = new R930Energy();
        e2.start(T, OFF, false);
        ok("body and resting heart rate come back after a restart",
                e2.resting == kept && e2.rest == 58 && e2.female);
        e2.profile(0, 0, 0, 2);
        ok("empty profile changes no value, no sex counts as male",
                e2.height == 1820 && e2.mass == 812 && e2.age == 41 && !e2.female);
        e2.profile(Float.NaN, -5, 0, 0);
        ok("nonsense changes nothing", e2.height == 1820 && e2.mass == 812);
        boolean good = true;
        for (String x : new String[] {"", "x", "1 2 3", "0 0 0 0 0", "700 1700 35 50 2",
                     "99999999999 1 1 1 1", "700 1700 300 50 0"}) {
            Files.write(file.toPath(), x.getBytes());
            R930Energy q = new R930Energy();
            q.load();
            good &= q.resting == 9060 && q.mass == 700;
        }
        ok("damaged files: defaults", good);
        e2.configure(3, new byte[] {8});
        e2.configure(3, null);
        e2.configure(1, rest(99));
        ok("bad or other settings ignored", e2.rest == 58);
        Files.delete(file.toPath());
        // requests
        fresh();
        e.start(T, OFF, true);
        hear(T + 3600000);
        double u = w.all;
        int pts = w.points;
        e.stop();
        hear(T + 7200000);
        ok("after a stop nothing is sent", w.points == pts);
        e.start(T + 7200000, OFF, true);
        hear(T + 10800000);
        ok("asked again: the time in between is not counted " + f(w.all),
                near(w.all, (60 + 48 + 0) * Q, 1.01 * Q) && w.rising);
        fresh();
        e.start(T, OFF, true);
        hear(T + M * 3 + 20000);
        for (int i = 0; i < 5; i++) {
            e.stop();
            e.start(T + M * 3 + 21000 + i * 1000, OFF, true);
        }
        hear(T + M * 20);
        ok("stopped and asked five times within a minute: every minute once (" + w.points + ")",
                w.points == 8 && near(w.all, 8 * Q, 1e-3) && w.rising);
        // Samsung's own type 3
        fresh();
        e.start(T, OFF, true);
        ok("its zeros never pass", e.refuse(C.u(3, T, 0, 0, 0).metricData));
        hear(T + 3600000);
        ok("after ours was sent its values are dropped", e.refuse(C.u(3, T, 0, 5, 0).metricData));
        fresh();
        e.start(T, OFF, true);
        ok("it delivers first: it passes and we are silent",
                !e.refuse(C.u(3, T, 0, 1.2f, 0).metricData));
        hear(T + 3600000);
        ok("... for the whole request",
                w.points == 0 && !e.refuse(C.u(3, T, 0, 0, 0).metricData) && !e.wanted());
        e.stop();
        e.start(T + 3600000, OFF, true);
        hear(T + 7200000);
        ok("... and a new request starts afresh", w.points == 48);
        // through the shim
        R930Auto.sDir = R930Day.sDir;
        Handler.hold = true;
        Handler.q.clear();
        HealthService h = new HealthService();
        R930Spo2.attach(h);
        R930Spo2.sWanted = 0;
        SystemClock.ms = 50000000;
        R930Spo2.fromDriver(new DataUpdate[] {C.u(20482, 50000000, 0, 60, 5)});
        Handler.step(99);
        ok("nobody asked: nothing", h.data.isEmpty());
        int[] req = {1, 2, 3, 6, 65537, 65539};
        R930Spo2.started(req);
        ok("the driver still gets type 3 asked",
                Arrays.equals(R930Spo2.strip(req), new int[] {1, 2, 3, 6}));
        h.data.clear();
        SystemClock.ms += 5 * 3600000L;
        DataUpdate beat = C.u(20482, SystemClock.ms, 0, 60, 5),
                   wo = C.u(4098, SystemClock.ms, 0, 77, 0), zero = C.u(3, SystemClock.ms, 0, 0, 0);
        DataUpdate[] pass = R930Spo2.fromDriver(new DataUpdate[] {beat, zero, wo});
        ok("workout calories (4098) pass untouched, its empty type 3 does not",
                pass.length == 2 && pass[0] == beat && pass[1] == wo);
        Handler.step(99);
        List<DataUpdate> l = new ArrayList<>();
        boolean small = true;
        for (DataUpdate[] x : h.data)
            for (DataUpdate y : x)
                if (y.metricData.dataType == 3) {
                    l.add(y);
                    small &= x.length <= 100;
                }
        boolean fine = true;
        for (int i = 0; i < l.size(); i++) {
            MetricData q = l.get(i).metricData;
            fine &= q.metricValue.type == 1 && q.metricValue.byteArrayValue == null
                    && (i == 0
                            || q.elapsedTimeSinceBootNanos
                                            > l.get(i - 1).metricData.elapsedTimeSinceBootNanos
                                    && q.metricValue.floatValue
                                            > l.get(i - 1).metricData.metricValue.floatValue)
                    && q.elapsedTimeSinceBootNanos <= (SystemClock.ms - R930Energy.LATE) * 1000000L;
        }
        ok("five hours in parts of 100, float, rising, own times (" + l.size() + ")",
                fine && small && l.size() >= 287 && l.size() <= 289);
        ok("the workout did not change the count",
                near(l.get(l.size() - 1).metricData.metricValue.floatValue, l.size() * Q, .01));
        h.data.clear();
        R930Spo2.fromDriver(new DataUpdate[] {C.u(2, SystemClock.ms, 0, 1, 0)});
        ok("no new minute: nothing to do", Handler.q.isEmpty());
        SystemClock.ms += M * 2;
        R930Spo2.flushing();
        Handler.step(99);
        ok("a flush closes minutes too",
                h.data.stream().anyMatch(x -> x[0].metricData.dataType == 3 && x.length == 2));
        h.data.clear();
        R930Spo2.stopped(new int[] {3});
        SystemClock.ms += 3600000;
        R930Spo2.fromDriver(new DataUpdate[] {beat});
        Handler.step(99);
        ok("stop through the hook", h.data.stream().noneMatch(x -> x[0].metricData.dataType == 3));
        SystemProperties.v = "0";
        R930Spo2.started(new int[] {3});
        DataUpdate[] own = {C.u(3, SystemClock.ms, 0, 9, 0)};
        ok("switched off: the driver's values pass, none of ours",
                R930Spo2.fromDriver(own) == own && !R930Energy.live.wanted());
        SystemProperties.v = "";
        R930Spo2.profile(170, 70, 33, (byte) 0);
        R930Spo2.configured(3, rest(61));
        Handler.step(99);
        ok("profile and setting through the hooks, kept",
                new String(Files.readAllBytes(file.toPath())).equals("700 1700 33 61 0"));
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}
